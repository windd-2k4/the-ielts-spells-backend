"""Complete Session 1/2 Listening drafts from the supplied Google Doc.

Run from the backend directory after saving the six source diagrams in
data/source-session-maps. Only the named draft rows are changed.
"""
import copy
import hashlib
import json
import re
import uuid
from datetime import datetime, timezone
from pathlib import Path

import requests
from psycopg2.extras import Json

from repair_five_listening_drafts import connection


ROOT = Path(__file__).resolve().parents[1]
MAPS = {
    "Bankside Cultural Complex": ("bankside", "ABCDEFGHI", "Bankside Cultural Complex"),
    "Forest Lake Campsite": ("forest", "ABCDEFGH", "Forest Lake Campsite"),
    "Information for Volunteers at Clifton Bird Park": ("clifton", "ABCDEFGH", "Clifton Bird Park"),
    "Linwood Apartment Complex": ("linwood", "ABCDEFGHIJK", "Linwood Apartment Complex"),
    "Sports Information for Parents": ("sports", "ABCDEFGHI", "Cross country running event"),
    "Starting work at Hollies supermarket": ("hollies", "ABCDEFGHIJ", "Hollies supermarket"),
}
QUEENSLAND = {
    1: ["There will be free entry.", "There will be fewer people.", "There will be special classes."],
    2: ["weekends only", "every evening", "every afternoon"],
    3: ["The tickets will be cheaper there", "You can get tickets in advance there", "It's easier to get tickets there than in the city"],
    4: ["its gardens", "its architecture", "its location"],
    5: ["it will be much larger than before.", "there will be free entertainment.", "the food will be cooked by international chefs."],
    7: ["an educational talk", "a children's book", "a short film", "a flag", "a tour of the Ipswich Museum"],
    8: ["an educational talk", "a children's book", "a short film", "a flag", "a tour of the Ipswich Museum"],
    9: ["People of any age may vote.", "You may send in your vote by email.", "Only local residents may vote.", "You may vote several times.", "Voting ends at midnight on Saturday."],
    10: ["People of any age may vote.", "You may send in your vote by email.", "Only local residents may vote.", "You may vote several times.", "Voting ends at midnight on Saturday."],
}
SCOTLAND = {
    1: ["people working as temporary staff", "people with management experience", "people straight from college", "people with at least three years’ experience", "people with or without qualifications"],
    2: ["people working as temporary staff", "people with management experience", "people straight from college", "people with at least three years’ experience", "people with or without qualifications"],
    5: ["It was the only job available.", "She needed a job with flexible working hours.", "She wanted a job working with people."],
    8: ["takes part in annual customer service training sessions.", "is responsible for providing an efficient service.", "is expected to interact with visitors."],
    9: ["Most people would be interested in visiting it.", "People knew a surprising amount about it.", "People only wanted to see a limited number of places."],
    10: ["getting better feedback from customers", "providing more information for customers", "making contact with more customers"],
}


def env_values():
    result = {}
    for name in (".env", ".env.local"):
        path = ROOT / name
        if path.exists():
            for line in path.read_text(encoding="utf-8").splitlines():
                if "=" in line and not line.lstrip().startswith("#"):
                    key, value = line.split("=", 1)
                    result[key.strip()] = value.strip().strip('"')
    return result


def upload_map(path, file_id, resource_id, settings):
    object_path = f"resources/{resource_id}/{file_id}-{path.name}"
    url = settings["SUPABASE_URL"].rstrip("/") + "/storage/v1/object/learning-library/" + object_path
    key = settings["SUPABASE_SERVICE_ROLE_KEY"]
    response = requests.post(url, data=path.read_bytes(), timeout=60,
                             headers={"apikey": key, "Authorization": f"Bearer {key}",
                                      "Content-Type": "image/png", "x-upsert": "false"})
    response.raise_for_status()
    return object_path


def questions(builder):
    return [q for p in builder.get("parts", []) for g in p.get("questionGroups", []) for q in g.get("questions", [])]


def set_texts(builder, replacements):
    for q in questions(builder):
        texts = replacements.get(q["number"])
        if texts:
            assert len(q["options"]) == len(texts), (q["number"], texts)
            for option, text in zip(q["options"], texts):
                option["text"] = text


def main():
    settings = env_values()
    titles = tuple(MAPS) + ("Queensland Festival", "The scholarships offered by the hospitality industry in Scotland")
    with connection() as db:
        with db.cursor() as cur:
            cur.execute("select id,title,builder_content from public.tests where title=any(%s) and status='DRAFT' for update", (list(titles),))
            rows = {title: (test_id, builder) for test_id, title, builder in cur.fetchall()}
            assert set(rows) == set(titles), set(titles) - set(rows)
            backup = ROOT / "data" / f"session-listening-doc-backup-{datetime.now():%Y%m%d-%H%M%S}.json"
            backup.write_text(json.dumps({title: row[1] for title, row in rows.items()}, ensure_ascii=False, indent=2), encoding="utf-8")
            cur.execute("select created_by from public.learning_resources where id='30000000-0000-0000-0000-000000000001'")
            owner = cur.fetchone()[0]
            for title, (basename, labels, alt) in MAPS.items():
                path = ROOT / "data" / "source-session-maps" / (basename + ".png")
                assert path.is_file() and path.stat().st_size > 1000, path
                test_id, builder = rows[title]
                builder = copy.deepcopy(builder)
                resource_id, file_id = str(uuid.uuid4()), str(uuid.uuid4())
                object_path = upload_map(path, file_id, resource_id, settings)
                cur.execute("""insert into public.learning_resources
                    (id,code,title,description,skill,category,resource_type,scope,teacher_only,status,created_by,created_at,updated_at)
                    values (%s,%s,%s,%s,'LISTENING','MEDIA','DOCUMENT','GLOBAL',false,'PUBLISHED',%s,now(),now())""",
                    (resource_id, "RES-S2-MAP-" + basename.upper(), title + " map", "Map illustration from the supplied Session 2 Listening document.", owner))
                cur.execute("""insert into public.learning_resource_files
                    (id,resource_id,file_role,storage_provider,bucket_name,object_path,original_filename,mime_type,size_bytes,checksum_sha256,uploaded_by,created_at)
                    values (%s,%s,'SUPPORTING','SUPABASE','learning-library',%s,%s,'image/png',%s,%s,%s,now())""",
                    (file_id, resource_id, object_path, path.name, path.stat().st_size,
                     hashlib.sha256(path.read_bytes()).hexdigest(), owner))
                group = builder["parts"][0]["questionGroups"][0]
                group["illustration"] = {"assetId": file_id, "altText": alt,
                                         "filename": path.name,
                                         "fileUrl": f"/admin/library/files/{file_id}/content"}
                group["instructions"] = f"Label the map below. Choose the correct letter, A–{labels[-1]}, for each question."
                group["wordLimitRule"] = None
                for q in group["questions"]:
                    old = {o["label"]: o for o in q["options"]}
                    q["options"] = [old.get(label, {"id": f"option-{uuid.uuid4()}", "label": label, "text": label})
                                    for label in labels]
                    for option in q["options"]:
                        option["text"] = option["label"]
                    q["correctAnswers"] = [next(o["id"] for o in q["options"] if o["label"] == answer)
                                           if answer in labels else answer for answer in q["correctAnswers"]]
                    assert all(answer in {o["id"] for o in q["options"]} for answer in q["correctAnswers"]), title
                cur.execute("update public.tests set builder_content=%s, updated_at=now() where id=%s", (Json(builder), test_id))
                print(f"Attached map and corrected A–{labels[-1]} choices: {title}")
            for title, replacements in (("Queensland Festival", QUEENSLAND),
                                        ("The scholarships offered by the hospitality industry in Scotland", SCOTLAND)):
                test_id, builder = rows[title]
                builder = copy.deepcopy(builder)
                set_texts(builder, replacements)
                cur.execute("update public.tests set builder_content=%s, updated_at=now() where id=%s", (Json(builder), test_id))
                print(f"Corrected {len(replacements)} question option sets: {title}")
            print(f"Backup: {backup}")


if __name__ == "__main__":
    main()
