"""Remove local state from the Git index while retaining every working file.

Default: inspect only. --apply: untrack the exact inspected files.
This does not rewrite history, commit, push, or edit credentials.
"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess


def git(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args])


def local_state(name):
    path = Path(name)
    if name in {"config/shared/settings.json", "config/shared/bot_credentials.json"}:
        return True
    return (path.parent.as_posix() in {".", "spring-panel", "java-bot", "bot_databases"}
            and (name.endswith(".db") or ".db-" in path.name))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    root = args.repo.resolve()
    names = [name for name in git(root, "ls-files", "-z").decode().split("\0") if name and local_state(name)]
    if not (root / "config/shared/settings.example.json").is_file():
        raise SystemExit("settings.example.json must exist before untracking runtime settings")
    before = {name: hashlib.sha256((root / name).read_bytes()).hexdigest()
              for name in names if (root / name).is_file()}
    if len(before) != len(names):
        raise SystemExit("A tracked local-state file is missing; nothing was changed")
    if args.apply and names:
        subprocess.run(["git", "-C", str(root), "rm", "--cached", "--", *names], check=True,
                       stdout=subprocess.DEVNULL)
        for name, digest in before.items():
            if not (root / name).is_file() or hashlib.sha256((root / name).read_bytes()).hexdigest() != digest:
                raise SystemExit("Working file changed during untracking: " + name)
        remaining = set(git(root, "ls-files", "-z").decode().split("\0"))
        if remaining.intersection(names):
            raise SystemExit("Some local-state files are still tracked")
    print(json.dumps({"applied": args.apply, "files": names, "working_files_preserved": True,
                      "history_rewritten": False, "committed": False, "pushed": False}, ensure_ascii=False))


if __name__ == "__main__":
    main()
