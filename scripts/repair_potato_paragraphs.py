"""Restore paragraph tags for the published Potato passage without changing text offsets."""

import argparse
import json
import re
from datetime import datetime, timezone
from html.parser import HTMLParser
from pathlib import Path

from psycopg2.extras import Json
from repair_five_listening_drafts import connection


TITLE = "The Impact of the Potato"
SOURCE = Path("src/main/resources/db/migration/V094__seed_reading_practice_tests.sql")


class Text(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.parts = []

    def handle_data(self, data):
        self.parts.append(data)


def text(value):
    parser = Text()
    parser.feed(value)
    return "".join(parser.parts)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    sql = SOURCE.read_text(encoding="utf-8")
    match = re.search(r"\$\$(\{.*?\})\$\$::jsonb", sql[sql.index("Practice 5. The Impact of the Potato"):], re.S)
    if not match:
        raise RuntimeError("Original Potato passage missing")
    original = json.loads(match.group(1))["passages"][0]["content"]
    if len(re.findall(r"<p>", original)) != 10:
        raise RuntimeError("Original passage no longer has ten paragraphs")

    with connection() as db:
        with db.cursor() as cursor:
            cursor.execute("select id::text, builder_content from public.tests where title = %s for update", (TITLE,))
            test_id, builder = cursor.fetchone()
            passages = builder["passages"]
            if len(passages) != 1:
                raise RuntimeError("Unexpected builder passage count")
            cursor.execute("""select s.id::text, s.content_html from public.test_version_sections s
                              join public.test_versions v on v.id = s.test_version_id
                              where v.test_id = %s order by s.id for update""", (test_id,))
            sections = cursor.fetchall()
            if len(sections) != 2:
                raise RuntimeError("Unexpected published version count")
            old = passages[0]["content"]
            if any(body != old for _, body in sections):
                raise RuntimeError("Published versions differ from builder")
            if text(old) != TITLE + text(original):
                raise RuntimeError("Original and published passage text differ")
            fixed = f"<p>{TITLE}</p>" + original
            if text(fixed) != text(old):
                raise RuntimeError("Repair would change annotation offsets")
            print(json.dumps({"test": TITLE, "versions": len(sections), "oldParagraphs": old.count("<p>"),
                              "newParagraphs": fixed.count("<p>")}, ensure_ascii=False))
            if not args.apply:
                db.rollback()
                return
            backup = Path("data") / f"potato-paragraph-backup-{datetime.now(timezone.utc):%Y%m%d-%H%M%S}.json"
            backup.write_text(json.dumps({"testId": test_id, "builder": builder, "sections": sections}, ensure_ascii=False), encoding="utf-8")
            passages[0]["content"] = fixed
            cursor.execute("update public.tests set builder_content = %s where id = %s", (Json(builder), test_id))
            for section_id, body in sections:
                cursor.execute("update public.test_version_sections set content_html = %s where id = %s and content_html = %s",
                               (fixed, section_id, body))
                if cursor.rowcount != 1:
                    raise RuntimeError("Concurrent section edit")
            print(f"BACKUP={backup}")


if __name__ == "__main__":
    main()
