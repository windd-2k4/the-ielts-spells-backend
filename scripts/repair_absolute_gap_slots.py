"""Repair two recently restored source summaries to use group-local slot numbers."""

import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    session = authorized_session("phong20040610a4@gmail.com")
    for code, group_index, count in (("TST-000203", 1, 5), ("TST-000208", 1, 6)):
        with connection() as db, db.cursor() as cursor:
            cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (code,))
            test_id = cursor.fetchone()[0]
        endpoint = f"{API}/{test_id}"
        detail = checked(session.get(endpoint, timeout=45))
        builder = copy.deepcopy(detail["builderContent"])
        group = builder["passages"][0]["questionGroups"][group_index]
        template = group["gapFillTemplate"]
        assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", template)] == list(range(8, 8 + count))
        group["gapFillTemplate"] = re.sub(
            r"\[\[(\d+)\]\]", lambda m: f"[[{int(m.group(1)) - 7}]]", template
        )
        assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", group["gapFillTemplate"])] == list(range(1, count + 1))
        checked(session.post(endpoint + "/revisions", json={"draftRevision": detail["draftRevision"]}, timeout=45))
        detail = checked(session.get(endpoint, timeout=45))
        payload = {key: detail.get(key) for key in (
            "title", "description", "skill", "testType", "durationMinutes",
            "version", "tags", "draftRevision", "collection",
        )}
        payload["builderContent"] = builder
        detail = checked(session.put(endpoint, json=payload, timeout=60))
        validation = checked(session.get(endpoint + "/validation", timeout=45))
        if not validation["publishable"]:
            raise RuntimeError(str(validation["issues"]))
        checked(session.patch(endpoint + "/status", json={
            "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
        }, timeout=60))
        with connection() as db, db.cursor() as cursor:
            cursor.execute("""select v.builder_content from tests t join test_versions v
                on v.id=t.current_published_version_id where t.code=%s""", (code,))
            published = cursor.fetchone()[0]
        assert published["passages"][0]["questionGroups"][group_index]["gapFillTemplate"] == group["gapFillTemplate"]
        print("PUBLISHED", code, "group-local slots verified")


if __name__ == "__main__":
    main()
