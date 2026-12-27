"""Replace the temporary illustrated Intensive covers with real Commons photos."""

import argparse
import html
import io
import json
import re
import time
from pathlib import Path
from urllib.parse import quote

import requests
from PIL import Image, ImageDraw, ImageFont, ImageOps

from add_intensive_cover_illustrations import API, icon_for, subject
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


OUT = Path("data/intensive-cover-photos")
ARTICLES = {
    "🐦": "Bird", "🌪️": "Tropical cyclone", "🧠": "Human brain",
    "🌿": "Plant", "🍫": "Chocolate", "🧊": "Halley Research Station",
    "🌙": "Moon", "🌸": "Flower", "🏥": "Hospital",
    "🗣️": "Classroom", "🎵": "Orchestra", "📚": "Book",
    "🦎": "Tuatara", "🏺": "Archaeology", "🏞️": "Landscape",
    "🍽️": "Cooking", "⭐": "Association football", "📷": "Photography",
    "🏠": "House", "🚶": "Hiking", "🍓": "Strawberry",
    "🌊": "Ocean", "🚲": "Bicycle", "⛵": "Sailing",
    "⛺": "Camping", "📦": "Cardboard box", "🏢": "Architecture",
    "⚙️": "Machine", "🏭": "Factory", "🔬": "Laboratory",
    "🌳": "Garden", "🧺": "Washing machine", "🏊": "Swimming",
    "🦟": "Mosquito net", "🎨": "Art", "🪙": "Ancient Greek coinage",
    "🚇": "Tunnel", "📖": "Book", "🎧": "Headphones",
}


def article_for(title):
    lower = title.lower()
    for phrase, article in (
        ("herbal medicine", "Herbal medicine"),
        ("flower power", "Flower"),
        ("john ray", "John Ray"),
        ("tomato", "Tomato"),
        ("travelling plants", "Seed dispersal"),
        ("rubber", "Natural rubber"),
        ("australian parrots", "Parrot"),
    ):
        if phrase in lower:
            return article
    return ARTICLES[icon_for(title)]


def generated_tests():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select id::text, code, title, status::text,
                          builder_content -> 'coverImage' ->> 'assetId'
                    from public.tests
                    where catalog_collection = 'INTENSIVE'
                      and builder_content -> 'coverImage' ->> 'filename' like 'TST-%.jpg'
                      and builder_content -> 'coverImage' ->> 'altText' like 'Ảnh minh họa %'
                    order by code""")
        return cursor.fetchall()


def wiki_get(session, params, host="en.wikipedia.org"):
    for attempt in range(5):
        response = session.get(f"https://{host}/w/api.php", params=params, timeout=35)
        if response.status_code == 200:
            try:
                result = response.json()
                if not result.get("error"):
                    return result
            except ValueError:
                pass
        time.sleep(2 * (attempt + 1))
    raise RuntimeError(f"Wikipedia metadata unavailable for {params.get('titles')}")


def article_images(session, article_names):
    found = {}
    names = sorted(set(article_names))
    for start in range(0, len(names), 20):
        result = wiki_get(session, {
            "action": "query", "titles": "|".join(names[start:start + 20]),
            "prop": "pageimages", "pithumbsize": 1200, "format": "json",
        })
        for page in result.get("query", {}).get("pages", {}).values():
            if page.get("pageimage") and page.get("thumbnail"):
                found[page["title"]] = page
    return found


def image_credits(session, pages):
    result = {}
    names = ["File:" + page["pageimage"] for page in pages.values()]
    for start in range(0, len(names), 20):
        data = wiki_get(session, {
            "action": "query", "titles": "|".join(names[start:start + 20]),
            "prop": "imageinfo", "iiprop": "extmetadata", "format": "json",
        }, host="commons.wikimedia.org")
        for page in data.get("query", {}).get("pages", {}).values():
            info = (page.get("imageinfo") or [{}])[0].get("extmetadata", {})
            clean = lambda value: re.sub(r"<[^>]+>", "", html.unescape(value or "")).strip()
            result[page["title"].replace("_", " ")] = {
                "license": clean(info.get("LicenseShortName", {}).get("value")),
                "artist": clean(info.get("Artist", {}).get("value"))[:100],
                "source": info.get("ImageDescriptionUrl", {}).get("value", ""),
            }
    return result


def photo_bytes(session, file_name, credit):
    url = "https://commons.wikimedia.org/wiki/Special:FilePath/" + quote(file_name) + "?width=1200"
    for attempt in range(5):
        response = session.get(url, timeout=45)
        if response.status_code not in (429, 502, 503, 504):
            break
        time.sleep(3 * (attempt + 1))
    response.raise_for_status()
    if not response.headers.get("content-type", "").startswith("image/"):
        raise RuntimeError("Commons did not return an image")
    source = Image.open(io.BytesIO(response.content)).convert("RGB")
    if min(source.size) < 250:
        raise RuntimeError("Image is too small")
    cover = ImageOps.fit(source, (1200, 540), method=Image.Resampling.LANCZOS)
    if credit.get("license") and credit["license"] not in ("CC0", "Public domain"):
        overlay = Image.new("RGBA", cover.size)
        ImageDraw.Draw(overlay).rectangle((0, 503, 1200, 540), fill=(0, 0, 0, 185))
        cover = Image.alpha_composite(cover.convert("RGBA"), overlay).convert("RGB")
        draw = ImageDraw.Draw(cover)
        label = f"Wikimedia Commons · {credit['artist'][:45]} · {credit['license']}"
        draw.text((18, 511), label, font=ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf", 18), fill="white")
    output = io.BytesIO()
    cover.save(output, "JPEG", quality=88, optimize=True)
    return output.getvalue()


def prepare():
    rows = generated_tests()
    session = requests.Session()
    session.headers["User-Agent"] = "TheIELTSSpellsCoverCurator/1.0 (educational test bank)"
    names = {article_for(title) for _, _, title, _, _ in rows}
    pages = article_images(session, names)
    credits = image_credits(session, pages)
    OUT.mkdir(parents=True, exist_ok=True)
    previous_path = OUT / "sources.json"
    previous = (json.loads(previous_path.read_text(encoding="utf-8"))
                if previous_path.exists() else [])
    for item in previous:
        if not item.get("path") or not item.get("title"):
            continue
        if item.get("article") != article_for(item["title"]):
            stale_path = Path(item["path"]).resolve()
            if stale_path.parent != OUT.resolve():
                raise RuntimeError("Unexpected photo cache path")
            stale_path.unlink(missing_ok=True)
    summary = []
    for test_id, code, title, status, old_asset in rows:
        article = article_for(title)
        page = pages.get(article)
        if not page:
            summary.append({"code": code, "error": "No article image", "article": article})
            continue
        file_name = page["pageimage"]
        credit = credits.get(("File:" + file_name).replace("_", " "), {})
        path = OUT / f"{code}.jpg"
        try:
            if not path.exists():
                path.write_bytes(photo_bytes(session, file_name, credit))
            summary.append({"id": test_id, "code": code, "title": title, "status": status,
                            "oldAsset": old_asset, "path": str(path), "article": article,
                            "file": file_name, **credit})
        except Exception as exception:
            summary.append({"code": code, "error": str(exception)[:160], "article": article})
    (OUT / "sources.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print("PREPARED", sum("path" in item for item in summary), "FAILED", sum("error" in item for item in summary))
    for item in summary:
        if "error" in item:
            print("FAILED", item["code"], item["article"], item["error"])


def apply(limit):
    rows = json.loads((OUT / "sources.json").read_text(encoding="utf-8"))
    available = [item for item in rows if item.get("path")]
    if limit:
        available = available[:limit]
    session = authorized_session("phong20040610a4@gmail.com")
    success = 0
    for item in available:
        endpoint = f"{API}/admin/test-bank/{item['id']}"
        detail_response = session.get(endpoint, timeout=30)
        detail_response.raise_for_status()
        detail = detail_response.json()
        current = (detail.get("builderContent") or {}).get("coverImage") or {}
        if current.get("assetId") != item["oldAsset"] or detail["status"] != "DRAFT":
            print("SKIPPED_CHANGED", item["code"], flush=True)
            continue
        path = Path(item["path"])
        with path.open("rb") as file:
            upload = session.post(f"{API}/admin/library/media",
                                  files={"file": (path.name, file, "image/jpeg")}, timeout=90)
        upload.raise_for_status()
        asset = upload.json()
        detail["builderContent"]["coverImage"] = {
            "assetId": asset["id"], "fileUrl": asset["fileUrl"],
            "filename": asset["filename"],
            "altText": f"Ảnh thật minh họa {subject(item['title'])}. {item.get('source') or 'Wikimedia Commons'} · {item.get('license') or 'free license'}",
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
            raise RuntimeError("Photo cover did not persist")
        success += 1
        print("REPLACED", item["code"], flush=True)
    print("RESULT", success, "replaced", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--limit", type=int)
    args = parser.parse_args()
    apply(args.limit) if args.apply else prepare()
