"""Prepare distinct Commons images for Intensive test covers and apply them safely."""

import argparse
import html
import io
import json
import re
import time
from collections import Counter
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

import requests
from PIL import Image, ImageDraw, ImageFont, ImageOps

from add_intensive_cover_illustrations import API, subject
from publish_session_1_2_tests import authorized_session


BASE = Path("data/intensive-cover-photos")
OUT = BASE / "distinct"
SOURCE = BASE / "sources.json"
PLAN = OUT / "plan.json"
SEARCH = {
    "TST-000202": "migrating bird", "TST-000203": "hurricane satellite", "TST-000204": "human brain",
    "TST-000205": "John Ray naturalist", "TST-000206": "forest trees", "TST-000207": "flower field",
    "TST-000209": "car production line", "TST-000210": "medicinal herbs", "TST-000211": "Halley research station",
    "TST-000212": "Australian parrot", "TST-000213": "chocolate making", "TST-000214": "flowers scent",
    "TST-000215": "sleeping person", "TST-000216": "medical technology", "TST-000217": "seed dispersal",
    "TST-000218": "language classroom", "TST-000225": "musician orchestra", "TST-000226": "Voynich manuscript",
    "TST-000227": "tuatara", "TST-000228": "Piraha people", "TST-000229": "Australian landscape",
    "TST-000230": "cooking kitchen", "TST-000231": "athlete performance", "TST-000232": "eye vision",
    "TST-000233": "Montana resort hotel", "TST-000234": "Brisbane fun run", "TST-000235": "strawberry farm",
    "TST-000236": "beach cleanup", "TST-000237": "outdoor education", "TST-000238": "bicycle shop",
    "TST-000240": "boat sea trip", "TST-000241": "Iron Age village", "TST-000243": "food packaging",
    "TST-000244": "tourism research", "TST-000245": "house prices", "TST-000246": "electric motorcycle",
    "TST-000247": "product design", "TST-000248": "plastic building", "TST-000249": "oral history interview",
    "TST-000250": "farmers field", "TST-000251": "picture books", "TST-000252": "pollen allergy",
    "TST-000253": "environmental science", "TST-000254": "health visitor", "TST-000255": "pigeon bird",
    "TST-000256": "songwriting", "TST-000257": "saffron flower", "TST-000258": "calotype photography",
    "TST-000260": "university graduates", "TST-000261": "Australian cars historic", "TST-000262": "gamification",
    "TST-000263": "office worker sick", "TST-000264": "hospital garden", "TST-000265": "archaeological excavation",
    "TST-000266": "office design", "TST-000267": "Antikythera mechanism", "TST-000268": "washing machine",
    "TST-000269": "campsite", "TST-000270": "hotel accommodation", "TST-000271": "travel agency",
    "TST-000274": "sailing school", "TST-000275": "workshop classroom", "TST-000276": "island holiday",
    "TST-000277": "swimming lessons", "TST-000278": "children museum", "TST-000279": "mosquito net",
    "TST-000280": "tapa cloth", "TST-000282": "student group project", "TST-000283": "Maori midden",
    "TST-000284": "red sea urchin", "TST-000285": "mathematics classroom", "TST-000286": "African art",
    "TST-000287": "snail", "TST-000288": "soundscape microphone", "TST-000289": "tax forms",
    "TST-000290": "economics trust", "TST-000291": "sneezing", "TST-000292": "tent campsite",
    "TST-000293": "office relocation", "TST-000295": "sea lion tracking", "TST-000296": "bookshop",
    "TST-000297": "building construction", "TST-000298": "library bookshelves", "TST-000299": "autonomous underwater vehicle",
    "TST-000300": "chocolate magazine", "TST-000301": "walking holiday", "TST-000302": "office employees",
    "TST-000303": "forensic linguistics", "TST-000304": "night shift worker", "TST-000305": "party venue",
    "TST-000306": "historic village", "TST-000307": "hazardous waste", "TST-000308": "whale shark",
    "TST-000309": "giraffe wild", "TST-000310": "Neanderthal tools", "TST-000311": "papermaking",
    "TST-000312": "tomato plant", "TST-000313": "flying dentist Australia", "TST-000314": "verbal reasoning",
    "TST-000315": "Lucy australopithecus", "TST-000316": "roller coaster", "TST-000317": "linguistic diversity",
    "TST-000318": "thylacine", "TST-000319": "business card", "TST-000320": "biophilic architecture",
    "TST-000321": "natural rubber tree", "TST-000322": "camouflaged animal", "TST-000323": "cane toad",
    "TST-000324": "antique dolls", "TST-000326": "termite mound", "TST-000327": "Thames tunnel",
    "TST-000328": "gold textile", "TST-000329": "memory competition", "TST-000331": "celebrity red carpet",
    "TST-000332": "headphones", "TST-000333": "plastic production", "TST-000334": "soccer match",
    "TST-000335": "art museum", "TST-000336": "ocean hydrophone", "TST-000337": "ancient coins",
    "TST-000338": "optical illusion art", "TST-000339": "mother singing baby",
}


def commons(session, query):
    for attempt in range(2):
            response = session.get("https://commons.wikimedia.org/w/api.php", params={
                "action": "query", "generator": "search", "gsrsearch": query,
                "gsrnamespace": 6, "gsrlimit": 10, "prop": "imageinfo",
                "iiprop": "url|size|mime", "iiurlwidth": 1200,
                "format": "json",
            }, timeout=40)
            if response.status_code == 200:
                data = response.json()
                if "query" in data:
                    pages = sorted(data["query"]["pages"].values(), key=lambda x: x.get("index", 100))
                    if any((page.get("imageinfo") or [{}])[0].get("mime") in
                           {"image/jpeg", "image/png", "image/webp"} for page in pages):
                        time.sleep(1)
                        return pages
                return []
            time.sleep(int(response.headers.get("Retry-After") or attempt + 1))
    return []


def clean(value):
    return re.sub(r"<[^>]+>", "", html.unescape(value or "")).replace("\n", " ").strip()


def choose(pages, used, query):
    terms = set(re.findall(r"[a-z]{4,}", query.lower()))
    options = []
    for page in pages:
        info = (page.get("imageinfo") or [{}])[0]
        name = page["title"].removeprefix("File:")
        if name in used or info.get("mime") not in {"image/jpeg", "image/png", "image/webp"}:
            continue
        if info.get("width", 0) < 700 or info.get("height", 0) < 350:
            continue
        if not info.get("thumburl"):
            continue
        lower = name.lower()
        matches = sum(term in lower for term in terms)
        score = matches * 10 + (info["width"] >= info["height"]) * 4
        score -= 7 if any(word in lower for word in ("icon", "logo", "flag", "poster", "screenshot")) else 0
        options.append((score, -page.get("index", 100), page, info))
    if not options:
        return None
    _, _, page, info = max(options, key=lambda x: (x[0], x[1]))
    return {"file": page["title"].removeprefix("File:"), "url": info["thumburl"],
            "license": "", "artist": "", "source": "https://commons.wikimedia.org/wiki/" + page["title"].replace(" ", "_")}


def add_credits(session, selected):
    for start in range(0, len(selected), 20):
        batch = selected[start:start + 20]
        response = session.get("https://commons.wikimedia.org/w/api.php", params={
            "action": "query", "titles": "|".join("File:" + row["file"] for row in batch),
            "prop": "imageinfo", "iiprop": "extmetadata", "format": "json",
        }, timeout=40)
        response.raise_for_status()
        pages = response.json().get("query", {}).get("pages", {}).values()
        credits = {}
        for page in pages:
            meta = (page.get("imageinfo") or [{}])[0].get("extmetadata") or {}
            credits[page["title"].replace("_", " ").removeprefix("File:")] = {
                "license": clean(meta.get("LicenseShortName", {}).get("value")),
                "artist": clean(meta.get("Artist", {}).get("value"))[:100],
            }
        for row in batch:
            row.update(credits.get(row["file"].replace("_", " "), {}))
        time.sleep(1)


def make_image(session, item, path):
    response = session.get(item["url"], timeout=60)
    response.raise_for_status()
    image = Image.open(io.BytesIO(response.content)).convert("RGB")
    if min(image.size) < 350:
        raise ValueError("Image too small")
    image = ImageOps.fit(image, (1200, 540), method=Image.Resampling.LANCZOS)
    layer = Image.new("RGBA", image.size)
    ImageDraw.Draw(layer).rectangle((0, 490, 1200, 540), fill=(0, 0, 0, 205))
    image = Image.alpha_composite(image.convert("RGBA"), layer).convert("RGB")
    label = f"Ảnh: {item['artist'][:65] or 'Wikimedia Commons'} · {item['license']} · Wikimedia Commons"
    ImageDraw.Draw(image).text((18, 500), label,
                               font=ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf", 19), fill="white")
    image.save(path, "JPEG", quality=90, optimize=True)


def prepare():
    rows = json.loads(SOURCE.read_text(encoding="utf-8"))
    assert len(rows) == len(SEARCH), "Search mapping must cover all newly attached photos"
    OUT.mkdir(exist_ok=True)
    session = requests.Session()
    session.headers["User-Agent"] = "TheIELTSSpellsCoverCurator/2.0 (educational test bank)"
    used = set()
    plan = []

    def discover(row):
        worker = requests.Session()
        worker.headers["User-Agent"] = session.headers["User-Agent"]
        query = SEARCH[row["code"]]
        pages = commons(worker, query.split()[-1])
        return row["code"], pages

    discovered = {}
    with ThreadPoolExecutor(max_workers=1) as pool:
        futures = [pool.submit(discover, row) for row in rows]
        for future in as_completed(futures):
            code, pages = future.result()
            discovered[code] = pages
            print("SEARCHED", code, len(pages), flush=True)

    selected = []
    for row in rows:
        code = row["code"]
        query = SEARCH[code]
        picked = choose(discovered[code], used, query)
        if not picked:
            print("NO_MATCH", code, query, flush=True)
            continue
        used.add(picked["file"])
        selected.append({"code": code, "id": row["id"], "title": row["title"],
                         "oldAsset": row["oldAsset"], "query": query, **picked})
    add_credits(session, selected)
    for picked in selected:
        code = picked["code"]
        if not picked["license"]:
            print("NO_LICENSE", code, flush=True)
            continue
        try:
            path = OUT / f"{code}.jpg"
            make_image(session, picked, path)
            plan.append({**picked, "path": str(path)})
            print("READY", code, picked["file"][:65], flush=True)
        except Exception as exc:
            print("FAILED", code, str(exc)[:120], flush=True)
        PLAN.write_text(json.dumps(plan, ensure_ascii=False, indent=2), encoding="utf-8")
    print("PREPARED", len(plan), "UNIQUE", len(used), flush=True)


def apply():
    rows = json.loads(PLAN.read_text(encoding="utf-8"))
    session = authorized_session("phong20040610a4@gmail.com")
    done = 0
    for row in rows:
        endpoint = f"{API}/admin/test-bank/{row['id']}"
        detail_response = session.get(endpoint, timeout=30)
        detail_response.raise_for_status()
        detail = detail_response.json()
        cover = detail["builderContent"].get("coverImage") or {}
        if detail["status"] != "DRAFT" or detail["code"] != row["code"]:
            raise RuntimeError(f"Test status/code changed: {row['code']}")
        if cover.get("altText", "").find(row["source"]) >= 0:
            continue
        if not cover.get("altText", "").startswith("Ảnh thật minh họa"):
            raise RuntimeError(f"Cover changed by another editor: {row['code']}")
        with open(row["path"], "rb") as image:
            upload = session.post(f"{API}/admin/library/media",
                                  files={"file": (f"{row['code']}.jpg", image, "image/jpeg")}, timeout=90)
        upload.raise_for_status()
        asset = upload.json()
        detail["builderContent"]["coverImage"] = {
            "assetId": asset["id"], "fileUrl": asset["fileUrl"], "filename": asset["filename"],
            "altText": (f"Ảnh thật minh họa {subject(row['title'])}. Nguồn ảnh: "
                        f"{row['artist'] or 'Wikimedia Commons'}, {row['license']}, {row['source']}")[:300],
            "width": (asset.get("dimensions") or {}).get("width"),
            "height": (asset.get("dimensions") or {}).get("height"),
        }
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes",
                    "version", "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        update = session.put(endpoint, json=payload, timeout=60)
        update.raise_for_status()
        if update.json()["builderContent"]["coverImage"]["assetId"] != asset["id"]:
            raise RuntimeError(f"Image not saved: {row['code']}")
        done += 1
        print("UPDATED", row["code"], flush=True)
    print("DONE", done, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--prepare", action="store_true")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    if args.prepare:
        prepare()
    if args.apply:
        apply()
