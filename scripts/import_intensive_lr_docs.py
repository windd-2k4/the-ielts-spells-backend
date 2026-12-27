"""Import supplied Google Doc tabs as separate Intensive Listening/Reading drafts.

The source JSON files in D:/KLTN are snapshots of the two user supplied Docs.
Drafts retain screenshots and answer/explanation/evidence text as source material.
They do not become runnable or published tests until authored and reviewed.
"""
import argparse
import concurrent.futures
import difflib
import glob
import hashlib
import json
import mimetypes
import re
import unicodedata
import uuid
from pathlib import Path

import requests
from psycopg2.extras import Json
from psycopg2.extras import register_uuid
from PIL import Image

from repair_five_listening_drafts import connection


SOURCE = Path(r"D:\KLTN")
ASSETS = SOURCE / "test_bank_import_assets"
AUDIO = Path(r"C:\Users\msi gaming\Downloads\AudioLR")
DIAGRAMS = Path(r"C:\Users\msi gaming\Downloads\Sơ đồ")
DOCS = ["136rhr25GIbfmgGH1OlxXUT4EUUgmCl4r1PB1_xc5kz0",
        "1ID5Ij9akp7MUZD-hyJdSdRuEFzN_qRK-B8vTkkjCrFI"]
NAMESPACE = uuid.UUID("a896603e-3f51-41e6-a624-8e67cdca6b32")
register_uuid()
SKIP_SIZES = {(512, 512), (336, 336), (40, 40)}


def env_values():
    result = {}
    root = Path(__file__).resolve().parents[1]
    for name in (".env", ".env.local"):
        path = root / name
        if path.exists():
            for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
                if "=" in line and not line.lstrip().startswith("#"):
                    key, value = line.split("=", 1)
                    result[key.strip()] = value.strip().strip('"')
    return result


def normalized(value):
    value = unicodedata.normalize("NFKD", value).encode("ascii", "ignore").decode().lower()
    value = re.sub(r"\.(mp3|m4a|png|jpe?g)$", "", value)
    value = re.sub(r"^l\d+(?:[_ -]t\d+)?[_ -]*", "", value)
    return re.sub(r"[^a-z0-9]+", "", value)


def source_tabs():
    tabs = {}
    image_orders = {doc: json.loads((SOURCE / f"import_order{doc}.json").read_text(encoding="utf-8")) for doc in (0, 1)}
    for path in SOURCE.glob("import_doc*_*.json"):
        match = re.fullmatch(r"import_doc(\d+)_(\d+)\.json", path.name)
        if not match:
            continue
        doc, start = map(int, match.groups())
        for offset, value in enumerate(json.loads(path.read_text(encoding="utf-8"))):
            index = start + offset
            if index:
                tabs[(doc, index)] = {**value, "doc": doc, "index": index,
                                      "image_order": image_orders[doc].get(str(index), [])}
    for path in SOURCE.glob("import_texts*_*.json"):
        for value in json.loads(path.read_text(encoding="utf-8")):
            doc = int(re.search(r"import_texts(\d+)_", path.name).group(1))
            key = (doc, value["tab"])
            if key in tabs:
                tabs[key]["text"] = value["text"]
                tabs[key]["text_error"] = value["error"]
    booking = tabs[(0, 74)]
    booking["text"] = (ASSETS / "booking_workshop_source.txt").read_text(encoding="utf-8")
    booking["source_url"] = "https://engnovate.com/ielts-listening-answers/booking-a-residential-workshop/"
    return [tabs[key] for key in sorted(tabs)]


def skill_for(tab):
    return "READING" if (tab["doc"] == 0 and tab["index"] <= 31) or (tab["doc"] == 1 and tab["index"] >= 9) else "LISTENING"


def title_for(tab):
    import re
    title = {"Multi-tasking and the brain": "R3_Multi-tasking and the brain",
            "Coxhead Motorhomes": "L10_Coxhead Motorhomes",
            "Sailing Courses": "L10_Sailing Courses",
            "Booking a residential workshop": "L10_Booking a residential workshop"}.get(tab["title"], tab["title"])
    match = re.match(r"^([RL])\s*(\d+)\s*[-_]\s*(.+)$", title, flags=re.I)
    if match:
        return f"{match.group(1).upper()}{int(match.group(2))}_{match.group(3).strip()}"
    return title


def audio_for(tab, files):
    title = tab["title"]
    if title == "L10 - Campsites":
        return ASSETS / "L10_Campsites_compressed.mp3"
    special = {"Coxhead Motorhomes": "L10_[Coxhead Motorhomes].mp3",
               "Sailing Courses": "L10_[Sailing Courses].mp3",
               "Booking a residential workshop": "L10_[Booking a residential workshop].mp3"}
    if title in special:
        return AUDIO / special[title]
    scored = sorted(((difflib.SequenceMatcher(None, normalized(title), normalized(p.name)).ratio(), p) for p in files), reverse=True)
    if not scored or scored[0][0] < 0.72:
        raise ValueError(f"No confident audio match: {title}: {scored[:2]}")
    return scored[0][1]


def diagram_for(tab, files):
    title = normalized(tab["title"])
    if title == normalized("L4 - Re-creating life in an Iron Age village"):
        return [p for p in files if p.name == "L4 Iron Age village.png"]
    if tab["title"].startswith("R11_Roller coaster"):
        return [p for p in files if p.name.startswith("R11_Roller coaster_")]
    if tab["title"].startswith("L16_T1_Scientific techniques"):
        return [p for p in files if p.name.startswith("L16_T1_Using Scientific Techniques_")]
    title_session = re.search(r"[LR](\d+)", tab["title"], re.I)
    session = title_session.group(1) if title_session else "10" if tab["title"] in {"Coxhead Motorhomes", "Sailing Courses", "Booking a residential workshop"} else ""
    matches = []
    for p in files:
        file_session = re.search(r"[LR](\d+)", p.name, re.I)
        if file_session and session != file_session.group(1):
            continue
        score = difflib.SequenceMatcher(None, title, normalized(p.name)).ratio()
        if score >= 0.72:
            matches.append((score, p))
    return [p for _, p in sorted(matches, key=lambda item: item[1].name)]


def image_paths(tab):
    paths = []
    for n in tab["image_order"]:
        path = ASSETS / f"doc{tab['doc']}_tab{tab['index']:03d}_{n:02d}.png"
        if path.is_file() and Image.open(path).size not in SKIP_SIZES:
            paths.append(path)
    if tab["doc"] == 0 and tab["index"] == 74:
        paths.append(ASSETS / "doc0_tab074_04.png")
    return paths


def stable_id(*parts):
    return uuid.uuid5(NAMESPACE, "/".join(str(p) for p in parts))


def asset_for(tab, kind, path):
    test_id = stable_id("test", DOCS[tab["doc"]], tab["id"])
    resource_id = stable_id("resource", test_id)
    file_id = stable_id("file", test_id, kind, path.name)
    clean_name = re.sub(r"[^A-Za-z0-9._-]", "_", path.name)
    object_path = f"resources/{resource_id}/{file_id}-{clean_name}"
    mime = mimetypes.guess_type(path.name)[0] or "application/octet-stream"
    return {"test_id": test_id, "resource_id": resource_id, "file_id": file_id,
            "path": path, "object_path": object_path, "mime": mime, "kind": kind,
            "url": f"/admin/library/files/{file_id}/content"}


def upload_one(asset, settings):
    key = settings["SUPABASE_SERVICE_ROLE_KEY"]
    url = settings["SUPABASE_URL"].rstrip("/") + "/storage/v1/object/learning-library/" + asset["object_path"]
    try:
        headers = {"apikey": key, "Authorization": f"Bearer {key}"}
        check = requests.head(url, headers=headers, timeout=30)
        if check.status_code == 200:
            return None
        with asset["path"].open("rb") as stream:
            response = requests.post(url, data=stream, timeout=240,
                                     headers={**headers,
                                              "Content-Type": asset["mime"], "x-upsert": "false"})
        if response.status_code not in (200, 201, 409):
            return f"{response.status_code} {response.text[:120]}"
        return None
    except Exception as exc:
        return str(exc)[:180]


def builder_for(tab, screenshots, diagrams, audio):
    skill = skill_for(tab)
    text = tab["text"]
    n = 1
    match = re.search(r"\b(PASSAGE|SECTION)\s*([1-4])\b", text[:300], re.I)
    if match:
        n = int(match.group(2))
    source = {"documentUrl": tab.get("source_url", f"https://docs.google.com/document/d/{DOCS[tab['doc']]}/edit?tab={tab['id']}"),
              "tabTitle": tab["title"], "screenshots": [
                  {"assetId": str(a["file_id"]), "fileUrl": a["url"],
                   "filename": a["path"].name, "altText": f"Ảnh đề {i + 1} - {tab['title']}"}
                  for i, a in enumerate(screenshots)],
              "diagrams": [{"assetId": str(a["file_id"]), "fileUrl": a["url"],
                            "filename": a["path"].name, "altText": f"Sơ đồ - {tab['title']}"}
                           for a in diagrams],
              "answerExplanationEvidenceText": text}
    if skill == "READING":
        return {"format": f"PASSAGE_{min(n,3)}", "passages": [
            {"id": f"passage-{stable_id('passage', tab['id'])}", "passageNo": min(n,3),
             "title": tab["title"], "content": "", "questionGroups": []}], "sourceMaterial": source}
    return {"format": f"SECTION_{n}", "sectionsPreset": f"SECTION_{n}", "audioMode": "PER_PART",
            "parts": [{"id": f"part-{stable_id('part', tab['id'])}", "partNo": n,
                       "title": tab["title"], "audioUrl": audio["url"],
                       "audioFilename": audio["path"].name, "transcriptHtml": "", "questionGroups": []}],
            "sourceMaterial": source}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    tabs = source_tabs()
    audio_files = [p for p in AUDIO.iterdir() if p.is_file()]
    diagram_files = [p for p in DIAGRAMS.iterdir() if p.is_file()]
    assert len(tabs) == 138, len(tabs)
    assert all(tab.get("text") and not tab.get("text_error") for tab in tabs)
    prepared = []
    for tab in tabs:
        screenshots = [asset_for(tab, "screenshot", p) for p in image_paths(tab)]
        diagrams = [asset_for(tab, "diagram", p) for p in diagram_for(tab, diagram_files)]
        audio = asset_for(tab, "audio", audio_for(tab, audio_files)) if skill_for(tab) == "LISTENING" else None
        prepared.append((tab, screenshots, diagrams, audio))
    print(json.dumps({"tests": len(prepared), "reading": sum(skill_for(t) == 'READING' for t, *_ in prepared),
                      "listening": sum(skill_for(t) == 'LISTENING' for t, *_ in prepared),
                      "screenshots": sum(len(s) for _, s, _, _ in prepared),
                      "diagrams": sum(len(d) for _, _, d, _ in prepared),
                      "missingScreenshots": [t['title'] for t, s, _, _ in prepared if not s]}, ensure_ascii=False))
    if not args.apply:
        return
    settings = env_values()
    with connection() as conn:
        with conn.cursor() as cur:
            cur.execute("select created_by from public.tests where catalog_collection='INTENSIVE' order by created_at desc limit 1")
            actor = cur.fetchone()[0]
            cur.execute("select id, checksum_sha256 from public.learning_resource_files where checksum_sha256 is not null")
            existing_hashes = {h: i for i, h in cur.fetchall()}
            cur.execute("select id from public.tests where id::text=any(%s)", ([str(stable_id('test', DOCS[t['doc']], t['id'])) for t in tabs],))
            existing_tests = {row[0] for row in cur.fetchall()}
    pending = [(t, s, d, a) for t, s, d, a in prepared if stable_id('test', DOCS[t['doc']], t['id']) not in existing_tests]
    assets = [asset for _, s, d, a in pending for asset in (s + d + ([a] if a else []))]
    # Reuse identical files already in the library, especially the user's audio.
    to_upload = []
    for asset in assets:
        checksum = hashlib.sha256(asset['path'].read_bytes()).hexdigest()
        asset['checksum'] = checksum
        if checksum in existing_hashes:
            asset['file_id'] = existing_hashes[checksum]
            asset['url'] = f"/admin/library/files/{asset['file_id']}/content"
            asset['reused'] = True
        else:
            to_upload.append(asset)
    print(f"Pending drafts {len(pending)}, new uploads {len(to_upload)}, reused assets {len(assets)-len(to_upload)}", flush=True)
    failures = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
        futures = {pool.submit(upload_one, asset, settings): asset for asset in to_upload}
        for i, future in enumerate(concurrent.futures.as_completed(futures), 1):
            asset = futures[future]
            error = future.result()
            if error:
                failures[str(asset['file_id'])] = error
            if i % 50 == 0 or i == len(to_upload):
                print(f"Uploaded {i}/{len(to_upload)}, failures {len(failures)}", flush=True)
    if failures:
        fail_path = SOURCE / 'import_upload_failures.json'
        fail_path.write_text(json.dumps(failures, indent=2), encoding='utf-8')
        print(f"Upload failures written to {fail_path}", flush=True)
    created = []
    skipped = []
    for tab, screenshots, diagrams, audio in pending:
        material = screenshots + diagrams + ([audio] if audio else [])
        if any(str(a['file_id']) in failures for a in material):
            skipped.append(tab['title'])
            continue
        test_id = stable_id('test', DOCS[tab['doc']], tab['id'])
        resource_id = stable_id('resource', test_id)
        builder = builder_for(tab, screenshots, diagrams, audio)
        skill = skill_for(tab)
        with connection() as conn:
            with conn.cursor() as cur:
                new_assets = [a for a in material if not a.get('reused')]
                if new_assets:
                    cur.execute("""insert into public.learning_resources
                        (id,code,title,description,skill,category,resource_type,scope,teacher_only,status,created_by,created_at,updated_at)
                        values (%s,%s,%s,%s,%s,'MEDIA','DOCUMENT','GLOBAL',false,'PUBLISHED',%s,now(),now())
                        on conflict (id) do nothing""",
                        (resource_id, 'RES-ILR-' + test_id.hex[:20].upper(), tab['title'] + ' source media',
                         'Ảnh đề và audio từ tài liệu người dùng cung cấp.', skill, actor))
                    for asset in new_assets:
                        path = asset['path']
                        cur.execute("""insert into public.learning_resource_files
                            (id,resource_id,file_role,storage_provider,bucket_name,object_path,original_filename,mime_type,size_bytes,checksum_sha256,uploaded_by,created_at)
                            values (%s,%s,'SUPPORTING','SUPABASE','learning-library',%s,%s,%s,%s,%s,%s,now())
                            on conflict (id) do nothing""",
                            (asset['file_id'], resource_id, asset['object_path'], path.name, asset['mime'],
                             path.stat().st_size, asset['checksum'], actor))
                cur.execute("""insert into public.tests
                    (id,title,description,duration_minutes,status,created_by,primary_skill,test_type,version,tags,builder_content,catalog_collection)
                    values (%s,%s,%s,%s,'DRAFT',%s,%s,'SINGLE_SKILL','v1.0',%s,%s,'INTENSIVE')
                    on conflict (id) do nothing""",
                    (test_id, title_for(tab), 'Tư liệu nguồn từ Google Docs; xem ảnh đề và lời giải trong Test Builder.',
                     20 if skill == 'READING' else 10, actor, skill,
                     Json(['INTENSIVE', f"SOURCE_DOC_{tab['doc']}" , builder['format']]), Json(builder)))
        created.append(tab['title'])
    print(json.dumps({'created': len(created), 'skipped': skipped}, ensure_ascii=False), flush=True)


if __name__ == '__main__':
    main()
