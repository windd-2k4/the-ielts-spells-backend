"""Create topic-specific covers and attach them to missing Intensive drafts via admin API."""

import argparse
import hashlib
import io
import re
import time
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1"
OUT = Path("data/intensive-cover-illustrations")
PALETTES = [
    ((37, 67, 89), (35, 131, 143), (152, 230, 220)),
    ((60, 49, 92), (124, 67, 129), (235, 179, 222)),
    ((35, 74, 70), (73, 139, 102), (187, 227, 171)),
    ((82, 53, 56), (169, 91, 76), (255, 202, 150)),
    ((37, 64, 108), (77, 110, 178), (184, 209, 255)),
    ((78, 60, 42), (157, 117, 67), (247, 211, 145)),
]
ICON_RULES = [
    (r"bird|parrot|pigeon", "🐦"), (r"hurricane|climate", "🌪️"),
    (r"brain|memory|maths|ability", "🧠"), (r"plant|flower|tomato|herbal", "🌿"),
    (r"chocolate|chocozine", "🍫"), (r"antarctic|ice", "🧊"),
    (r"sleep|night shift", "🌙"), (r"smell|saffron", "🌸"),
    (r"health|dentist|allerg|sneez", "🏥"), (r"language|linguistic|mother tongue", "🗣️"),
    (r"music|song|soundscape|ocean", "🎵"), (r"manuscript|book|paper|library", "📚"),
    (r"tuatara|cane toad|gastropod|snail|slug", "🦎"),
    (r"archaeolog|iron age|neanderthal|prehistoric|historical|middens", "🏺"),
    (r"landscape|tasmanian|australia", "🏞️"),
    (r"kitchen|food|bakewell|cooking", "🍽️"),
    (r"star performer|celebrity|soccer|football|sport", "⭐"),
    (r"sight|photograph|calotype|camouflag", "📷"),
    (r"hotel|accommodation|house|rooms|home owner", "🏠"),
    (r"run|walking|trip|travel|tourism|holiday|visit", "🚶"),
    (r"strawberry|farmer|farm", "🍓"), (r"beach|sea lion|whale shark|sea urchin", "🌊"),
    (r"bicycle|motorbike|car|motorhome", "🚲"),
    (r"sailing|sea trip|underwater|ship", "⛵"),
    (r"village|campsite|camp", "⛺"),
    (r"marketing|packaging|business card|rebranding", "📦"),
    (r"building|architecture|office|design|biophilic", "🏢"),
    (r"battery|technology|autonomous|machine|mechanism", "⚙️"),
    (r"plastic|rubber|production|textile", "🏭"),
    (r"survey|research|study|project", "🔬"),
    (r"garden", "🌳"), (r"washing", "🧺"),
    (r"swim", "🏊"), (r"mosquito", "🦟"),
    (r"art|doll|portfolio|deception", "🎨"),
    (r"tax|economics|coin|money|price", "🪙"),
    (r"tunnel|thames|roller coaster", "🚇"),
]


def missing_drafts():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select id::text, code, title from public.tests
                    where status = 'DRAFT' and catalog_collection = 'INTENSIVE'
                      and (builder_content -> 'coverImage' is null
                           or builder_content -> 'coverImage' = 'null'::jsonb)
                    order by code""")
        return cursor.fetchall()


def subject(title):
    return re.sub(r"^[RL]\d+(?:_T\d+)?_", "", title).strip()


def icon_for(title):
    lowered = subject(title).lower()
    for pattern, icon in ICON_RULES:
        if re.search(pattern, lowered):
            return icon
    return "📖" if title.startswith("R") else "🎧"


def cover_bytes(title):
    name = subject(title)
    digest = hashlib.sha256(title.encode("utf-8")).digest()
    left, right, accent = PALETTES[digest[0] % len(PALETTES)]
    image = Image.new("RGB", (1200, 540))
    draw = ImageDraw.Draw(image)
    for x in range(1200):
        fraction = x / 1199
        color = tuple(round(left[i] * (1 - fraction) + right[i] * fraction) for i in range(3))
        draw.line((x, 0, x, 540), fill=color)
    draw.ellipse((735, -95, 1335, 505), outline=accent, width=5)
    draw.ellipse((830, -5, 1240, 405), outline=accent, width=2)
    draw.ellipse((690, 350, 760, 420), fill=accent)
    draw.ellipse((1100, 480, 1140, 520), fill=accent)
    draw.rounded_rectangle((58, 43, 347, 105), radius=24, fill=(255, 255, 255))
    tag_font = ImageFont.truetype("C:/Windows/Fonts/seguisb.ttf", 30)
    tag = "READING" if title.startswith("R") else "LISTENING"
    draw.text((86, 57), tag, font=tag_font, fill=left)
    icon_font = ImageFont.truetype("C:/Windows/Fonts/seguiemj.ttf", 255)
    draw.text((817, 160), icon_for(title), font=icon_font, embedded_color=True)
    words = name.replace("_", " ").split()
    lines = []
    line = ""
    title_font = ImageFont.truetype("C:/Windows/Fonts/seguisb.ttf", 68)
    for word in words:
        candidate = (line + " " + word).strip()
        if line and draw.textlength(candidate, font=title_font) > 625:
            lines.append(line)
            line = word
        else:
            line = candidate
    if line:
        lines.append(line)
    if len(lines) > 3:
        title_font = ImageFont.truetype("C:/Windows/Fonts/seguisb.ttf", 52)
        lines = []
        line = ""
        for word in words:
            candidate = (line + " " + word).strip()
            if line and draw.textlength(candidate, font=title_font) > 625:
                lines.append(line)
                line = word
            else:
                line = candidate
        if line:
            lines.append(line)
    y = 160 if len(lines) <= 2 else 135
    for line in lines[:4]:
        draw.text((62, y), line, font=title_font, fill="white", stroke_width=1,
                  stroke_fill=(255, 255, 255))
        y += title_font.size + 12
    session_match = re.match(r"[RL](\d+)(?:_T(\d+))?_", title)
    session = f"SESSION {session_match[1]}" if session_match else "IELTS PRACTICE"
    if session_match and session_match[2]:
        session += f" · TEST {session_match[2]}"
    draw.text((63, 480), session, font=ImageFont.truetype("C:/Windows/Fonts/seguisb.ttf", 31),
              fill=accent)
    output = io.BytesIO()
    image.save(output, format="JPEG", quality=89, optimize=True)
    return output.getvalue()


def request_json(response):
    response.raise_for_status()
    return response.json()


def attach(session, test_id, title, code, path):
    endpoint = f"{API}/admin/test-bank/{test_id}"
    detail = request_json(session.get(endpoint, timeout=30))
    if detail["title"] != title or detail["code"] != code or detail["status"] != "DRAFT":
        raise RuntimeError("Test changed before upload")
    builder = detail.get("builderContent") or {}
    if builder.get("coverImage"):
        return "already covered"
    with path.open("rb") as file:
        asset = request_json(session.post(f"{API}/admin/library/media",
                                          files={"file": (path.name, file, "image/jpeg")}, timeout=90))
    if asset.get("mimeType") != "IMAGE":
        raise RuntimeError("Uploaded asset is not an image")
    builder["coverImage"] = {
        "assetId": asset["id"], "fileUrl": asset["fileUrl"],
        "filename": asset["filename"], "altText": f"Ảnh minh họa {subject(title)}",
        "width": (asset.get("dimensions") or {}).get("width"),
        "height": (asset.get("dimensions") or {}).get("height"),
    }
    payload = {key: detail.get(key) for key in
               ("title", "description", "skill", "testType", "durationMinutes",
                "version", "tags", "draftRevision", "collection")}
    payload["builderContent"] = builder
    updated = request_json(session.put(endpoint, json=payload, timeout=60))
    if updated.get("builderContent", {}).get("coverImage", {}).get("assetId") != asset["id"]:
        raise RuntimeError("Cover was not persisted")
    return asset["id"]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--limit", type=int)
    args = parser.parse_args()
    rows = missing_drafts()
    if args.limit:
        rows = rows[:args.limit]
    OUT.mkdir(parents=True, exist_ok=True)
    print("MISSING_INTENSIVE_DRAFTS", len(rows), flush=True)
    session = authorized_session("phong20040610a4@gmail.com") if args.apply else None
    succeeded = 0
    failed = []
    for test_id, code, title in rows:
        path = OUT / f"{code}.jpg"
        if not path.exists():
            path.write_bytes(cover_bytes(title))
        if not args.apply:
            print("PLANNED", code, subject(title).encode("ascii", "replace").decode(), flush=True)
            continue
        try:
            result = attach(session, test_id, title, code, path)
            succeeded += 1
            print("COVERED", code, result, flush=True)
        except Exception as exception:
            failed.append((code, str(exception)))
            print("FAILED", code, str(exception)[:160], flush=True)
        time.sleep(0.1)
    if args.apply:
        print("RESULT", succeeded, "covered,", len(failed), "failed", flush=True)
        if failed:
            raise SystemExit(1)


if __name__ == "__main__":
    main()
