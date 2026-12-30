"""Build separate Fabric JARs for the games selected in versions.csv."""
import csv
import json
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parent
TABLE = ROOT / "versions.csv"


def targets():
    with TABLE.open(newline="", encoding="utf-8") as data:
        rows = list(csv.DictReader(data))
    games = [row["minecraft"] for row in rows if row["maintain"] == "yes"]
    if not games or len(set(games)) != len(games):
        raise ValueError("Select at least one target and remove duplicate versions.")
    return games


def build(games):
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    for game in games:
        print("Building Minecraft", game, flush=True)
        subprocess.run([str(wrapper), "build", "-Pminecraft_version=" + game], cwd=ROOT, check=True)


if __name__ == "__main__":
    if sys.argv[1:] == ["--build"]:
        build(targets())
    elif sys.argv[1:] == ["--matrix"]:
        print("games=" + json.dumps(targets()))
        print("latest=" + targets()[-1])
    else:
        sys.exit("Usage: python maintain.py [--build | --matrix]")
