"""Attach already imported Session 1–2 audio files to ten Listening drafts.

The file IDs below were matched against the supplied Drive folders by filename
and byte size. Run from the backend directory; default mode only validates.
"""
import argparse
import json
from datetime import datetime
from pathlib import Path

from psycopg2.extras import Json

from repair_five_listening_drafts import connection


AUDIO_FILES = {
    "A tour guide from Travel-lite Travel Agency": ("20000000-0000-0000-0000-000000000003", 9702018),
    "Bankside Cultural Complex": ("20000000-0000-0000-0000-000000000107", 13582701),
    "Forest Lake Campsite": ("20000000-0000-0000-0000-000000000103", 6894349),
    "Information for Volunteers at Clifton Bird Park": ("20000000-0000-0000-0000-000000000109", 7219054),
    "Linwood Apartment Complex": ("20000000-0000-0000-0000-000000000108", 5191341),
    "Presentation on Foot Injuries among Sports Players": ("20000000-0000-0000-0000-000000000004", 8609739),
    "Queensland Festival": ("20000000-0000-0000-0000-000000000006", 6977592),
    "Sports Information for Parents": ("20000000-0000-0000-0000-000000000102", 6081838),
    "Starting work at Hollies supermarket": ("20000000-0000-0000-0000-000000000104", 6260859),
    "The scholarships offered by the hospitality industry in Scotland": ("20000000-0000-0000-0000-000000000007", 17094562),
}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with connection() as db:
        with db.cursor() as cursor:
            cursor.execute("""
                SELECT id::text, original_filename, size_bytes, mime_type, archived_at
                FROM public.learning_resource_files WHERE id = ANY(%s::uuid[])
            """, ([item[0] for item in AUDIO_FILES.values()],))
            files = {row[0]: row for row in cursor.fetchall()}
            if len(files) != len(AUDIO_FILES):
                raise RuntimeError("Some audio assets are missing from Media Library")
            cursor.execute("""
                SELECT id, title, status, draft_revision, builder_content
                FROM public.tests WHERE title = ANY(%s) FOR UPDATE
            """, (list(AUDIO_FILES),))
            rows = {row[1]: row for row in cursor.fetchall()}
            if set(rows) != set(AUDIO_FILES):
                raise RuntimeError("Expected Listening drafts are missing")
            for title, (file_id, drive_size) in AUDIO_FILES.items():
                row = rows[title]
                file = files[file_id]
                if row[2] != "DRAFT" or len(row[4].get("parts", [])) != 1:
                    raise RuntimeError(f"Unexpected draft structure: {title}")
                if row[4]["parts"][0].get("audioUrl"):
                    raise RuntimeError(f"Audio already attached: {title}")
                if file[2] != drive_size or file[3] != "audio/mpeg" or file[4] is not None:
                    raise RuntimeError(f"Media mismatch: {title}")
                print(f"Matched {title} to {file[1]} ({drive_size} bytes)")
            if not args.apply:
                db.rollback()
                print("Dry run only. Pass --apply to attach.")
                return
            backup = Path("data") / f"session-1-2-audio-backup-{datetime.now().strftime('%Y%m%d-%H%M%S')}.json"
            backup.write_text(json.dumps([{"id": str(row[0]), "title": title, "revision": row[3], "builderContent": row[4]}
                                          for title, row in rows.items()], ensure_ascii=False, indent=2), encoding="utf-8")
            for title, (file_id, _) in AUDIO_FILES.items():
                row = rows[title]
                builder = row[4]
                builder["audioMode"] = "PER_PART"
                builder["parts"][0]["audioUrl"] = f"/admin/library/files/{file_id}/content"
                builder["parts"][0]["audioFilename"] = files[file_id][1]
                cursor.execute("""
                    UPDATE public.tests SET builder_content=%s, draft_revision=draft_revision+1, updated_at=now()
                    WHERE id=%s AND status='DRAFT' AND draft_revision=%s
                """, (Json(builder), row[0], row[3]))
                if cursor.rowcount != 1:
                    raise RuntimeError(f"Concurrent change: {title}")
            db.commit()
            print(f"Attached 10 audio files. Backup: {backup}")


if __name__ == "__main__":
    main()
