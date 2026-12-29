"""Stage the exact release JAR before running any code from the release tag."""
import argparse
import csv
import hashlib
import io
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile

from publish import (Failure, MAX_JAR, REPO, artifact, get_release, parse_tag,
                     quote, require, verify_release_asset)


def git(*args):
    return subprocess.check_output(["git", *args])


def output(values):
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        for key, value in values.items():
            value = str(value)
            require("\n" not in value and "\r" not in value, "Invalid step output")
            print(f"{key}={value}", file=out)


def legacy_provenance(name, table, checksums, body):
    # The visible release link now points to Modrinth. Recovery must still use
    # the original immutable GitHub JAR, not an arbitrary URL in the notes.
    raw = re.escape(f"https://raw.githubusercontent.com/{REPO}/")
    link = raw + r"([a-f0-9]{40})/" + re.escape(quote(name)) + r"(?=$|[\s)\]>])"
    # Immutable Git provenance is kept in an internal pin list, not advertised
    # as a download path in the public verification table.
    pins = set(re.findall(r"^([a-f0-9]{40})  " + re.escape(name) + r"$", table, re.MULTILINE))
    body_pins = set(re.findall(link, body))
    require(len(pins) == 1 and (not body_pins or body_pins == pins),
            "No unique matching immutable JAR in the trusted legacy pins")
    hashes = re.findall(r"^([a-f0-9]{64})  " + re.escape(name) + r"$", checksums, re.MULTILINE)
    require(len(hashes) == 1, "No unique trusted checksum for the historical JAR")
    return pins.pop(), hashes[0]


def select(tag, dest):
    version, game = parse_tag(tag)
    require(os.environ.get("GITHUB_REPOSITORY") == REPO, "Unexpected repository")
    sha = git("rev-parse", "--verify", f"refs/tags/{tag}^{{commit}}").decode().strip()
    require(re.fullmatch(r"[a-f0-9]{40}", sha), "Invalid tag commit")
    # HEAD is the trusted copy of master checked out by this job (never the event ref).
    subprocess.run(["git", "merge-base", "--is-ancestor", sha, "HEAD"], check=True)
    if os.environ.get("GITHUB_EVENT_NAME") == "release":
        require(sha == os.environ.get("GITHUB_SHA"), "Published tag was moved")

    rows = list(csv.DictReader(io.StringIO(git("show", f"{sha}:versions.csv").decode())))
    matches = [row for row in rows if row["minecraft"] == game]
    require(len(matches) == 1 and re.fullmatch(r"[1-9][0-9]", matches[0]["java"]),
            "Tag must explicitly support this exact game and Java version")
    props = dict(line.split("=", 1) for line in git("show", f"{sha}:gradle.properties").decode().splitlines()
                 if "=" in line and not line.startswith(("#", "!")))
    require(props.get("mod_version") == version.split("+")[0], "Tag does not match the source mod version")
    loader = props.get("loader_version", "")
    require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", loader), "Invalid pinned loader")

    release = get_release(tag, os.environ.get("GH_TOKEN"))
    name = f"delay-packets-{version}.jar"
    found = [a for a in release["assets"] if a.get("name") == name]
    dest.mkdir(parents=True, exist_ok=True)
    path = dest / name
    require(not path.exists(), "Destination already exists")
    legacy = False
    if found:
        require(len(found) == 1 and found[0].get("state") == "uploaded"
                and 0 < found[0].get("size", 0) <= MAX_JAR, "Invalid release asset")
        url = f"https://github.com/{REPO}/releases/download/{quote(tag)}/{quote(name)}"
        # This is public. Do not send an API token or follow links from the release body.
        subprocess.run(["curl", "--fail", "--silent", "--show-error", "--location", "--proto", "=https",
                        "--proto-redir", "=https", "--max-filesize", str(MAX_JAR),
                        "--max-time", "120", "--output", str(path), url], check=True)
    else:
        # The original 1.2.0 notes link to immutable Git blobs in the legacy-download-archive tag.
        # This path can only repair an EXISTING Modrinth version; never create one.
        require(version.split("+")[0] == "1.2.0", "Attach the exact production JAR before publishing")
        pin, checksum = legacy_provenance(name, git("show", "HEAD:.github/release/legacy-pins.txt").decode(),
                                          git("show", "HEAD:SHA256SUMS").decode(), release.get("body") or "")
        subprocess.run(["git", "merge-base", "--is-ancestor", pin, "refs/tags/legacy-download-archive"],
                       check=True)
        blob = f"{pin}:{name}"
        require(0 < int(git("cat-file", "-s", blob)) <= MAX_JAR, "Invalid legacy blob size")
        data = git("cat-file", "blob", blob)
        require(hashlib.sha256(data).hexdigest() == checksum, "Legacy Git blob differs from trusted checksum")
        path.write_bytes(data)
        legacy = True
    item = artifact(path, tag)
    verify_release_asset(release, item, legacy)
    output({"source": sha, "tools": git("rev-parse", "HEAD").decode().strip(), "game": game,
            "java": matches[0]["java"], "build_java": max(25, int(matches[0]["java"])),
            "loader": loader, "filename": name,
            "legacy": "true" if legacy else "false", "sha256": item["sha256"]})
    print(f"Verified release input: {name} sha256:{item['sha256']} from {sha}")


def contents(path):
    require(path.is_file() and 0 < path.stat().st_size <= MAX_JAR, "Invalid JAR size")
    with zipfile.ZipFile(path) as jar:
        infos = [i for i in jar.infolist() if not i.is_dir()]
        require(len(infos) == len({i.filename for i in infos}), "Duplicate JAR entry")
        require(sum(i.file_size for i in infos) <= MAX_JAR, "Unexpectedly large JAR content")
        return {i.filename: hashlib.sha256(jar.read(i)).digest() for i in infos}


def compare(first, second):
    # Ignore ZIP container details (timestamps and compression), not file contents.
    require(contents(first) == contents(second), "Release JAR differs from tagged-source build")
    print("All packaged files, including the manifest, match the tagged-source build.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    args = parser.add_subparsers(dest="action", required=True)
    stage = args.add_parser("select")
    stage.add_argument("tag")
    stage.add_argument("dest", type=Path)
    match = args.add_parser("compare")
    match.add_argument("release", type=Path)
    match.add_argument("built", type=Path)
    opts = parser.parse_args()
    if opts.action == "select":
        select(opts.tag, opts.dest)
    else:
        compare(opts.release, opts.built)


if __name__ == "__main__":
    try:
        main()
    except (Failure, OSError, subprocess.CalledProcessError, zipfile.BadZipFile) as exc:
        sys.exit(f"Release validation stopped: {exc}")
