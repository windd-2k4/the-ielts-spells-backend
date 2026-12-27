"""Restore source wording in two published Reading passages.

Dry run by default; --apply publishes new versions.
"""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
HEADING_FIXES = {
    "TST-000206": {
        "v": ("A lack of consensus among researchers", "Some obstacles to plant communication"),
        "vii": ("Plans for future research", "New technologies which helped researchers"),
    },
    "TST-000207": {
        "i": ("The evolution of plant breeding", "A negative reaction to receiving flowers"),
    },
}
PLANTS_SUMMARY = """Plants may send messages via their [[7]] according to Ariel Novoplansky of Ben-Gurion University in Israel. In one study, Novoplansky’s team planted rows of garden peas, and created conditions like a [[8]] around the first plant in each row. The plants responded by closing the tiny holes on their leaf surfaces, known as pores. They then appeared to signal to other plants nearby, causing them to respond in a similar way.

Research at the University of Aberdeen in Scotland, meanwhile, has focused on the networks of [[9]] which connect the plants beneath the soil. These structures, which extract sugars from the plants and supply them with phosphorus and nitrogen, also seem to play a key role in plant communication. Experiments involving broad bean plants and plant-eating insects called [[10]] have also produced some interesting results."""


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    session = authorized_session("phong20040610a4@gmail.com")
    for code, fixes in HEADING_FIXES.items():
        with connection() as db, db.cursor() as cursor:
            cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (code,))
            test_id = cursor.fetchone()[0]
        endpoint = f"{API}/{test_id}"
        detail = checked(session.get(endpoint, timeout=45))
        builder = copy.deepcopy(detail["builderContent"])
        groups = builder["passages"][0]["questionGroups"]
        assert groups[0]["typeFormat"] == "MATCHING_HEADINGS"
        options = {o["code"]: o for o in groups[0]["sharedOptions"]}
        for key, (old, new) in fixes.items():
            assert options[key]["text"] == old
            options[key]["text"] = new
        if code == "TST-000206":
            summary = groups[1]
            assert summary["typeFormat"] == "SUMMARY_COMPLETION"
            assert [q["number"] for q in summary["questions"]] == list(range(7, 11))
            assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", PLANTS_SUMMARY)] == list(range(7, 11))
            summary["gapFillTitle"] = "Plant communication research in Israel and Scotland"
            summary["gapFillTemplate"] = PLANTS_SUMMARY
        if not args.apply:
            print("READY", code, "source options and summary" if code == "TST-000206" else "source option")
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
            raise RuntimeError(f"{code}: {validation['issues']}")
        checked(session.patch(endpoint + "/status", json={
            "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
        }, timeout=60))
        with connection() as db, db.cursor() as cursor:
            cursor.execute("""select v.builder_content from tests t join test_versions v
                on v.id=t.current_published_version_id where t.code=%s""", (code,))
            published = cursor.fetchone()[0]
        current = published["passages"][0]["questionGroups"]
        assert all({o["code"]: o["text"] for o in current[0]["sharedOptions"]}[key] == new
                   for key, (_, new) in fixes.items())
        if code == "TST-000206":
            assert current[1]["gapFillTemplate"] == PLANTS_SUMMARY
        print("PUBLISHED", code)


if __name__ == "__main__":
    main()
