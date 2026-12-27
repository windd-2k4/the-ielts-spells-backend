"""Add visible Wikimedia attribution to the photo covers already selected."""

import argparse
import io
import json
from pathlib import Path
from urllib.parse import quote

from PIL import Image, ImageDraw, ImageFont

from add_intensive_cover_illustrations import API, subject
from publish_session_1_2_tests import authorized_session


BASE = Path("data/intensive-cover-photos")
CREDITED = BASE / "credited"


def credited_image(item):
    path = CREDITED / f"{item['code']}.jpg"
    if path.exists():
        return path
    image = Image.open(item["path"]).convert("RGBA")
    layer = Image.new("RGBA", image.size)
    draw = ImageDraw.Draw(layer)
    draw.rectangle((0, 490, image.width, image.height), fill=(0, 0, 0, 205))
    image = Image.alpha_composite(image, layer).convert("RGB")
    draw = ImageDraw.Draw(image)
    artist = (item.get("artist") or "Wikimedia Commons").replace("\n", " ")
    license_name = item.get("license") or "Wikimedia Commons"
    label = f"Ảnh: {artist[:65]} · {license_name} · Wikimedia Commons"
    draw.text((18, 500), label, font=ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf", 19), fill="white")
    buffer = io.BytesIO()
    image.save(buffer, "JPEG", quality=91, optimize=True)
    path.write_bytes(buffer.getvalue())
    return path


def apply(rows, limit):
    session = authorized_session("phong20040610a4@gmail.com")
    done = 0
    for item in rows[:limit] if limit else rows:
        endpoint = f"{API}/admin/test-bank/{item['id']}"
        response = session.get(endpoint, timeout=30)
        response.raise_for_status()
        detail = response.json()
        current = detail["builderContent"].get("coverImage") or {}
        if detail["status"] != "DRAFT" or detail["code"] != item["code"]:
            raise RuntimeError(f"Test changed: {item['code']}")
        if "Nguồn ảnh:" in current.get("altText", ""):
            continue
        if not current.get("altText", "").startswith("Ảnh thật minh họa"):
            raise RuntimeError(f"Cover changed by another editor: {item['code']}")
        image_path = credited_image(item)
        with image_path.open("rb") as image_file:
            upload = session.post(f"{API}/admin/library/media",
                                  files={"file": (image_path.name, image_file, "image/jpeg")}, timeout=90)
        upload.raise_for_status()
        asset = upload.json()
        source_page = "https://commons.wikimedia.org/wiki/File:" + quote(item["file"].replace(" ", "_"))
        alt = (f"Ảnh thật minh họa {subject(item['title'])}. "
               f"Nguồn ảnh: {item.get('artist') or 'Wikimedia Commons'}, "
               f"{item.get('license') or 'free license'}, {source_page}")[:300]
        detail["builderContent"]["coverImage"] = {
            "assetId": asset["id"], "fileUrl": asset["fileUrl"], "filename": asset["filename"],
            "altText": alt, "width": (asset.get("dimensions") or {}).get("width"),
            "height": (asset.get("dimensions") or {}).get("height"),
        }
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes",
                    "version", "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        update = session.put(endpoint, json=payload, timeout=60)
        update.raise_for_status()
        if update.json()["builderContent"]["coverImage"]["assetId"] != asset["id"]:
            raise RuntimeError(f"Credit image not saved: {item['code']}")
        done += 1
        print("CREDITED", item["code"], flush=True)
    print("RESULT", done, "credited", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--limit", type=int)
    args = parser.parse_args()
    rows = json.loads((BASE / "sources.json").read_text(encoding="utf-8"))
    CREDITED.mkdir(exist_ok=True)
    for item in rows:
        credited_image(item)
    print("PREPARED", len(rows), flush=True)
    if args.apply:
        apply(rows, args.limit)
