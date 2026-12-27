#!/usr/bin/env python3
"""Puts one version of the app in the folder that phones read their updates from.

    python3 tools/publish-update.py FOLDER APK

FOLDER is a copy of the branch named in app/src/main/assets/updates.txt. The script copies the
install file there under its version's name and adds the version to versions.json, with its notes from
CHANGELOG.md, its size and its checksum. The release workflow runs it and pushes that branch.
It keeps the last three install files and the whole history. Give it only the signed file of a release.
--next is for the emulator test: it writes the version after this one.
"""
import datetime, hashlib, json, pathlib, re, shutil, sys

root = pathlib.Path(__file__).resolve().parent.parent
args = [a for a in sys.argv[1:] if a != "--next"]
if len(args) != 2:
    sys.exit(__doc__)
folder, apk = map(pathlib.Path, args)
prop = dict(l.split("=", 1) for l in (root / "version.properties").read_text().splitlines() if "=" in l and not l.startswith("#"))
code, name = int(prop["code"]), prop["name"].strip()

log = (root / "CHANGELOG.md").read_text()
part = re.search(rf"^## {re.escape(name)} \((.+?)\)\n(.*?)(?=^## |\Z)", log, re.M | re.S)
if not part:
    sys.exit(f"CHANGELOG.md has no part for {name}.")
date = datetime.datetime.strptime(part[1], "%d %b %Y").date().isoformat()
notes = re.findall(r"^- (.+)$", part[2], re.M)
if "--next" in sys.argv:
    code, name = code + 1, name + "-next"

data = apk.read_bytes()
if data[:4] != b"PK\x03\x04":
    sys.exit("That isn't an install file.")
file = f"goal-tracker-{name}.apk"
listing = folder / "versions.json"
old = json.loads(listing.read_text())["versions"] if listing.exists() else []
entry = {"code": code, "name": name, "date": date, "file": file, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(), "minSdk": 26, "notes": notes}
for v in old:
    if v["code"] == code and v["sha256"] != entry["sha256"]:
        sys.exit(f"Version {name} is already published with another file. Raise the version instead.")
versions = sorted([v for v in old if v["code"] != code] + [entry], key=lambda v: -v["code"])
shutil.copyfile(apk, folder / file)
for v in versions[3:]:
    (folder / v["file"]).unlink(missing_ok=True)
(folder / "README.md").write_text("Install files of Goal Tracker, and the list the app reads to find its updates. The release workflow writes this branch.\n")
listing.write_text(json.dumps({"app": "goal-tracker", "versions": versions}, indent=1, ensure_ascii=False) + "\n")
print(f"{name} (code {code}) is in {folder}: {file}, {len(data)} bytes")
