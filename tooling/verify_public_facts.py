#!/usr/bin/env python3
"""One version, one opening line and true numbers in every place that introduces the app."""
import html
import json
from pathlib import Path
import re
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
import nightly

ROOT = Path(__file__).resolve().parents[1]
APP = "openfactor/app/src/main/assets"
# The owner found 650 words too many.
SITE_WORDS = 340


def page_words(page: str) -> int:
    body = re.sub(r"<(script|style|svg)\b.*?</\1>", " ", page[page.index("<body"):], flags=re.S)
    return len(html.unescape(re.sub(r"<[^>]+>", " ", body)).split())


def problems(root: Path = ROOT) -> list[str]:
    def read(name):
        return (root / name).read_text(encoding="utf8")

    result = []
    build = read("openfactor/app/build.gradle.kts")
    version = re.search(r'versionName = "([0-9.]+)"', build)[1]
    code = int(re.search(r"versionCode = (\d+)", build)[1])
    newest = json.loads(read(f"{APP}/whats-new.json"))[0]
    readme, page = read("README.md"), read("site/index.html")
    if code != nightly.stable_code(version):
        result.append(f"versionCode of {version} must be {nightly.stable_code(version)}: above every nightly before it")
    if newest["version"] != version:
        result.append(f"whats-new.json starts at {newest['version']}, the app is {version}")
    if not (root / f"docs/open-factor/releases/v{version}.md").is_file():
        result.append(f"docs/open-factor/releases/v{version}.md is missing: the release job stops without it")
    if f"[What’s new in {version}](docs/open-factor/releases/v{version}.md)" not in readme:
        result.append(f"README.md does not link to what is new in {version}")
    line = html.unescape(re.sub(r"<[^>]+>", "", re.search(r"<h1[^>]*>(.*?)</h1>", page, re.S)[1])).strip()
    opening = json.loads(read("promo/film/cues.json"))["scenes"][0]["text"]
    for place, text in {"README.md": re.search(r"\n\*\*(.+?)\*\*", readme)[1], "the video": opening}.items():
        if line not in text:
            result.append(f"{place} opens with “{text}”, the website with “{line}”")
    foods = len(read(f"{APP}/foods/catalog.tsv").splitlines()) - 1
    exercises = len(json.loads(read(f"{APP}/catalog.json")))
    for count, noun in ((foods, "foods and dishes"), (exercises, "exercises")):
        if f"{count:,} {noun}" not in readme:
            result.append(f"README.md should say {count:,} {noun}")
    if page_words(page) > SITE_WORDS:
        result.append(f"The website has {page_words(page)} words, the limit is {SITE_WORDS}")
    return result


def main() -> int:
    result = problems()
    print("\n".join(result) or "Public facts passed: version, opening line, counts and length agree")
    return int(bool(result))


if __name__ == "__main__":
    raise SystemExit(main())
