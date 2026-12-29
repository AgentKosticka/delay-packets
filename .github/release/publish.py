#!/usr/bin/env python3
"""Publish the exact, tested GitHub Release JAR to Delay Packets on Modrinth."""

import argparse
import hashlib
import http.client
import io
import json
import os
from pathlib import Path
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zipfile

REPO = "AgentKosticka/delay-packets"
PROJECT = "u9EUQkUM"
GITHUB = "https://api.github.com"
MODRINTH = "https://api.modrinth.com/v2"
CDN = "https://cdn.modrinth.com"
TAG = re.compile(r"v(\d+\.\d+\.\d+)\+(\d+\.\d+(?:\.\d+)?)\Z", re.ASCII)
VERSION_ID = re.compile(r"[A-Za-z0-9]{8}\Z", re.ASCII)
MAX_JAR = 128 * 1024 * 1024
MAX_RESPONSE = 32 * 1024 * 1024


class Failure(Exception):
    """Safe diagnostic; never includes untrusted response bodies or tokens."""


class RequestFailure(Failure):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise RequestFailure("API redirected unexpectedly; no credentials forwarded")


# Do not follow even same-host redirects on authenticated requests.
OPENER = urllib.request.build_opener(NoRedirect())


def require(condition, message):
    if not condition:
        raise Failure(message)


def quote(value):
    return urllib.parse.quote(value, safe="")


def json_bytes(value):
    return json.dumps(value, ensure_ascii=False).encode("utf-8")


def request(service, path, *, method="GET", token=None, body=None,
            content_type=None, raw=False):
    require(service in {GITHUB, MODRINTH, CDN}, "Unknown service")
    require(path.startswith("/") and not path.startswith("//"), "Invalid API path")
    require(not raw or service == CDN, "Invalid raw download")
    headers = {"User-Agent": "AgentKosticka/DelayPacketsRelease (github.com/AgentKosticka/delay-packets)",
               "Accept": "application/java-archive" if raw else "application/json"}
    if service == GITHUB:
        headers.update({"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"})
    if token:
        require(service != CDN, "Refusing credentials on CDN download")
        headers["Authorization"] = ("Bearer " + token) if service == GITHUB else token
    if content_type:
        headers["Content-Type"] = content_type
    url = service + path
    try:
        req = urllib.request.Request(url, data=body, headers=headers, method=method)
        with OPENER.open(req, timeout=90) as response:
            limit = MAX_JAR if raw else MAX_RESPONSE
            result = response.read(limit + 1)
            if len(result) > limit:
                raise RequestFailure("API response exceeded size limit")
        return result if raw else json.loads(result)
    except urllib.error.HTTPError as error:
        # Never echo HTTP error bodies, headers, or the full request object.
        raise RequestFailure(f"{method} {urllib.parse.urlsplit(service).hostname} returned HTTP {error.code}") from None
    except (urllib.error.URLError, TimeoutError, OSError, ValueError, http.client.HTTPException):
        raise RequestFailure(f"{method} {urllib.parse.urlsplit(service).hostname} failed") from None


def parse_tag(tag):
    match = TAG.fullmatch(tag)
    require(match, "Tag must have stable form vX.Y.Z+MinecraftVersion")
    return tag[1:], match[2]


def artifact(path, tag):
    version, minecraft = parse_tag(tag)
    expected = f"delay-packets-{version}.jar"
    require(path.name == expected, "Expected the exact production JAR filename for this tag")
    require(path.is_file() and 0 < path.stat().st_size <= MAX_JAR, "Invalid production JAR size")
    data = path.read_bytes()
    require(0 < len(data) <= MAX_JAR, "Invalid production JAR size")
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as jar:
            names = jar.namelist()
            require(names.count("fabric.mod.json") == 1, "Missing or ambiguous Fabric manifest")
            info = jar.getinfo("fabric.mod.json")
            require(info.file_size <= 1024 * 1024, "Fabric manifest exceeded size limit")
            manifest = json.loads(jar.read(info))
            require("com/agentkosticka/PacketDelayClient.class" in names, "Not a production Delay Packets JAR")
            require("com/agentkosticka/ClientTest.class" not in names, "Probe code in production JAR")
    except (zipfile.BadZipFile, KeyError, ValueError):
        raise Failure("Invalid production JAR or Fabric manifest") from None
    require(isinstance(manifest, dict), "Invalid Fabric manifest")
    require(manifest.get("id") == "packet-delay" and manifest.get("environment") == "client",
            "Not the client-only Delay Packets mod")
    require(manifest.get("version") == version, "Fabric manifest version differs from release tag")
    depends = manifest.get("depends", {})
    require(isinstance(depends, dict) and depends.get("minecraft") == minecraft,
            "Fabric manifest must target exactly the Minecraft version in this tag")
    require(set(depends) <= {"minecraft", "java", "fabricloader", "fabric-api", "modmenu", "cloth-config"},
            "Unknown required dependencies; review publication metadata")
    require(all(depends.get(key) for key in ("java", "fabricloader", "fabric-api")),
            "Fabric manifest lacks required Java, loader or Fabric API dependency")
    suggestions = manifest.get("suggests", {})
    recommendations = manifest.get("recommends", {})
    require(isinstance(suggestions, dict) and isinstance(recommendations, dict), "Invalid optional dependencies")
    require((set(suggestions) | set(recommendations)) <= {"modmenu", "cloth-config"},
            "Unknown optional dependencies; review publication metadata")
    dependency_ids = {"fabric-api": "P7dR8mSH", "modmenu": "mOgUt4GM", "cloth-config": "9s6osm5g"}
    dependencies = []
    for key, project in dependency_ids.items():
        kind = "required" if key in depends else "optional" if key in suggestions or key in recommendations else None
        if kind:
            dependencies.append({"project_id": project, "version_id": None,
                                 "file_name": None, "dependency_type": kind})
    return {"data": data, "name": expected, "version": version, "minecraft": minecraft,
            "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
            "sha512": hashlib.sha512(data).hexdigest(), "sha1": hashlib.sha1(data).hexdigest(),
            "dependencies": dependencies}


def get_release(tag, gh):
    release = request(GITHUB, f"/repos/{REPO}/releases/tags/{quote(tag)}", token=gh)
    require(isinstance(release, dict) and release.get("tag_name") == tag and
            type(release.get("id")) is int and release["id"] > 0 and
            release.get("draft") is False and release.get("prerelease") is False and release.get("published_at"),
            "GitHub release is missing, unpublished, prerelease, or does not match the tag")
    require(release.get("body") is None or isinstance(release["body"], str), "Invalid release body")
    return release


def verify_release_asset(release, item, existing_only):
    assets = release.get("assets")
    require(isinstance(assets, list), "Invalid GitHub release assets")
    matches = [a for a in assets if a.get("name") == item["name"]]
    if not matches and existing_only:
        # Older releases used raw immutable commit JAR links. Existing-only mode
        # accepts verified input for backlink repair but never creates a version.
        body = release.get("body") or ""
        raw_prefix = re.escape(f"https://raw.githubusercontent.com/{REPO}/")
        filename = re.escape(quote(item["name"]))
        require(re.search(raw_prefix + r"[a-f0-9]{40}/" + filename + r"(?=$|[\s)\]>])", body) is not None,
                "Legacy release is missing a pinned raw GitHub JAR URL")
        require(re.search(r"SHA-256\s+`?" + item["sha256"] + r"`?(?=$|\s)", body) is not None,
                "Legacy release checksum differs from selected JAR")
        return
    require(len(matches) == 1, "Expected one matching production JAR in the GitHub release assets")
    asset = matches[0]
    require(asset.get("state") == "uploaded" and asset.get("size") == item["size"],
            "GitHub release asset is not the selected JAR")
    require(asset.get("digest") == "sha256:" + item["sha256"],
            "GitHub release asset SHA-256 missing or differs from tested JAR")


def verify_project():
    project = request(MODRINTH, f"/project/{PROJECT}")
    require(isinstance(project, dict) and project.get("id") == PROJECT and
            project.get("slug") == "delay-packets", "Wrong Modrinth project")


def find_version(item, token=None):
    versions = request(MODRINTH, f"/project/{PROJECT}/version", token=token)
    require(isinstance(versions, list) and all(isinstance(v, dict) and v.get("project_id") == PROJECT
                                              for v in versions), "Invalid Modrinth version listing")
    matches = [v for v in versions if v.get("version_number") == item["version"]]
    require(len(matches) <= 1, "Duplicate Modrinth version numbers; manual review required")
    return matches[0] if matches else None


def dependencies(values):
    require(isinstance(values, list) and all(isinstance(x, dict) for x in values), "Invalid Modrinth dependencies")
    return sorted((str(d.get("project_id")), str(d.get("dependency_type")),
                   str(d.get("version_id")), str(d.get("file_name"))) for d in values)


def verify_version(version, item):
    require(isinstance(version, dict) and version.get("project_id") == PROJECT and
            version.get("version_number") == item["version"] and
            isinstance(version.get("id"), str) and VERSION_ID.fullmatch(version["id"]),
            "Modrinth version or project mismatch")
    require(version.get("game_versions") == [item["minecraft"]] and
            version.get("loaders") == ["fabric"] and version.get("status") == "listed" and
            version.get("version_type") == "release" and version.get("environment") == "client_only",
            "Existing Modrinth version has incorrect compatibility or visibility; refusing replacement")
    require(dependencies(version.get("dependencies")) == dependencies(item["dependencies"]),
            "Existing Modrinth dependencies differ from the release manifest")
    files = version.get("files")
    require(isinstance(files, list) and len(files) == 1 and isinstance(files[0], dict),
            "Modrinth release must contain one production JAR")
    file = files[0]
    require(file.get("filename") == item["name"] and file.get("size") == item["size"] and
            file.get("primary") is True and file.get("hashes") == {"sha512": item["sha512"], "sha1": item["sha1"]},
            "Existing Modrinth JAR differs from the selected exact release; refusing replacement")
    expected = f"{CDN}/data/{PROJECT}/versions/{version['id']}/{quote(item['name'])}"
    # The API may leave '+' unescaped. Compare path after decoding but construct
    # our request ourselves; never use an API- or release-body-provided URL.
    require(isinstance(file.get("url"), str) and urllib.parse.unquote(file["url"]) == urllib.parse.unquote(expected),
            "Unexpected Modrinth download URL")
    return version["id"]


def confirm_public_version(item, version_id):
    require(VERSION_ID.fullmatch(version_id), "Invalid version ID")
    public = request(MODRINTH, f"/version/{version_id}")
    require(verify_version(public, item) == version_id, "Modrinth public readback mismatch")
    listing = find_version(item)
    require(listing is not None and verify_version(listing, item) == version_id,
            "Version is not publicly listed under Delay Packets")
    downloaded = request(CDN, f"/data/{PROJECT}/versions/{version_id}/{quote(item['name'])}", raw=True)
    require(downloaded == item["data"], "Public Modrinth CDN JAR differs from verified release artifact")


def github_link(tag):
    return f"https://github.com/{REPO}/releases/tag/{quote(tag)}"


def modrinth_link(version_id):
    return f"https://modrinth.com/mod/delay-packets/version/{version_id}"


def clean_changelog(body, tag):
    # Drop a generated Modrinth backlink from the changelog and leave the body
    # otherwise intact. Add a link to the exact GitHub release once.
    lines = [line for line in (body or "").splitlines()
             if not re.fullmatch(r"\[Modrinth version\]\(https://modrinth\.com/mod/delay-packets/version/[A-Za-z0-9]{8}\)", line.strip())]
    text = "\n".join(lines).strip()
    link = github_link(tag)
    if link not in text:
        text += f"\n\n[GitHub release]({link})"
    return text.strip()


def multipart(item, release, tag):
    payload = {"name": release.get("name") or f"Delay Packets {item['version']}",
               "version_number": item["version"], "changelog": clean_changelog(release.get("body"), tag),
               "dependencies": item["dependencies"], "game_versions": [item["minecraft"]],
               "version_type": "release", "loaders": ["fabric"], "featured": False,
               "status": "listed", "environment": "client_only", "project_id": PROJECT,
               "file_parts": ["jar"], "primary_file": "jar"}
    boundary = "delay-packets-" + uuid.uuid4().hex
    sep = ("--" + boundary + "\r\n").encode("ascii")
    content = (sep + b'Content-Disposition: form-data; name="data"\r\nContent-Type: application/json\r\n\r\n'
               + json_bytes(payload) + b"\r\n" + sep
               + f'Content-Disposition: form-data; name="jar"; filename="{item["name"]}"\r\n'.encode("ascii")
               + b"Content-Type: application/java-archive\r\n\r\n" + item["data"]
               + f"\r\n--{boundary}--\r\n".encode("ascii"))
    return content, f"multipart/form-data; boundary={boundary}"


def reconcile(item, token, expected_id=None):
    """Poll read endpoints after one POST; never retry the write automatically."""
    for i in range(6):
        # Authenticated read can reveal an existing draft/unlisted conflict.
        try:
            match = find_version(item, token)
        except RequestFailure:
            match = None
        if match is not None:
            version_id = verify_version(match, item)
            require(expected_id is None or expected_id == version_id, "Modrinth created a different version than readback")
            return version_id
        if i < 5:
            time.sleep(2 * (i + 1))
    raise Failure("No matching version after publication attempt; inspect Modrinth before retrying")


def update_backlink(tag, release_id, version_id, item, gh, existing_only):
    # Re-read just before writing, preserving edits made during artifact validation.
    release = get_release(tag, gh)
    require(release["id"] == release_id, "GitHub release was changed during publishing")
    verify_release_asset(release, item, existing_only)
    body = release.get("body") or ""
    link = modrinth_link(version_id)
    # Match the exact destination, not a prefix of some other path or ID.
    pattern = re.compile(re.escape(link) + r"(?=$|[\s)\]>\"'])")
    if not pattern.search(body):
        updated = body + ("" if not body else "\n" if body.endswith("\n") else "\n\n") + f"[Modrinth version]({link})\n"
        request(GITHUB, f"/repos/{REPO}/releases/{release_id}", method="PATCH", token=gh,
                body=json_bytes({"body": updated}), content_type="application/json")
    readback = get_release(tag, gh)
    require(readback["id"] == release_id and pattern.search(readback.get("body") or ""),
            "GitHub release backlink not found after update")
    verify_release_asset(readback, item, existing_only)
    print(f"Verified Modrinth version: {link}")
    return link


def publish(tag, path, *, existing_only=False):
    require(os.environ.get("GITHUB_REPOSITORY") == REPO, "Refusing release outside canonical repository")
    gh = os.environ.get("GH_TOKEN")
    require(gh, "Missing GH_TOKEN")
    item = artifact(path, tag)
    release = get_release(tag, gh)
    verify_release_asset(release, item, existing_only)
    verify_project()
    match = find_version(item)
    if match is not None:
        version_id = verify_version(match, item)
    else:
        require(not existing_only, "No existing public Modrinth version; existing-only mode will not publish")
        token = os.environ.get("MODRINTH_TOKEN")
        require(token, "Missing MODRINTH_TOKEN")
        # Check once more with owner credentials before creating anything. This
        # catches hidden versions and races with another manual publisher.
        match = find_version(item, token)
        if match is not None:
            version_id = verify_version(match, item)
        else:
            content, content_type = multipart(item, release, tag)
            expected_id = None
            try:
                response = request(MODRINTH, "/version", method="POST", token=token,
                                   body=content, content_type=content_type)
                expected_id = verify_version(response, item)
            except RequestFailure:
                # Ambiguous HTTP/network failure may mean creation succeeded.
                # Reconcile before returning; do not loop POST.
                pass
            version_id = reconcile(item, token, expected_id)
    confirm_public_version(item, version_id)
    return update_backlink(tag, release["id"], version_id, item, gh, existing_only)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--jar", required=True, type=Path)
    parser.add_argument("--existing-only", action="store_true", help="Only verify/link an existing listed version; never publish")
    args = parser.parse_args()
    try:
        publish(args.tag, args.jar, existing_only=args.existing_only)
    except Failure as err:
        print(f"Release publication stopped: {err}", file=sys.stderr)
        return 1
    except Exception:
        # Malformed external data must fail closed, without dumping potentially
        # sensitive HTTP context or attacker-controlled content to Actions logs.
        print("Release publication stopped: unexpected input or API response", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
