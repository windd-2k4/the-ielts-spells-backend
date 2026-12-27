"""Repair source transcription errors in published Intensive Reading/Listening tests.

Each update is a versioned admin revision; the previous published version is retained.
"""

import argparse

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
UPDATES = {
    "TST-000203": {
        "group": "Questions 34-38",
        "template": (
            "Hurricanes begin as groups of [[1]] over tropical oceans.\n"
            "[[2]] of water vapour releases energy into the air.\n"
            "This energy is known as latent [[3]] and makes the air rise higher.\n"
            "As the storm strengthens, it develops a calm central [[4]].\n"
            "The storm weakens rapidly when it moves over [[5]]."
        ),
        "prompts": {
            8: "Hurricanes begin as groups of ______ over tropical oceans.",
            9: "______ of water vapour releases energy into the air.",
            10: "This energy is known as latent ______ and makes the air rise higher.",
            11: "As the storm strengthens, it develops a calm central ______.",
            12: "The storm weakens rapidly when it moves over ______.",
        },
        "old_checks": {8: "34", 9: "35", 10: "latent 36", 11: "37", 12: "38"},
    },
    "TST-000212": {
        "group": "Questions 10–13",
        "template": (
            "There are 345 varieties of parrot worldwide; [[1]] live in Australia.\n"
            "In the [[2]], the mapmaker [[3]] showed parrots in that region.\n"
            "[[4]], a painter of animals and birds, later admired Australian parrots."
        ),
        "prompts": {
            10: "Of the 345 varieties of parrot worldwide, ______ live in Australia.",
            11: "As early as the ______, a mapmaker recognised parrots in Australia.",
            12: "The mapmaker ______ recognised parrots in Australia.",
            13: "______, a painter of animals and birds, commented on Australian parrots.",
        },
        "old_checks": {10: "[10]", 11: "[11]", 12: "16th century", 13: "[13]"},
    },
    "TST-000277": {
        "group": "SWIMMING LESSONS",
        "template": (
            "SWIMMING LESSONS\n"
            "Water familiarisation: using [[1]]\n"
            "Beginners: [[2]] techniques; opening the eyes underwater; swimming five metres\n"
            "Intermediate: main swimming strokes; introduction to [[3]]; swimming underwater; [[4]] in the water\n"
            "Other information: maximum 12 pupils per class; class for [[5]]\n"
            "Advanced: more efficient techniques; improving [[6]]; competitions\n"
            "Intermediate course begins Tuesday [[7]]\n"
            "Participants receive a swimming [[8]]\n"
            "Bring change for the [[9]]\n"
            "Benefits: improved [[10]]; could save a life"
        ),
        "prompts": {
            1: "Water familiarisation uses ______.",
            2: "Beginners learn ______ techniques.",
            3: "Intermediate lessons introduce ______.",
            4: "Intermediate lessons also cover ______ in the water.",
            5: "Each class has at most 12 pupils and is for ______.",
            6: "Advanced lessons help improve ______.",
            7: "The Intermediate course begins on Tuesday ______.",
            8: "Participants receive a swimming ______.",
            9: "Bring change for the ______.",
            10: "Swimming can improve ______.",
        },
        "old_checks": {3: "[3]", 4: "diving", 7: "[7]"},
    },
    "TST-000289": {
        "group": "Complete the notes below.",
        "template": (
            "INTRODUCTION TO TAXATION\n"
            "To certify income, enough [[1]] is needed: wage statements, independent freelancer statements, invoices and [[2]] statements.\n"
            "A tax year starts in [[3]]; a statement of employment is needed from [[4]].\n"
            "The maximum penalty for failing to pay tax is $[[5]].\n"
            "The tax rate changes when buying a [[6]].\n"
            "[[7]] for one kind of tax is easier.\n"
            "Online tax service: information uses less [[8]] space; fewer [[9]] are made; a [[10]] helps find the right form."
        ),
        "prompts": {
            1: "To certify income, enough ______ is needed.",
            2: "Income documents include ______ statements.",
            3: "A tax year starts in ______.",
            4: "A statement of employment is required from ______.",
            5: "The maximum penalty for failing to pay tax is $______.",
            6: "The tax rate changes when buying a ______.",
            7: "______ for one kind of tax is easier.",
            8: "Online information takes less ______ space.",
            9: "Online tax service results in fewer ______.",
            10: "A ______ helps users find the correct form.",
        },
        "old_checks": {1: "[1]", 2: "Enough evidence", 10: "[10]"},
    },
    "TST-000316": {
        "group": "Questions 1–3",
        "template": "Diagram label 14: [[1]]\nDiagram label 15: [[2]]\nDiagram label 16: [[3]]",
        "prompts": {
            1: "Diagram label 14: ______.",
            2: "Diagram label 15: ______.",
            3: "Diagram label 16: ______.",
        },
        "old_checks": {1: "chain", 2: "gear", 3: "motor"},
    },
    "TST-000311": {
        "group": "Questions 8–13",
        "template": (
            "THE DEVELOPMENT OF PAPER\n"
            "Place | Date of introduction | Materials used | Method of production\n"
            "Egypt | about 2400 BC | a plant called papyrus | [[1]] of the plant were softened in water, woven and pounded\n"
            "Europe | unknown | parchment made from the skin of animals such as [[2]] | skin was dried and [[3]]\n"
            "China | 105 AD | [[4]] of a mulberry tree and hemp rags | ingredients were mixed with water, pressed and put outside in the sun\n"
            "[[5]] | 751 AD | flax and hemp | mills made of [[6]] were used"
        ),
        "prompts": {
            8: "Egypt (about 2400 BC): ______ of the papyrus plant were softened in water, woven and pounded.",
            9: "Europe: Parchment was made from the skin of animals such as ______.",
            10: "Europe: The animal skin was dried and ______.",
            11: "China (105 AD): ______ of a mulberry tree and hemp rags were used.",
            12: "Place (751 AD): ______.",
            13: "At that place, mills made of ______ were used.",
        },
        "old_checks": {8: "[...]", 10: "[...]", 11: "but outside", 13: "used were"},
    },
    "TST-000324": {
        "group": "Complete the notes below.",
        "template": (
            "Dolls\n"
            "Earliest known dolls: represented religious figures; used as toys\n"
            "Egypt, 2000 BC: wooden bodies; [[1]] used for the hair\n"
            "Ancient Greece and Rome: dolls given to [[2]] by older girls\n"
            "600 BC: realistic dolls had separate clothes and movable [[3]]\n"
            "17th and 18th centuries: dolls made of [[4]] became more common; moulds made of [[5]]\n"
            "1800s: new mixtures known as [[6]]; recipes kept secret"
        ),
        "prompts": {
            1: "Egypt, 2000 BC: ______ was used for the hair of wooden dolls.",
            2: "Ancient Greece and Rome: dolls were given to ______ by older girls.",
            3: "600 BC: realistic dolls had separate clothes and ______ that could be put in different positions.",
            4: "17th and 18th centuries: dolls made of ______ became more common.",
            5: "17th and 18th centuries: moulds for wax dolls were made of ______.",
            6: "1800s: new mixtures for making dolls were known as ______.",
        },
        "old_checks": {1: "_____, _____", 5: "cleans or wax dollmakers", 6: "recipes for these mixtures"},
    },
}


def checked_response(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--code", choices=UPDATES)
    args = parser.parse_args()
    selected = [args.code] if args.code else list(UPDATES)
    with connection() as db, db.cursor() as cursor:
        cursor.execute("select id::text,code from tests where code=any(%s) and status='PUBLISHED'",
                       (selected,))
        rows = cursor.fetchall()
    if len(rows) != len(selected):
        raise RuntimeError("Expected all selected tests to be published")
    session = authorized_session("phong20040610a4@gmail.com")
    for test_id, code in sorted(rows):
        update = UPDATES[code]
        endpoint = f"{API}/{test_id}"
        detail = checked_response(session.get(endpoint, timeout=45))
        assert detail["code"] == code and detail["status"] == "PUBLISHED"
        sections = detail["builderContent"].get("passages") or detail["builderContent"].get("parts")
        groups = sections[0]["questionGroups"]
        group = next(g for g in groups if g["title"] == update["group"])
        assert all(q["number"] in [x["number"] for x in group["questions"]]
                   for q in group["questions"] if q["number"] in update.get("prompts", {}))
        for question in group["questions"]:
            number = question["number"]
            if number in update["old_checks"]:
                assert update["old_checks"][number] in question["prompt"], (code, number)
        if not args.apply:
            print("READY", code, detail["title"], flush=True)
            continue
        checked_response(session.post(endpoint + "/revisions",
                                      json={"draftRevision": detail["draftRevision"]}, timeout=45))
        detail = checked_response(session.get(endpoint, timeout=45))
        sections = detail["builderContent"].get("passages") or detail["builderContent"].get("parts")
        group = next(g for g in sections[0]["questionGroups"]
                     if g["title"] == update["group"])
        group["gapFillTemplate"] = update["template"]
        for question in group["questions"]:
            if question["number"] in update.get("prompts", {}):
                question["prompt"] = update["prompts"][question["number"]]
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes", "version",
                    "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        detail = checked_response(session.put(endpoint, json=payload, timeout=60))
        validation = checked_response(session.get(endpoint + "/validation", timeout=45))
        if not validation["publishable"]:
            raise RuntimeError(f"{code}: validation failed {validation['issues']}")
        checked_response(session.patch(endpoint + "/status",
                                       json={"status": "PUBLISHED", "draftRevision": detail["draftRevision"]},
                                       timeout=60))
        print("PUBLISHED", code, flush=True)


if __name__ == "__main__":
    main()
