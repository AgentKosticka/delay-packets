import copy
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import publish as p

TAG = "v1.2.0+26.4.1"
ID = "u1H6kiG3"
LINK = p.modrinth_link(ID)


class FakeAPI:
    def __init__(self, item, existing=True):
        self.item = item
        self.release = {"id": 4, "tag_name": TAG, "draft": False, "prerelease": False,
                        "published_at": "2026-12-29", "name": "Delay Packets release", "body": "Original notes\n",
                        "assets": [{"name": item["name"], "size": item["size"], "state": "uploaded",
                                    "digest": "sha256:" + item["sha256"]}]}
        self.version = {"id": ID, "project_id": p.PROJECT, "version_number": item["version"],
                        "game_versions": [item["minecraft"]], "loaders": ["fabric"], "status": "listed",
                        "environment": "client_only", "version_type": "release",
                        "dependencies": item["dependencies"],
                        "files": [{"filename": item["name"], "size": item["size"], "primary": True,
                                   "hashes": {"sha512": item["sha512"], "sha1": item["sha1"]},
                                   "url": f"{p.CDN}/data/{p.PROJECT}/versions/{ID}/{p.quote(item['name'])}"}]}
        self.existing = existing
        self.ambiguous = self.hidden = self.duplicate = self.fail_patch = False
        self.cdn_data = item["data"]
        self.post_count = self.patch_count = 0

    def __call__(self, service, path, *, method="GET", token=None, body=None, content_type=None, raw=False):
        if service == p.GITHUB:
            assert token == "gh-test"
            if method == "PATCH":
                assert path == f"/repos/{p.REPO}/releases/4"
                assert set(json.loads(body)) == {"body"}
                self.patch_count += 1
                if self.fail_patch:
                    raise p.RequestFailure("PATCH failed")
                self.release.update(json.loads(body))
            else:
                assert path == f"/repos/{p.REPO}/releases/tags/{p.quote(TAG)}"
            return copy.deepcopy(self.release)
        if service == p.CDN:
            assert raw and token is None and method == "GET"
            return self.cdn_data
        assert service == p.MODRINTH
        if path == f"/project/{p.PROJECT}":
            assert token is None
            return {"id": p.PROJECT, "slug": "delay-packets"}
        if path == f"/project/{p.PROJECT}/version":
            if self.hidden and token is None:
                return []
            if self.duplicate:
                return [copy.deepcopy(self.version), copy.deepcopy(self.version)]
            return [copy.deepcopy(self.version)] if self.existing else []
        if path == f"/version/{ID}":
            assert token is None
            return copy.deepcopy(self.version)
        assert method == "POST" and path == "/version" and token == "mr-test"
        assert "multipart/form-data; boundary=" in content_type
        assert self.item["data"] in body and b'"game_versions": ["26.4.1"]' in body
        self.post_count += 1
        self.existing = True
        if self.ambiguous:
            raise p.RequestFailure("POST lost response")
        return copy.deepcopy(self.version)


class PublisherTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name) / "delay-packets-1.2.0+26.4.1.jar"
        with zipfile.ZipFile(self.path, "w") as jar:
            jar.writestr("fabric.mod.json", json.dumps({"id": "packet-delay", "environment": "client",
                          "version": TAG[1:], "depends": {"java": ">=25", "fabricloader": ">=0.20.1",
                          "minecraft": "26.4.1", "fabric-api": "*"},
                          "suggests": {"modmenu": "*", "cloth-config": "*"}}))
            jar.writestr("com/agentkosticka/PacketDelayClient.class", b"test placeholder")
        self.item = p.artifact(self.path, TAG)
        self.env = patch.dict(os.environ, {"GITHUB_REPOSITORY": p.REPO, "GH_TOKEN": "gh-test", "MODRINTH_TOKEN": "mr-test"}, clear=True)
        self.env.start()
        self.addCleanup(self.env.stop)

    def run_api(self, api, existing_only=False):
        with patch.object(p, "request", api), patch.object(p.time, "sleep"):
            return p.publish(TAG, self.path, existing_only=existing_only)

    def test_existing_link_once_no_token(self):
        api = FakeAPI(self.item)
        del os.environ["MODRINTH_TOKEN"]
        self.assertEqual(LINK, self.run_api(api))
        self.assertEqual(LINK, self.run_api(api))
        self.assertEqual((0, 1), (api.post_count, api.patch_count))
        self.assertEqual("Original notes\n\n[Modrinth version](" + LINK + ")\n", api.release["body"])

    def test_create_once_then_idempotent(self):
        api = FakeAPI(self.item, existing=False)
        self.run_api(api)
        self.run_api(api)
        self.assertEqual((1, 1), (api.post_count, api.patch_count))

    def test_ambiguous_post_reconciles(self):
        api = FakeAPI(self.item, existing=False)
        api.ambiguous = True
        self.run_api(api)
        self.assertEqual((1, 1), (api.post_count, api.patch_count))

    def test_patch_failure_retry_does_not_republish(self):
        api = FakeAPI(self.item, existing=False)
        api.fail_patch = True
        with self.assertRaises(p.RequestFailure):
            self.run_api(api)
        api.fail_patch = False
        self.run_api(api)
        self.assertEqual((1, 2), (api.post_count, api.patch_count))

    def test_conflicts_refused(self):
        variants = [lambda a: a.version["files"][0]["hashes"].update(sha512="different"),
                    lambda a: a.version.update(game_versions=["26.4", "26.4.1"]),
                    lambda a: a.version.update(status="draft"),
                    lambda a: a.version.update(environment="client_and_server"),
                    lambda a: a.version.update(dependencies=[]),
                    lambda a: setattr(a, "duplicate", True),
                    lambda a: setattr(a, "cdn_data", b"different"),
                    lambda a: a.release.update(draft=True),
                    lambda a: a.release.update(prerelease=True),
                    lambda a: a.release["assets"][0].update(digest="sha256:wrong")]
        for mutate in variants:
            with self.subTest(mutate=mutate):
                api = FakeAPI(self.item)
                mutate(api)
                with self.assertRaises(p.Failure):
                    self.run_api(api)
                self.assertEqual((0, 0), (api.post_count, api.patch_count))

    def test_hidden_duplicate_refused(self):
        api = FakeAPI(self.item)
        api.hidden = True
        api.version["status"] = "unlisted"
        with self.assertRaises(p.Failure):
            self.run_api(api)
        self.assertEqual((0, 0), (api.post_count, api.patch_count))

    def test_legacy_repair_never_publishes(self):
        api = FakeAPI(self.item)
        api.release["assets"] = []
        api.release["body"] += (f"[Download](https://raw.githubusercontent.com/{p.REPO}/"
                                f"{'a'*40}/{p.quote(self.item['name'])})\n\nSHA-256 `{self.item['sha256']}`\n")
        self.assertEqual(LINK, self.run_api(api, True))
        api.existing = False
        with self.assertRaises(p.Failure):
            self.run_api(api, True)
        self.assertEqual(0, api.post_count)
        with self.assertRaises(p.Failure):
            self.run_api(api, False)

    def test_legacy_requires_pinned_url_and_checksum(self):
        api = FakeAPI(self.item)
        api.release["assets"] = []
        with self.assertRaises(p.Failure):
            self.run_api(api, True)
        self.assertEqual((0, 0), (api.post_count, api.patch_count))

    def test_invalid_repo_and_tag(self):
        api = FakeAPI(self.item)
        os.environ["GITHUB_REPOSITORY"] = "someone/fork"
        with self.assertRaises(p.Failure):
            self.run_api(api)
        for tag in ["v1.2.0+26.4.1-rc.1", "../tag", "v1.2.0+26.4.1\n"]:
            with self.assertRaises(p.Failure):
                p.parse_tag(tag)

    def test_probe_rejected(self):
        with zipfile.ZipFile(self.path, "a") as jar:
            jar.writestr("com/agentkosticka/ClientTest.class", b"test")
        with self.assertRaises(p.Failure):
            p.artifact(self.path, TAG)

    def test_redirect_denied(self):
        with self.assertRaises(p.RequestFailure):
            p.NoRedirect().redirect_request(None, None, 302, None, None, "https://bad.example")


if __name__ == "__main__":
    unittest.main()
