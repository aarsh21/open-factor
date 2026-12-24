#!/usr/bin/env python3
"""Keep the text agents are given short and true: a word budget, live links, and names that exist."""
from pathlib import Path
import re
import subprocess

# Read in every session, or before every UI change. A new line has to replace one, or become a check.
BUDGET = {"AGENTS.md": 350, "DESIGN.md": 900}
# Records of a moment. They describe what was true then and are not kept up to date.
RECORDS = re.compile(r"docs/open-factor/(?:releases|reviews|media-handoff)/|\.impeccable/|backup-stress-test")
FILE = r"[\w./-]+\.(?:kt|kts|md|py|json|yml|html|js|css|sh|txt)"
CODE = {".kt", ".kts", ".py", ".go", ".ts", ".js", ".yml", ".json", ".xml", ".css", ".html"}


def tokens(text: str) -> list[str]:
    """Backticked names that must exist somewhere: files, paths and identifiers with a capital inside."""
    names = re.findall(r"`([^`\n]+)`", text)
    return [name for name in names if re.fullmatch(rf"[\w./-]+/|{FILE}|[A-Z]\w*\.\w+|\w*[a-z][A-Z]\w*(?:\(\))?|[A-Z][a-z]\w+", name)]


def problems(root: Path, files: list[str]) -> list[str]:
    result = []
    for name, budget in BUDGET.items():
        words = len((root / name).read_text(encoding="utf8").split())
        if words > budget:
            result.append(f"{name}: {words} words, the limit is {budget}. Replace a line, or turn one into a check")
    base = {Path(name).name for name in files}
    known = set()
    for name in files:
        if Path(name).suffix in CODE and (root / name).is_file() and (root / name).stat().st_size < 500_000:
            known.update(re.findall(r"\w+", (root / name).read_text(encoding="utf8", errors="ignore")))
    for name in BUDGET:
        for token in tokens((root / name).read_text(encoding="utf8")):
            place = Path(token.rstrip("/"))
            if "/" in token or re.fullmatch(FILE, token):
                exists = place.name in base or any(f"/{place.as_posix()}/" in f"/{file}" for file in files)
            else:
                exists = all(part in known for part in re.findall(r"\w+", token))
            if not exists:
                result.append(f"{name}: `{token}` is not in the repository any more")
    for name in files:
        if not name.endswith(".md") or RECORDS.search(name) or not (root / name).is_file():
            continue
        for link in re.findall(r"\]\(([^)#\s]+)(?:#[^)]*)?\)", (root / name).read_text(encoding="utf8")):
            if not re.match(r"[a-z]+:", link) and not (root / name).parent.joinpath(link).exists():
                result.append(f"{name}: the link to {link} goes nowhere")
    return result


def main() -> int:
    root = Path(__file__).resolve().parents[1]
    files = subprocess.check_output(["git", "ls-files", "--cached", "--others", "--exclude-standard"], cwd=root, text=True).splitlines()
    result = problems(root, files)
    print("\n".join(result) or "Agent text passed: " + ", ".join(f"{name} {len((root / name).read_text().split())}/{budget} words" for name, budget in BUDGET.items()))
    return int(bool(result))


if __name__ == "__main__":
    raise SystemExit(main())
