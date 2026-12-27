"""Import the remaining Listening transcript and explanations from inspected sources."""
import argparse
import copy
import json
from datetime import datetime
from pathlib import Path

from psycopg2.extras import Json

from import_source_listening_details import ROOT, clean_text, transcript_html
from repair_five_listening_drafts import connection


SOURCES = {
    "Rivermead School: facilities open to the public": ("river.json", None),
    "Presentation on Foot Injuries among Sports Players": ("foot_answers.json", "foot.json"),
    "Vacuum cleaner": ("vacuum_answers.json", "vacuum.json"),
}


def items(builder):
    return [q for part in builder["parts"] for group in part["questionGroups"] for q in group["questions"]]


def apply(title, builder, answers, transcript):
    content = copy.deepcopy(builder)
    if transcript:
        raw = json.loads((ROOT / "data" / "source-listening-details" / transcript).read_text(encoding="utf-8"))
        content["parts"][0]["transcriptHtml"] = transcript_html(raw["transcript"])
        assert len(content["parts"][0]["transcriptHtml"]) > 1000
    rows = json.loads((ROOT / "data" / "source-listening-details" / answers).read_text(encoding="utf-8"))["rows"]
    by_number = {int(row[0][1:]): row for row in rows if row[0].startswith("Q") and row[0][1:].isdigit()}
    for q in items(content):
        if title.startswith("Rivermead"):
            row = by_number[q["number"] + 10]
        elif title == "Vacuum cleaner":
            row = by_number[q["number"] + 10]
        else:
            row = by_number[28 if q["number"] <= 2 else 30]
        assert row[2] and row[3], (title, q["number"])
        q["explanation"] = "Evidence: " + clean_text(row[2]) + "\n" + clean_text(row[3])
    return content


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--vacuum", action="store_true", help="Update the Vacuum cleaner revision after it becomes a draft")
    args = parser.parse_args()
    titles = ["Vacuum cleaner"] if args.vacuum else [x for x in SOURCES if x != "Vacuum cleaner"]
    with connection() as db:
        with db.cursor() as cur:
            cur.execute("select id,title,builder_content from public.tests where title=any(%s) and status='DRAFT' for update", (titles,))
            found = {title: (test_id, builder) for test_id, title, builder in cur.fetchall()}
            assert set(found) == set(titles), set(titles) - set(found)
            backup = ROOT / "data" / f"remaining-listening-details-backup-{datetime.now():%Y%m%d-%H%M%S}.json"
            backup.write_text(json.dumps({title: b for title, (_, b) in found.items()}, ensure_ascii=False, indent=2), encoding="utf-8")
            for title in titles:
                test_id, original = found[title]
                answers, transcript = SOURCES[title]
                updated = apply(title, original, answers, transcript)
                cur.execute("update public.tests set builder_content=%s,updated_at=now() where id=%s", (Json(updated), test_id))
                print("Imported: " + title)
            print("Backup: " + str(backup))


if __name__ == "__main__":
    main()
