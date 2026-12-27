"""Correct stale Listening draft instructions after source comparison."""
import copy
import json
from datetime import datetime
from pathlib import Path

from psycopg2.extras import Json

from repair_five_listening_drafts import connection


def main():
    changed = []
    with connection() as db:
        with db.cursor() as cur:
            cur.execute("""select id,title,builder_content from public.tests
                where primary_skill='LISTENING' and status='DRAFT'
                and created_at::date='2026-12-18' and tags @> '["AI_IMPORTED"]'::jsonb
                for update""")
            rows = cur.fetchall()
            backup = Path("data") / f"session-listening-instructions-backup-{datetime.now():%Y%m%d-%H%M%S}.json"
            backup.write_text(json.dumps({title: builder for _, title, builder in rows}, ensure_ascii=False, indent=2), encoding="utf-8")
            for test_id, title, original in rows:
                builder = copy.deepcopy(original)
                for part in builder.get("parts", []):
                    for group in part.get("questionGroups", []):
                        qs = group.get("questions", [])
                        if not qs:
                            continue
                        start, end = qs[0]["number"], qs[-1]["number"]
                        group["title"] = f"Questions {start}–{end}"
                        kind = group.get("typeFormat")
                        options = qs[0].get("options", [])
                        if kind == "DIAGRAM_LABELING" and options:
                            last = options[-1]["label"]
                            group["instructions"] = f"Label the map below. Choose the correct letter, A–{last}, for each question."
                            group["wordLimitRule"] = None
                        elif kind == "MULTIPLE_CHOICE" and len(options) == 3:
                            group["instructions"] = "Choose the correct answer, A, B or C."
                            group["wordLimitRule"] = None
                        elif kind == "MULTIPLE_ANSWERS":
                            group["instructions"] = "Choose TWO correct answers."
                            group["wordLimitRule"] = None
                if builder != original:
                    cur.execute("update public.tests set builder_content=%s,updated_at=now() where id=%s", (Json(builder), test_id))
                    changed.append(title)
    print(f"Corrected instructions in {len(changed)} drafts: {', '.join(changed)}")
    print(f"Backup: {backup}")


if __name__ == "__main__":
    main()
