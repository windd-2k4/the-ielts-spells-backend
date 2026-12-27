"""Read-only summary of missing test-bank cover images."""

from collections import Counter
from repair_five_listening_drafts import connection


def main():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select id::text, code, title, catalog_collection, status::text,
                       builder_content -> 'coverImage' as cover_image
                    from public.tests where status <> 'ARCHIVED' order by code""")
        rows = [dict(zip(("id", "code", "title", "collection", "status", "coverImage"), row))
                for row in cursor.fetchall()]
    missing = [item for item in rows if not item["coverImage"]]
    print("TOTAL", len(rows), "MISSING", len(missing))
    print("MISSING_BY_COLLECTION", dict(Counter(item.get("collection") or "NONE" for item in missing)))
    print("MISSING_BY_STATUS", dict(Counter(item["status"] for item in missing)))
    for item in missing:
        print(item["id"], item["code"], item["title"].encode("ascii", "replace").decode(),
              item["collection"], item["status"])


if __name__ == "__main__":
    main()
