"""Back up local files outside Git before pulling the untracking change.

Restore only missing files; never overwrite existing settings, keys or databases.
This is file retention, not a backup of the live PostgreSQL database.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess


def digest(path):
    checksum = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            checksum.update(chunk)
    return checksum.hexdigest()


def contained(root, name):
    path = (root / name).resolve()
    if not path.is_relative_to(root):
        raise SystemExit("Snapshot path escapes its root")
    return path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=["backup", "restore"])
    parser.add_argument("--repo", required=True, type=Path)
    parser.add_argument("--snapshot", required=True, type=Path)
    args = parser.parse_args()
    root = args.repo.resolve()
    snapshot = args.snapshot.resolve()
    if snapshot.is_relative_to(root) or root.is_relative_to(snapshot):
        raise SystemExit("Use a separate snapshot directory outside the repository")
    manifest_path = snapshot / "manifest.json"
    if args.mode == "backup":
        if snapshot.exists():
            raise SystemExit("Use a new snapshot directory; existing snapshots are never overwritten")
        snapshot.mkdir(parents=True, mode=0o700)
        if os.name == "nt":
            sid = subprocess.check_output(["whoami", "/user", "/fo", "csv", "/nh"], text=True).strip().split(",")[-1].strip('"')
            subprocess.run(["icacls", str(snapshot), "/inheritance:r", "/grant:r",
                            "*" + sid + ":(OI)(CI)F", "*S-1-5-18:(OI)(CI)F"],
                           check=True, stdout=subprocess.DEVNULL)
        names = {".env", "config/shared/settings.json", "config/shared/bot_credentials.json",
                 "config/shared/monitoring-credentials.key", "config/shared/notion-credentials.json"}
        for directory in [root, root / "spring-panel", root / "java-bot", root / "bot_databases"]:
            if directory.is_dir():
                names.update(path.relative_to(root).as_posix() for path in directory.glob("*.db*") if path.is_file())
        files = {}
        for name in sorted(names):
            source = contained(root, name)
            if not source.is_file():
                continue
            before = digest(source)
            target = contained(snapshot / "files", name)
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, target)
            if digest(source) != before or digest(target) != before:
                raise SystemExit("File changed while copying; keep this snapshot and retry with a new directory: " + name)
            files[name] = before
        manifest_path.write_text(json.dumps({"format": 1, "files": files}, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({"mode": "backup", "files": len(files), "snapshot": str(snapshot), "source_files_changed": False}))
        return
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if manifest.get("format") != 1 or not isinstance(manifest.get("files"), dict):
        raise SystemExit("Unsupported snapshot manifest")
    # Validate the entire snapshot and every existing target before restoring.
    for name, expected in manifest["files"].items():
        source = contained(snapshot / "files", name)
        target = contained(root, name)
        if not source.is_file() or digest(source) != expected:
            raise SystemExit("Snapshot integrity failure: " + name)
        if target.exists() and (not target.is_file() or digest(target) != expected):
            raise SystemExit("Existing file differs; nothing has been restored: " + name)
    restored = 0
    for name, expected in manifest["files"].items():
        source = contained(snapshot / "files", name)
        target = contained(root, name)
        if target.exists():
            continue
        target.parent.mkdir(parents=True, exist_ok=True)
        # Exclusive creation also protects against a concurrent writer.
        with source.open("rb") as incoming, target.open("xb") as outgoing:
            shutil.copyfileobj(incoming, outgoing)
        if digest(target) != expected:
            raise SystemExit("Restored file integrity failure: " + name)
        restored += 1
    print(json.dumps({"mode": "restore", "restored": restored, "overwritten": 0}))


if __name__ == "__main__":
    main()
