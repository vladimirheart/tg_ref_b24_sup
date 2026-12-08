"""Generate the public environment index from tracked examples/config/source only."""
from __future__ import annotations
import argparse
from collections import defaultdict
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
TARGET = ROOT / "docs/reference/environment-catalog.md"
SECRET = re.compile(r"PASSWORD|TOKEN$|SECRET|MASTER_KEY|ACCESS_KEY$|API_KEY$|REMEMBER_ME_KEY$", re.I)

def render() -> str:
    tracked = subprocess.check_output(["git", "ls-files"], cwd=ROOT).decode("utf-8").splitlines()
    refs: dict[str, set[str]] = defaultdict(set)
    examples: dict[str, set[str]] = defaultdict(set)
    for name in tracked:
        path = ROOT / name
        allowed = name == ".env.example" or name.startswith("docker-compose.") or (
            name.startswith(("spring-panel/src/main/", "java-bot/", "scripts/", "docker/"))
            and path.suffix in {".yml", ".yaml", ".java", ".sh", ".ps1", ".bat"}
            and "/src/test/" not in name and "/.mvn/" not in name)
        if not allowed or not path.is_file():
            continue
        source = path.read_text(encoding="utf-8-sig", errors="strict")
        patterns = [r"\$\{([A-Z][A-Z0-9_]{2,})(?=[:}])", r'System\.getenv\(\s*"([A-Z][A-Z0-9_]{2,})"\s*\)', r"\$env:([A-Z][A-Z0-9_]{2,})"]
        for pattern in patterns:
            for key in re.findall(pattern, source):
                refs[key].add(name)
        if name == ".env.example":
            for key, value in re.findall(r"^([A-Z][A-Z0-9_]+)=(.*)$", source, re.M):
                refs[key].add(name)
                examples[key].add(value.strip())
    lines = ["# Каталог переменных окружения", "",
        "Сформирован из отслеживаемых примеров, конфигурации и исходников. Рабочий `.env` не читается.",
        "Охват: `.env.example`, явные `${NAME}`/`${NAME:default}`, `System.getenv` и `$env:NAME` в выбранных config/source/scripts.",
        "Не включает все неявные Spring relaxed-binding имена, динамические host-secret refs и произвольные shell-переменные.",
        "Примеры не являются resolved production config: Compose overrides и environment роли имеют свой контекст.",
        "Несколько значений в шаблоне обозначают разные примеры, а не одновременную настройку.",
        "Значения секретов не публикуются. Полная семантика находится по ссылкам на владельцев настройки.", "",
        "Обновление: `python tools/update-environment-docs.py`. Проверка: `python tools/update-environment-docs.py --check`.",
        "См. [основные настройки](../environment_variables.md) и [конфигурацию](../configuration.md).", ""]
    groups: dict[str, list[str]] = defaultdict(list)
    for key in sorted(refs):
        group = key.split("_")[0] if "_" in key else "Прочие"
        groups[group].append(key)
    for group in sorted(groups):
        lines += [f"## {group}", "", "| Переменная | Пример из шаблона | Источники |", "| --- | --- | --- |"]
        for key in groups[group]:
            if SECRET.search(key):
                default = "закрытое значение"
            else:
                values = sorted(examples[key])
                default = "; ".join("`" + value.replace("|", "&#124;").replace("`", "&#96;") + "`" if value else "пусто" for value in values) if values else "см. источник"
            sources = sorted(refs[key], key=lambda value: (value != ".env.example", not value.startswith("docker-compose."), value))
            links = ", ".join(f"[{name}](../../{name})" for name in sources)
            lines.append(f"| `{key}` | {default} | {links} |")
        lines.append("")
    return "\n".join(lines) + "\n"

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    content = render()
    if args.check:
        if not TARGET.exists() or TARGET.read_text(encoding="utf-8") != content:
            print("Environment documentation is stale; run tools/update-environment-docs.py", file=sys.stderr)
            return 1
        print("Environment catalog: OK")
        return 0
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(content, encoding="utf-8", newline="\n")
    print("Updated docs/reference/environment-catalog.md")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
