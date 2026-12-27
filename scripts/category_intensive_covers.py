"""Replace repeated Intensive cover photos with distinct topical Commons files."""

import argparse
import html
import io
import json
import re
from collections import Counter
from pathlib import Path
from urllib.parse import quote, unquote, urljoin

import lxml.html
import requests
from PIL import Image, ImageDraw, ImageFont, ImageOps

from add_intensive_cover_illustrations import API, subject
from publish_session_1_2_tests import authorized_session


BASE = Path("data/intensive-cover-photos")
OUT = BASE / "unique"
SOURCES = BASE / "sources.json"
PLAN = OUT / "plan.json"
CATEGORY = {
    "TST-000214": "Perfume", "TST-000216": "Medical technology",
    "TST-000228": "Indigenous peoples of Brazil", "TST-000237": "Outdoor education",
    "TST-000240": "Boat trips", "TST-000243": "Food packaging",
    "TST-000244": "Tourism", "TST-000245": "Houses",
    "TST-000246": "Electric motorcycles", "TST-000248": "Plastic architecture",
    "TST-000250": "Farmers", "TST-000251": "Picture books",
    "TST-000252": "Pollen", "TST-000253": "Environmental science",
    "TST-000255": "Pigeons", "TST-000256": "Songwriters",
    "TST-000257": "Saffron", "TST-000258": "Calotype",
    "TST-000261": "Cars in Australia", "TST-000262": "Gamification",
    "TST-000263": "Office workers", "TST-000265": "Archaeological excavations",
    "TST-000266": "Office buildings", "TST-000268": "Washing machines",
    "TST-000270": "Hotels", "TST-000271": "Travel agencies",
    "TST-000275": "Workshops", "TST-000276": "Islands",
    "TST-000278": "Children's museums", "TST-000280": "Tapa cloth",
    "TST-000282": "Students", "TST-000283": "Middens",
    "TST-000284": "Sea urchins", "TST-000285": "Mathematics education",
    "TST-000287": "Snails", "TST-000288": "Sound art",
    "TST-000290": "Economics", "TST-000291": "Sneezing",
    "TST-000292": "Camping", "TST-000293": "Office relocation",
    "TST-000295": "Sea lions", "TST-000296": "Bookshops",
    "TST-000297": "Construction sites", "TST-000298": "Libraries",
    "TST-000299": "Autonomous underwater vehicles", "TST-000300": "Chocolate",
    "TST-000301": "Hiking", "TST-000302": "Office workers",
    "TST-000303": "Forensic linguistics", "TST-000304": "Night work",
    "TST-000305": "Party rooms", "TST-000306": "Historical villages",
    "TST-000307": "Hazardous waste", "TST-000308": "Whale sharks",
    "TST-000309": "Giraffes", "TST-000310": "Neanderthal tools",
    "TST-000311": "Papermaking", "TST-000313": "Dentists",
    "TST-000314": "Academic research", "TST-000315": "Australopithecus afarensis",
    "TST-000317": "Languages", "TST-000318": "Thylacine",
    "TST-000319": "Business cards", "TST-000320": "Green buildings",
    "TST-000322": "Animal camouflage", "TST-000323": "Cane toads",
    "TST-000324": "Dolls", "TST-000326": "Termite mounds",
    "TST-000327": "Tunnels in London", "TST-000328": "Gold textiles",
    "TST-000329": "Memory", "TST-000331": "Celebrities",
    "TST-000332": "Headphones", "TST-000333": "Plastics",
    "TST-000334": "Association football", "TST-000336": "Oceanography",
    "TST-000337": "Ancient coins", "TST-000338": "Optical illusions",
    "TST-000339": "Mothers and children",
}

CATEGORY.update({
    "TST-000214": "Fragrances", "TST-000248": "Plastic buildings",
    "TST-000253": "Environmental education", "TST-000258": "Calotypes",
    "TST-000261": "Automobiles in Australia", "TST-000280": "Textiles",
    "TST-000284": "Echinoidea", "TST-000285": "Mathematics",
    "TST-000293": "Offices", "TST-000295": "Otariinae",
    "TST-000303": "Linguistics", "TST-000304": "Night workers",
    "TST-000305": "Banquet halls", "TST-000306": "Museums",
    "TST-000308": "Rhincodon typus", "TST-000309": "Giraffa camelopardalis",
    "TST-000310": "Homo neanderthalensis", "TST-000314": "Research",
    "TST-000318": "Thylacinus cynocephalus", "TST-000323": "Rhinella marina",
    "TST-000328": "Embroidery",
})

REFINE = {
    "TST-000240": ("Boats", "tour boat in Lady Bird Lake"),
    "TST-000243": ("Food packaging", "Food packages (1)"),
    "TST-000251": ("Picture books", "A boy and a girl looking at a picture book"),
    "TST-000262": ("Video games", "ArcadeGames"),
    "TST-000263": ("Sneezing", "A man using a handkerchief"),
    "TST-000275": ("Conference rooms", "Sitzungszimmer SVP"),
    "TST-000283": ("Middens", "Archaeological Site (7743624868)"),
    "TST-000284": ("Echinoidea", "Black sea urchin"),
    "TST-000285": ("Classrooms", "20230709 English classroom in school"),
    "TST-000291": ("Sneezing", "Sneeze.JPG"),
    "TST-000295": ("Otariinae", "California sea lion in La Jolla"),
    "TST-000296": ("Bookshops", "Book Store (50681267233)"),
    "TST-000298": ("Libraries", "Bookshelf browsing in a cozy library"),
    "TST-000307": ("Hazardous waste", "Drums with toxic waste"),
    "TST-000311": ("Papermaking", "2021 PapiermuehlePresse"),
    "TST-000314": ("Research", "Mitarbeiterin der EMPA"),
    "TST-000320": ("Vertical gardens", "New Bridge Street House living wall"),
    "TST-000322": ("Animal camouflage", "Camouflaging Moth on a Wall"),
    "TST-000329": ("Chess competitions", "Sahovska olimpiada Bled 2002 1"),
    "TST-000333": ("Plastics", "Plastic objects.jpg"),
}

HEADERS = {"User-Agent": "TheIELTSSpellsCoverCurator/3.0 (educational test bank; contact: example@example.org)"}


def page(session, url):
    response = session.get(url, headers=HEADERS, timeout=25)
    if response.status_code != 200:
        return None
    return lxml.html.fromstring(response.content)


def files_for_category(session, category):
    root = page(session, "https://commons.wikimedia.org/wiki/Category:" + quote(category.replace(" ", "_")))
    if root is None:
        return []
    links = root.xpath('//a[contains(@href,"/wiki/File:")]/@href')
    return list(dict.fromkeys(unquote(link.split("/wiki/File:", 1)[1]).replace("_", " ") for link in links))


def info_for_file(session, name):
    root = page(session, "https://commons.wikimedia.org/wiki/File:" + quote(name.replace(" ", "_")))
    if root is None:
        return None
    images = root.xpath('//*[@id="file"]//a[contains(@href,"upload.wikimedia.org")]/@href')
    if not images:
        return None
    url = html.unescape(images[0]).split("?", 1)[0]
    license_links = root.xpath('//*[contains(@class,"licensetpl_link")]/@href')
    if not license_links:
        license_links = root.xpath('//*[contains(@class,"licensetpl")]/a/@href')
    license_name = root.xpath('//*[contains(@class,"licensetpl_short")]/text()')
    author = root.xpath('//td[@id="fileinfotpl_aut"]/following-sibling::td[1]//text()')
    author = " ".join(part.strip() for part in author if part.strip())[:100]
    return {"file": name, "url": "https://commons.wikimedia.org/wiki/Special:FilePath/" + quote(name.replace(" ", "_")) + "?width=1200",
            "source": "https://commons.wikimedia.org/wiki/File:" + quote(name.replace(" ", "_")),
            "license": " ".join(x.strip() for x in license_name if x.strip())[:60] or "Wikimedia Commons",
            "licenseUrl": license_links[0] if license_links else "",
            "artist": author or "Wikimedia Commons"}


def make_cover(session, item, path):
    response = session.get(item["url"], headers=HEADERS, timeout=45)
    response.raise_for_status()
    image = Image.open(io.BytesIO(response.content)).convert("RGB")
    if min(image.size) < 350:
        raise ValueError("Image too small")
    image = ImageOps.fit(image, (1200, 540), method=Image.Resampling.LANCZOS)
    layer = Image.new("RGBA", image.size)
    ImageDraw.Draw(layer).rectangle((0, 490, 1200, 540), fill=(0, 0, 0, 205))
    image = Image.alpha_composite(image.convert("RGBA"), layer).convert("RGB")
    label = f"Ảnh: {item['artist'][:65]} · {item['license']} · Wikimedia Commons"
    ImageDraw.Draw(image).text((18, 500), label,
                               font=ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf", 19), fill="white")
    image.save(path, "JPEG", quality=90, optimize=True)


def prepare():
    rows = json.loads(SOURCES.read_text(encoding="utf-8"))
    seen = set()
    duplicated = []
    for row in rows:
        if row["file"] in seen:
            duplicated.append(row)
        seen.add(row["file"])
    assert len(duplicated) == len(CATEGORY) == 79
    OUT.mkdir(exist_ok=True)
    session = requests.Session()
    category_files = {}
    plan = []
    used_files = {row["file"] for row in rows}
    for row in duplicated:
        code = row["code"]
        category = CATEGORY[code]
        if category not in category_files:
            category_files[category] = files_for_category(session, category)
        names = category_files[category]
        names = sorted(names, key=lambda name: (
            not name.lower().endswith((".jpg", ".jpeg")),
            category.split()[0].lower() not in name.lower(),
            any(word in name.lower() for word in ("logo", "icon", "diagram", "wiki", "map")),
            len(name),
        ))
        print("CATEGORY", code, category, len(names), flush=True)
        for name in names:
            if name in used_files or not name.lower().endswith((".jpg", ".jpeg", ".png", ".webp")):
                continue
            info = info_for_file(session, name)
            if not info:
                continue
            try:
                path = OUT / f"{code}.jpg"
                make_cover(session, info, path)
            except Exception:
                continue
            used_files.add(name)
            plan.append({"code": code, "id": row["id"], "title": row["title"],
                         "category": category, "path": str(path), **info})
            print("READY", code, name[:70], flush=True)
            PLAN.write_text(json.dumps(plan, ensure_ascii=False, indent=2), encoding="utf-8")
            break
        else:
            print("NO_PHOTO", code, category, flush=True)
    print("PREPARED", len(plan), "OF", len(duplicated), flush=True)


def apply():
    rows = json.loads(PLAN.read_text(encoding="utf-8"))
    session = authorized_session("phong20040610a4@gmail.com")
    for item in rows:
        endpoint = f"{API}/admin/test-bank/{item['id']}"
        response = session.get(endpoint, timeout=30)
        response.raise_for_status()
        detail = response.json()
        current = detail["builderContent"].get("coverImage") or {}
        if detail["status"] != "DRAFT" or detail["code"] != item["code"]:
            raise RuntimeError(f"Test changed: {item['code']}")
        if item["source"] in current.get("altText", "") and item["artist"] in current.get("altText", ""):
            continue
        if not current.get("altText", "").startswith("Ảnh thật minh họa"):
            raise RuntimeError(f"Cover changed by another editor: {item['code']}")
        with open(item["path"], "rb") as image:
            upload = session.post(f"{API}/admin/library/media",
                                  files={"file": (f"{item['code']}.jpg", image, "image/jpeg")}, timeout=90)
        upload.raise_for_status()
        asset = upload.json()
        detail["builderContent"]["coverImage"] = {
            "assetId": asset["id"], "fileUrl": asset["fileUrl"], "filename": asset["filename"],
            "altText": (f"Ảnh thật minh họa {subject(item['title'])}. Nguồn ảnh: "
                        f"{item['artist']}, {item['license']}, {item['source']}")[:300],
            "width": (asset.get("dimensions") or {}).get("width"),
            "height": (asset.get("dimensions") or {}).get("height"),
        }
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes",
                    "version", "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        update = session.put(endpoint, json=payload, timeout=60)
        update.raise_for_status()
        print("UPDATED", item["code"], flush=True)


def refine():
    rows = json.loads(PLAN.read_text(encoding="utf-8"))
    by_code = {row["code"]: row for row in rows}
    session = requests.Session()
    for code, (category, fragment) in REFINE.items():
        item = by_code[code]
        names = files_for_category(session, category)
        name = next((name for name in names if fragment.lower() in name.lower()), None)
        if not name:
            raise RuntimeError(f"Photo not found for {code}: {fragment}")
        info = info_for_file(session, name)
        if not info:
            raise RuntimeError(f"Metadata not found for {code}: {name}")
        make_cover(session, info, item["path"])
        item.update({"category": category, **info})
        print("REFINED", code, name, flush=True)
    PLAN.write_text(json.dumps(rows, ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--prepare", action="store_true")
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--refine", action="store_true")
    args = parser.parse_args()
    if args.prepare:
        prepare()
    if args.refine:
        refine()
    if args.apply:
        apply()
