#!/usr/bin/env python3
"""Stage all missing maintained releases from a successful GitHub Actions build."""
import argparse
import csv
import json
from pathlib import Path
import subprocess
import tempfile

from publish import REPO, artifact, require


def output(*args):
    return subprocess.check_output(args, text=True).strip()


def gh(*args):
    return output("gh", *args, "--repo", REPO)


def plan(games, mod, existing):
    require(games and len(set(games)) == len(games), "Missing or duplicate maintained targets")
    return [(game, f"v{mod}+{game}") for game in games if f"v{mod}+{game}" not in existing]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=int, help="successful build.yml run for the checked-out commit")
    parser.add_argument("--publish", action="store_true", help="create GitHub releases and trigger Modrinth")
    parser.add_argument("--notes", type=Path, help="shared Markdown changelog")
    args = parser.parse_args()
    notes = args.notes.read_text(encoding="utf-8").strip() if args.notes else ""
    require(not args.publish or notes, "Supply --notes FILE when publishing")
    sha = output("git", "rev-parse", "HEAD")
    run = json.loads(gh("run", "view", str(args.run), "--json", "headSha,conclusion,workflowName,event"))
    require(run["headSha"] == sha and run["workflowName"] == "build" and
            run["event"] in ("push", "workflow_dispatch") and run["conclusion"] == "success",
            "Expected a successful branch build for HEAD")
    if args.publish:
        subprocess.run(["git", "fetch", "origin", "master"], check=True)
        subprocess.run(["git", "merge-base", "--is-ancestor", sha, "origin/master"], check=True)
    games = [row["minecraft"] for row in csv.DictReader(output("git", "show", "HEAD:versions.csv").splitlines())
             if row["maintain"] == "yes"]
    props = output("git", "show", "HEAD:gradle.properties").splitlines()
    mod = next(line.split("=", 1)[1] for line in props if line.startswith("mod_version="))
    existing = gh("release", "list", "--limit", "1000", "--json", "tagName", "--jq", ".[].tagName").splitlines()
    pending = plan(games, mod, existing)
    if not pending:
        print("All targets already have releases or drafts.")
        return
    with tempfile.TemporaryDirectory() as tmp:
        gh("run", "download", str(args.run), "--pattern", "release-*", "--dir", tmp)
        # Verify the full batch before creating the first tag.
        ready = []
        for game, tag in pending:
            jar = Path(tmp) / f"release-{game}" / f"delay-packets-{tag[1:]}.jar"
            item = artifact(jar, tag)
            require(not output("git", "ls-remote", "origin", f"refs/tags/{tag}"),
                    f"Tag {tag} already exists without a release. Inspect before retrying.")
            print(tag, item["sha256"], flush=True)
            ready.append((game, tag, jar))
        if args.publish:
            for game, tag, jar in ready:
                print(gh("release", "create", tag, str(jar), "--target", sha,
                         "--title", f"Delay Packets {mod} for Minecraft {game}",
                         "--notes", notes, "--latest=" + str(game == games[-1]).lower()), flush=True)


if __name__ == "__main__":
    main()
