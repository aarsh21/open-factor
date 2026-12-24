#!/usr/bin/env python3
"""Builds the website into site/dist. Python only, nothing to install.

    python3 site/build.py            build once
    python3 site/build.py --serve    build, then open it on http://localhost:4173

Everything the page claims is read from the app: the colours from Palette.kt, the foods and exercises from the
bundled catalogs, the version from whats-new.json. If the app changes and a number on the page would be wrong,
the build stops.
"""
import csv, hashlib, html, json, re, shutil, sys
from pathlib import Path

SITE = Path(__file__).resolve().parent
ROOT = SITE.parent
APP = ROOT / "openfactor/app/src/main"
DIST = SITE / "dist"
HOME = "https://aarsh21.github.io/open-factor/"


def colours():
    """Charcoal, dark: the look the app ships with."""
    source = (APP / "java/org/openfactor/app/Palette.kt").read_text(encoding="utf8")
    body = re.search(r"\(AppPalette\.CHARCOAL to true\) to tokens\((.*?)\),\n", source, re.S)[1]
    app = {k: "#" + v.lower() for k, v in re.findall(r"(\w+) = 0xFF([0-9A-F]{6})", body)}
    # White has to be readable on the button, so it takes the blue of the light theme.
    light = re.search(r"\(AppPalette\.CHARCOAL to false\) to tokens\(.*?accent = 0xFF([0-9A-F]{6})", source, re.S)[1]
    values = {"accent": app["accent"], "blue": "#" + light.lower(), "food": app["food"], "on-food": app["onFood"], "done": app["complete"], "on-done": app["onComplete"]}
    return ":root{" + ";".join(f"--{k}:{v}" for k, v in values.items()) + "}"


def catalogs():
    with open(APP / "assets/foods/catalog.tsv", encoding="utf8", newline="") as file:
        rows = list(csv.DictReader(file, delimiter="\t", quoting=csv.QUOTE_NONE))
    foods = []
    for row in rows:
        unit, grams = row["measures"].split(";")[0].rsplit("=", 1)
        names = [row["hindi"], *(a.strip() for a in row["aliases"].split(","))]
        foods.append([row["name"], round(float(row["kcal"]) * float(grams) / 100), unit, float(grams), int(row["prominence"] or 0), int(row["kind"] == "recipe"), "|".join(n for n in names if n)])
    exercises = [[e["name"], e["muscle"], "|".join(e["aliases"]), int(e["searchBoost"])] for e in json.loads((APP / "assets/catalog.json").read_text(encoding="utf8"))]
    return rows, foods, exercises


def check_meal(rows, page):
    """The meal on the page has to add up the way the app adds it up."""
    known = {row["id"]: row for row in rows}
    lines = re.findall(r'data-food="([^"]+)" data-unit="([^"]+)" data-kcal="([^"]+)"', page)
    assert len(lines) == 4, "The meal has four foods"
    for food, unit, kcal in lines:
        grams = dict(m.rsplit("=", 1) for m in known[food]["measures"].split(";"))[unit]
        real = float(known[food]["kcal"]) * float(grams) / 100
        assert abs(real - float(kcal)) < .06, f"{food}: the page says {kcal} kcal for 1 {unit}, the app says {real:.2f}"


def build():
    rows, foods, exercises = catalogs()
    page = (SITE / "index.html").read_text(encoding="utf8")
    check_meal(rows, page)
    news = json.loads((APP / "assets/whats-new.json").read_text(encoding="utf8"))

    shutil.rmtree(DIST, ignore_errors=True)
    shutil.copytree(SITE / "media", DIST / "media")
    shutil.copytree(SITE / "fonts", DIST / "fonts")
    shutil.copy2(ROOT / "docs/media/open-factor.mp4", DIST / "media/open-factor.mp4")
    (DIST / "names.json").write_text(json.dumps({"foods": foods, "exercises": exercises}, ensure_ascii=False, separators=(",", ":")), encoding="utf8")

    css = colours() + "\n" + (SITE / "style.css").read_text(encoding="utf8")
    script = (SITE / "main.js").read_text(encoding="utf8")
    (DIST / "style.css").write_text(css, encoding="utf8")
    (DIST / "main.js").write_text(script, encoding="utf8")
    stamp = hashlib.sha256((css + script).encode()).hexdigest()[:8]
    for key, value in {
        "version": news[0]["version"], "foods": f"{len(foods):,}", "exercises": f"{len(exercises):,}", "stamp": stamp,
    }.items():
        page = page.replace("{{" + key + "}}", html.escape(value))
    page = page.replace("{{about}}", json.dumps({
        "@context": "https://schema.org", "@type": "MobileApplication", "name": "Open Factor", "operatingSystem": "Android 8.0 or newer",
        "applicationCategory": "HealthApplication", "softwareVersion": news[0]["version"], "datePublished": news[0]["date"], "url": HOME,
        "license": "https://opensource.org/license/mit", "offers": {"@type": "Offer", "price": "0", "priceCurrency": "INR"},
    }, separators=(",", ":")))
    page = page.replace("{{qr}}", (SITE / "qr.svg").read_text(encoding="utf8").strip())
    left = re.findall(r"\{\{.*?\}\}", page)
    assert not left, f"Nothing fills {left}"
    (DIST / "index.html").write_text(page, encoding="utf8")
    shutil.copy2(SITE / "404.html", DIST / "404.html")
    (DIST / "robots.txt").write_text(f"User-agent: *\nAllow: /\nSitemap: {HOME}sitemap.xml\n", encoding="utf8")
    (DIST / "sitemap.xml").write_text(f'<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"><url><loc>{HOME}</loc><lastmod>{news[0]["date"]}</lastmod></url></urlset>\n', encoding="utf8")
    size = sum(f.stat().st_size for f in DIST.rglob("*") if f.is_file())
    print(f"Built {DIST.relative_to(ROOT)}: {len(foods):,} foods, {len(exercises):,} exercises, {size / 1e6:.1f} MB")


if __name__ == "__main__":
    build()
    if "--serve" in sys.argv:
        import functools, http.server
        print("http://localhost:4173")
        http.server.ThreadingHTTPServer(("127.0.0.1", 4173), functools.partial(http.server.SimpleHTTPRequestHandler, directory=DIST)).serve_forever()
