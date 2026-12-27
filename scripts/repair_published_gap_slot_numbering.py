"""Normalize confirmed absolute gap tokens to group-local slots in published tests."""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
TARGETS = {
    "TST-000276": (8, 9, 10),
    "TST-000265": (7, 8, 9, 10),
    "TST-000200": tuple(range(11, 21)),
    "TST-000206": (7, 8, 9, 10),
    "TST-000285": tuple(range(4, 11)),
    "TST-000301": (5, 6, 7),
}


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    session = authorized_session("phong20040610a4@gmail.com")
    for code, original_slots in TARGETS.items():
        with connection() as db, db.cursor() as cursor:
            cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (code,))
            test_id = cursor.fetchone()[0]
        endpoint = f"{API}/{test_id}"
        detail = checked(session.get(endpoint, timeout=45))
        builder = copy.deepcopy(detail["builderContent"])
        groups = [g for unit in builder.get("passages", []) + builder.get("parts", [])
                  for g in unit.get("questionGroups", [])]
        targets = []
        for group in groups:
            template = group.get("gapFillTemplate") or ""
            tokens = tuple(map(int, re.findall(r"\[\[(\d+)\]\]", template)))
            if tokens == original_slots:
                assert len(group["questions"]) == len(tokens)
                assert [q["number"] for q in group["questions"]] == list(original_slots)
                group["gapFillTemplate"] = re.sub(
                    r"\[\[(\d+)\]\]",
                    lambda match: f"[[{int(match.group(1)) - original_slots[0] + 1}]]",
                    template,
                )
                targets.append(group)
        assert len(targets) == 1, (code, len(targets))
        print("READY", code, original_slots, "->", tuple(range(1, len(original_slots) + 1)))
        if not args.apply:
            continue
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
        published_groups = [g for unit in published.get("passages", []) + published.get("parts", [])
                            for g in unit.get("questionGroups", [])]
        assert any(g.get("gapFillTemplate") == targets[0]["gapFillTemplate"] for g in published_groups)
        print("PUBLISHED", code, "local slots verified")


if __name__ == "__main__":
    main()
