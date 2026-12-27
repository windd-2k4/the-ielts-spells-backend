"""Import transcript and explanations inspected through REAL IELTS result pages.

The files in data/source-listening-details are saved from the visible "Xem chi tiết"
pages after submitting the corresponding tests. This script only updates drafts
whose source question structure matches the current builder document.
"""
import copy
import html
import json
import re
from datetime import datetime
from pathlib import Path

from psycopg2.extras import Json

from repair_five_listening_drafts import connection


ROOT = Path(__file__).resolve().parents[1]
SOURCES = {
    # title: (file, first source explanation block for the selected document segment)
    "Bankside Cultural Complex": ("bankside.json", 2),
    "Bibliostack": ("bibliostack.json", 0),
    "Forest Lake Campsite": ("forest.json", 0),
    "Information Day: Training courses for workers in the hospitality industry": ("information_day.json", 0),
    "Information for Volunteers at Clifton Bird Park": ("clifton.json", 5),
    "Linwood Apartment Complex": ("linwood.json", 4),
    "Plan of Community Centre": ("plan.json", 0),
    "Queensland Festival": ("queensland.json", 0),
    "Sports Information for Parents": ("sports.json", 4),
    "Starting work at Hollies supermarket": ("hollies.json", 4),
    "Summer Sports Camp: talk to job applicants": ("summer.json", 0),
    "The scholarships offered by the hospitality industry in Scotland": ("scotland.json", 0),
    "A tour guide from Travel-lite Travel Agency": ("travel.json", 0),
}


def clean_text(value):
    value = re.sub(r"<br\s*/?>", "\n", value, flags=re.I)
    value = re.sub(r"</(?:p|li|div)>", "\n", value, flags=re.I)
    value = re.sub(r"<[^>]+>", "", value)
    value = html.unescape(value).replace("\xa0", " ")
    return "\n".join(re.sub(r"[ \t]+", " ", line).strip()
                     for line in value.splitlines() if line.strip())


def transcript_html(raw):
    blocks = re.findall(r"<(?:p|h[1-6])\b[^>]*>.*?</(?:p|h[1-6])>", raw, flags=re.I | re.S)
    lines = [clean_text(block) for block in blocks]
    return "".join(f"<p>{html.escape(line)}</p>" for line in lines if line)


def assign_explanations(builder, source, first_block):
    groups = [group for part in builder.get("parts", []) for group in part.get("questionGroups", [])]
    source_items = source["explanations"]
    cursor = first_block
    for group in groups:
        questions = group.get("questions", [])
        if group.get("typeFormat") == "MULTIPLE_ANSWERS" and len(questions) == 2:
            assert cursor < len(source_items)
            explanation = clean_text(source_items[cursor]["html"])
            for question in questions:
                question["explanation"] = explanation
            cursor += 1
        else:
            for question in questions:
                assert cursor < len(source_items)
                explanation = clean_text(source_items[cursor]["html"])
                question["explanation"] = explanation
                cursor += 1
    assert cursor <= len(source_items), (cursor, len(source_items))


def main():
    with connection() as db:
        with db.cursor() as cur:
            cur.execute("select id,title,builder_content from public.tests where title=any(%s) and status='DRAFT' for update", (list(SOURCES),))
            rows = {title: (test_id, builder) for test_id, title, builder in cur.fetchall()}
            assert set(rows) == set(SOURCES), set(SOURCES) - set(rows)
            backup = ROOT / "data" / f"source-listening-import-backup-{datetime.now():%Y%m%d-%H%M%S}.json"
            backup.write_text(json.dumps({title: builder for title, (_, builder) in rows.items()}, ensure_ascii=False, indent=2), encoding="utf-8")
            for title, (filename, first_block) in SOURCES.items():
                source = json.loads((ROOT / "data" / "source-listening-details" / filename).read_text(encoding="utf-8"))
                assert title.lower() in source["title"].lower(), (title, source["title"])
                test_id, original = rows[title]
                builder = copy.deepcopy(original)
                part = builder["parts"][0]
                part["transcriptHtml"] = transcript_html(source["transcript"])
                assert len(part["transcriptHtml"]) > 1000, title
                assign_explanations(builder, source, first_block)
                cur.execute("update public.tests set builder_content=%s,updated_at=now() where id=%s", (Json(builder), test_id))
                print(f"Imported source details: {title}")
            print(f"Backup: {backup}")


if __name__ == "__main__":
    main()
