"""Restore source wording for published hurricane Reading questions.

Dry run by default. --apply creates and publishes a new version.
"""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000203"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
HEADINGS = {
    "i": ("The natural cycle of hurricanes", "Hurricanes in history"),
    "ii": ("How hurricanes forms", "How hurricanes form"),
    "iii": ("How a laboratory exercise reroute a hurricane", "How a laboratory exercise re-routed a hurricane"),
    "vii": ("How lives might be saved", "How lives might have been saved"),
}
SUMMARY = """Hurricanes originate as groups of [[1]] over the tropical oceans. Low-latitude seas continuously provide heat and moisture to the atmosphere, producing warm, humid air above the sea surface. When this air rises, the water vapour in it condenses to form clouds and precipitation. [[2]] releases heat—the solar heat it took to evaporate the water at the ocean surface. This so-called latent [[3]] of condensation makes the air more buoyant, causing it to ascend still higher in a self-reinforcing feedback process. Eventually, the tropical depression begins to organise and strengthen, forming the familiar [[4]]—the calm central hub around which a hurricane spins. On passing over [[5]], the hurricane’s sustaining source of warm water is cut off, which leads to the storm’s rapid weakening."""
PROMPTS = {
    8: "Hurricanes originate as groups of ___ over the tropical oceans.",
    9: "___ releases heat—the solar heat it took to evaporate the water at the ocean surface.",
    10: "This so-called latent ___ of condensation makes the air more buoyant.",
    11: "The tropical depression forms the familiar ___—the calm central hub around which a hurricane spins.",
    12: "On passing over ___, the hurricane’s sustaining source of warm water is cut off.",
}
MULTIPLE_CHOICE = {
    13: (
        "What encouraged the writer to restart researching hurricane control?",
        ["the huge damage hurricanes trigger", "the developments in computer technologies",
         "the requirement of some local people", "the chaos theory learnt as a student"],
        "B",
    ),
    14: (
        "What was the writer’s reaction after their first experiment?",
        ["surprised that their intervention had not achieved a lot.",
         "ecstatic with the achievement the first experiment had.",
         "surprised that their intervention had the intended effect.",
         "regretful about the impending success."],
        "C",
    ),
}


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (CODE,))
        test_id = cursor.fetchone()[0]
    endpoint = f"{API}/{test_id}"
    session = authorized_session("phong20040610a4@gmail.com")
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    groups = builder["passages"][0]["questionGroups"]
    assert [g["typeFormat"] for g in groups] == ["MATCHING_HEADINGS", "FILL_IN_BLANK", "MULTIPLE_CHOICE"]
    heading_options = {o["code"]: o for o in groups[0]["sharedOptions"]}
    for code, (old, new) in HEADINGS.items():
        assert heading_options[code]["text"] == old
        heading_options[code]["text"] = new
    summary = groups[1]
    assert [q["number"] for q in summary["questions"]] == list(range(8, 13))
    assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", SUMMARY)] == list(range(1, 6))
    summary["title"] = "Questions 8–12"
    summary["gapFillTemplate"] = SUMMARY
    summary["instructions"] = "Choose ONE WORD ONLY from the passage for each answer."
    for question in summary["questions"]:
        question["prompt"] = PROMPTS[question["number"]]
    multiple = groups[2]
    assert [q["number"] for q in multiple["questions"]] == [13, 14]
    multiple["title"] = "Questions 13–14"
    for question in multiple["questions"]:
        prompt, texts, correct_label = MULTIPLE_CHOICE[question["number"]]
        options = sorted(question["options"], key=lambda o: o["label"])
        assert [o["label"] for o in options] == list("ABCD")
        assert [o["label"] for o in options if o["id"] in question["correctAnswers"]] == [correct_label]
        question["prompt"] = prompt
        for option, text in zip(options, texts):
            option["text"] = text
    if not args.apply:
        print("READY", CODE, "headings, summary, multiple choice")
        return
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
            on v.id=t.current_published_version_id where t.code=%s""", (CODE,))
        published = cursor.fetchone()[0]
    current = published["passages"][0]["questionGroups"]
    assert current[1]["gapFillTemplate"] == SUMMARY
    assert all({o["code"]: o["text"] for o in current[0]["sharedOptions"]}[key] == new
               for key, (_, new) in HEADINGS.items())
    print("PUBLISHED", CODE, "source wording verified")


if __name__ == "__main__":
    main()
