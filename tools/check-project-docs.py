"""Check project documentation links, headings, isolation and generated config index."""
from __future__ import annotations
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]

def documents() -> list[Path]:
    paths = {ROOT / "README.md", ROOT / "temp-recovery/README.md", ROOT / "java-bot/bot-feedback-acceptance/README.md"}
    paths.update((ROOT / "docs").rglob("*.md"))
    return sorted(path for path in paths if path.is_file())

def prose(text: str) -> str:
    result = []
    fence = None
    for line in text.splitlines():
        marker = re.match(r"^\s*(`{3,}|~{3,})", line)
        if marker:
            if fence is None:
                fence = marker[1][0]
            elif marker[1][0] == fence:
                fence = None
            continue
        if fence is None:
            result.append(re.sub(r"`+[^`]+`+", "", line))
    return "\n".join(result)

def anchors(text: str) -> set[str]:
    result = set(re.findall(r'<(?:a|span)\b[^>]*(?:id|name)=["\']([^"\']+)', text, re.I))
    counts: dict[str, int] = {}
    fence = None
    for line in text.splitlines():
        marker = re.match(r"^\s*(`{3,}|~{3,})", line)
        if marker:
            if fence is None:
                fence = marker[1]
            elif marker[1][0] == fence[0] and len(marker[1]) >= len(fence):
                fence = None
            continue
        if fence is not None:
            continue
        match = re.match(r"^#{1,6}\s+(.+?)\s*#*\s*$", line)
        if not match:
            continue
        title = re.sub(r"\[([^]]+)\]\([^)]*\)", r"\1", match[1])
        title = re.sub(r"<[^>]+>", "", title).lower()
        slug = "".join(c for c in title if c.isalnum() or c in " _-").replace(" ", "-")
        number = counts.get(slug, 0); counts[slug] = number + 1
        result.add(slug + ("-" + str(number) if number else ""))
    return result

def check() -> dict:
    errors = []
    files = documents()
    local_links = 0
    for file in files:
        name = file.relative_to(ROOT).as_posix()
        text = file.read_text(encoding="utf-8-sig")
        invalid = sorted({ord(char) for char in text if ord(char) < 32 and char not in "\r\n\t"})
        if invalid or "\ufffd" in text:
            errors.append({"file": name, "error": "invalid text characters", "codepoints": invalid})
        fence = None
        for line in text.splitlines():
            marker = re.match(r"^\s*(`{3,}|~{3,})", line)
            if marker:
                if fence is None:
                    fence = marker[1]
                elif marker[1][0] == fence[0] and len(marker[1]) >= len(fence):
                    fence = None
        if fence is not None:
            errors.append({"file": name, "error": "unclosed code fence"})
        if re.search(r"ai[-_]context", unquote(text), re.I):
            errors.append({"file": name, "error": "internal context reference"})
        body = prose(text)
        targets = re.findall(r"!?\[[^\]\n]*\]\(\s*(<[^>]+>|[^\s)]+)(?:\s+[^)]*)?\)", body)
        targets += re.findall(r"^\s*\[[^\]]+\]:\s*(\S+)", body, re.M)
        for raw in targets:
            target = unquote(raw.strip("<>"))
            split = urlsplit(target)
            if split.scheme or target.startswith("//"):
                continue
            path = (file.parent / split.path).resolve() if split.path else file.resolve()
            local_links += 1
            if not path.is_relative_to(ROOT.resolve()) or not path.exists():
                errors.append({"file": name, "target": target, "error": "missing/outside local target"})
                continue
            if split.fragment and path.suffix.lower() == ".md":
                fragment = unquote(split.fragment).lower()
                if fragment not in anchors(path.read_text(encoding="utf-8-sig")):
                    errors.append({"file": name, "target": target, "error": "missing heading anchor"})
    reference_files = []
    for file in sorted((ROOT / "docs").rglob("*")):
        if file.is_file() and file.suffix.lower() in {".json", ".sql", ".mmd"}:
            reference_files.append(file.relative_to(ROOT).as_posix())
            content = file.read_text(encoding="utf-8-sig")
            if re.search(r"ai[-_]context", unquote(content), re.I):
                errors.append({"file": reference_files[-1], "error": "internal context reference"})
            if file.suffix.lower() == ".json":
                try:
                    json.loads(content)
                except ValueError as exc:
                    errors.append({"file": reference_files[-1], "error": "invalid JSON", "detail": str(exc)})
    catalog = ROOT / "docs/README.md"
    catalog_paths = set()
    if catalog.exists():
        for raw in re.findall(r"!?\[[^\]\n]*\]\(\s*(<[^>]+>|[^\s)]+)(?:\s+[^)]*)?\)", prose(catalog.read_text(encoding="utf-8-sig"))):
            split = urlsplit(unquote(raw.strip("<>")))
            if not split.scheme and not raw.startswith("//"):
                catalog_paths.add((catalog.parent / split.path).resolve())
    required = {file.resolve() for file in files if file != catalog}
    required.update((ROOT / name).resolve() for name in reference_files)
    for file in sorted(required - catalog_paths):
        errors.append({"file": "docs/README.md", "target": file.relative_to(ROOT).as_posix(), "error": "document missing from catalog"})
    return {"documents": len(files), "reference_files": reference_files, "local_links": local_links, "errors": errors}

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--json", type=Path)
    parser.add_argument("--skip-environment", action="store_true", help="For intermediate link audit only")
    args = parser.parse_args()
    report = check()
    if not args.skip_environment:
        result = subprocess.run([sys.executable, str(ROOT / "tools/update-environment-docs.py"), "--check"], cwd=ROOT, capture_output=True, text=True)
        if result.returncode:
            report["errors"].append({"error": "environment catalog mismatch", "detail": result.stdout + result.stderr})
    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        args.json.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=True))
    return 1 if report["errors"] else 0

if __name__ == "__main__":
    raise SystemExit(main())
