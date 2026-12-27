"""Inventory the images delivered by every currently published test (read only)."""

from collections import Counter
from concurrent.futures import ThreadPoolExecutor, as_completed
from io import BytesIO
import json
from pathlib import Path
import re
from threading import local

from PIL import Image

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


OUTPUT = Path("data/published-illustration-audit-20261225")
ASSETS = OUTPUT / "assets"
API = "https://api.theieltsspells.io.vn/api/v1/admin/library/files"
THREAD = local()
FILE_ID = re.compile(r"/files/([0-9a-fA-F-]{36})/")


def reference_id(reference):
    if isinstance(reference, dict):
        if reference.get("assetId"):
            return reference["assetId"]
        reference = reference.get("fileUrl") or ""
    match = FILE_ID.search(reference) if isinstance(reference, str) else None
    return match.group(1) if match else None


def inventory():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select t.code,t.title,v.primary_skill::text,g.type_format,g.title,
                          g.answer_config,count(q.id),min(q.question_no),max(q.question_no)
              from tests t join test_versions v on v.id=t.current_published_version_id
              join test_version_question_groups g on g.test_version_id=v.id
              left join test_version_questions q on q.group_id=g.id
              where t.status='PUBLISHED'
              group by t.code,t.title,v.primary_skill,g.id
              order by t.code,g.display_order""")
        rows = cursor.fetchall()
        cursor.execute("""select count(*) from tests
              where status='PUBLISHED' and current_published_version_id is not null""")
        published_count = cursor.fetchone()[0]
    groups = []
    for code, title, skill, kind, group_title, config, count, first, last in rows:
        config = config if isinstance(config, dict) else {}
        illustration = config.get("illustration")
        reference = illustration or config.get("imageUrl") or config.get("diagramUrl")
        if not reference and kind != "DIAGRAM_LABELING":
            continue
        groups.append({"code": code, "title": title, "skill": skill,
                       "format": kind, "groupTitle": group_title,
                       "questionRange": [first, last], "questionCount": count,
                       "reference": reference})
    return published_count, len(rows), groups


def inspect_asset(asset_id):
    if not hasattr(THREAD, "session"):
        THREAD.session = authorized_session("phong20040610a4@gmail.com")
    session = THREAD.session
    response = session.get(f"{API}/{asset_id}/content", timeout=90)
    if not response.ok:
        return {"id": asset_id, "httpStatus": response.status_code,
                "error": "image download failed"}
    data = response.content
    try:
        with Image.open(BytesIO(data)) as image:
            width, height = image.size
            image_format = image.format or "UNKNOWN"
    except Exception:
        return {"id": asset_id, "httpStatus": response.status_code,
                "error": "invalid image"}
    extension = ".jpg" if image_format == "JPEG" else ".png"
    path = ASSETS / f"{asset_id}{extension}"
    path.write_bytes(data)
    return {"id": asset_id, "httpStatus": response.status_code,
            "width": width, "height": height, "format": image_format,
            "bytes": len(data), "localPath": str(path)}


def main():
    published_count, group_count, groups = inventory()
    ASSETS.mkdir(parents=True, exist_ok=True)
    ids = sorted({asset_id for group in groups
                  if (asset_id := reference_id(group["reference"]))})
    assets = {}
    with ThreadPoolExecutor(max_workers=4) as executor:
        futures = {executor.submit(inspect_asset, asset_id): asset_id for asset_id in ids}
        for future in as_completed(futures):
            asset_id = futures[future]
            try:
                assets[asset_id] = future.result()
            except Exception as error:
                assets[asset_id] = {"id": asset_id, "error": type(error).__name__}
    for asset_id in ids:
        if assets[asset_id].get("error"):
            try:
                assets[asset_id] = inspect_asset(asset_id)
            except Exception as error:
                assets[asset_id] = {"id": asset_id, "error": type(error).__name__}
    for group in groups:
        reference = group["reference"]
        group["asset"] = assets.get(reference_id(reference))
    report = {"publishedTests": published_count, "publishedGroups": group_count,
              "imageGroups": len(groups), "uniqueAssets": len(ids), "groups": groups}
    report_path = OUTPUT / "report.json"
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print("PUBLISHED_TESTS", published_count, "GROUPS", group_count,
          "IMAGE_GROUPS", len(groups), "UNIQUE_ASSETS", len(ids))
    print("FORMATS", dict(Counter(group["format"] for group in groups)))
    print("DOWNLOAD_ERRORS", sum(bool(item.get("error")) for item in assets.values()))
    for group in groups:
        asset = group["asset"] or {}
        width, height = asset.get("width"), asset.get("height")
        crop = isinstance(group["reference"], dict) and bool(group["reference"].get("crop"))
        print(group["code"], group["format"],
              f"Q{group['questionRange'][0]}-{group['questionRange'][1]}",
              f"{width}x{height}" if width else asset.get("error", "NO_ASSET"),
              "crop" if crop else "full", group["title"][:58])
    print("REPORT", report_path)


if __name__ == "__main__":
    main()
