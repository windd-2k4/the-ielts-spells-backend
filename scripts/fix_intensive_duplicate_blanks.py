"""Remove duplicated source blank markers from published Intensive tests.

Uses the versioned publish flow in fix_intensive_source_gap_templates.
"""

import re

import fix_intensive_source_gap_templates as base
from repair_five_listening_drafts import connection


SIMPLE = {
    "TST-000206": [7, 8, 9, 10],
    "TST-000218": [5, 6, 7, 8, 9],
    "TST-000228": [7, 8, 9, 10],
    "TST-000272": list(range(1, 11)),
    "TST-000273": list(range(1, 11)),
    "TST-000279": list(range(6, 11)),
}
CODES = list(SIMPLE) + [
    "TST-000207", "TST-000225", "TST-000227", "TST-000260",
    "TST-000313", "TST-000321", "TST-000338",
]


def replace_numbered(template, prompts, numbers):
    for position, number in enumerate(numbers, 1):
        old = f"[{number}]"
        slot = f"[[{position}]]"
        assert old in template and slot in template
        template = template.replace(old, slot, 1)
        # The importer added a second input slot after the original source blank.
        template = template.replace(f" {slot}", "", 1)
        prompts[number] = prompts[number].replace(old, "______")
    return template, prompts


def proposal(code, group):
    template = group["gapFillTemplate"]
    questions = group["questions"]
    prompts = {q["number"]: q["prompt"] for q in questions}
    original = template
    if code in SIMPLE:
        template, prompts = replace_numbered(template, prompts, SIMPLE[code])
    elif code == "TST-000207":
        template = (
            "A possible explanation for the appeal of flowers\n"
            "It has been suggested that our intense response to flowers originates in prehistoric times. "
            "The presence of flowers might indicate a potential source of [[1]] in a particular location, "
            "and primitive humans would search for such signs when looking for a suitable site to raise their [[2]]. "
            "The interpretation of these signs was essential for the survival of our ancestors. "
            "However, the problem with this idea is that the plants producing the most attractive flowers "
            "do not usually have fruit which is [[3]]."
        )
        prompts = {
            12: "The presence of flowers might indicate a potential source of ______ in a particular location.",
            13: "Primitive humans would search for such signs when looking for a suitable site to raise their ______.",
            14: "Plants producing the most attractive flowers do not usually have fruit which is ______.",
        }
    elif code == "TST-000225":
        for position, number in enumerate(range(11, 15), 1):
            template = template.replace(f"[[{position}]]{number}___", f"[[{position}]]")
            prompts[number] = prompts[number].replace(f"___{number}___", "______")
    elif code == "TST-000227":
        template = template.replace("[10] . [[1]]", "[[1]].")
        for position in range(2, 6):
            template = template.replace(f"[[[{position}]]]", f"[[{position}]]")
        for number in range(10, 15):
            prompts[number] = prompts[number].replace(f"[{number}]", "______")
    elif code == "TST-000260":
        template = template.replace("finding a ___ (not enough)", "finding a job (not enough)")
        prompts = {10: prompts[10].replace("finding a ___ (not enough)", "finding a job (not enough)")}
    elif code == "TST-000313":
        template = template.replace(
            "if necessary RFDS provides: [[4]] and ______ for regular use\n"
            "if necessary RFDS provides: [[5]] and ______ for regular use",
            "if necessary RFDS provides: [[4]] and [[5]] for regular use",
        )
        prompts = {
            11: "If necessary, RFDS provides ______ and toothbrushes for regular use.",
            12: "If necessary, RFDS provides toothpaste and ______ for regular use.",
        }
    elif code == "TST-000321":
        for position, number in enumerate(range(7, 14), 1):
            template = template.replace("[...]", f"[[{position}]]", 1)
            template = template.replace(f" [[{position}]]\n", "\n", 1)
            if template.endswith(f" [[{position}]]"):
                template = template[: -len(f" [[{position}]]")]
            prompts[number] = prompts[number].replace("[...]", "______")
        template = template.replace(
            "rubber was used in the creation of the [[5]] industry during the Industrial Revolution",
            "rubber was used in [[5]] during the Industrial Revolution",
        )
        prompts[11] = "During the Industrial Revolution, rubber was used in ______."
    elif code == "TST-000338":
        template = (
            "The television series based on Ekman’s work\n"
            "A new TV series based on Ekman’s work features a hero named Lightman, who detects lies. "
            "Initially, Ekman was unenthusiastic about the TV project because he feared the possibility "
            "of encouraging viewers [[1]]. For example, he was worried that one day the programme "
            "could result in [[2]] not being carried out. Ultimately, he has given the show his blessing "
            "because he is not aware of any other comparable programme based on a single person’s [[3]]. "
            "The [[4]] of the show’s producer have been another pleasant surprise and, considering the genre, "
            "Ekman is happy with the show’s overall [[5]]."
        )
        prompts = {
            6: "Ekman feared the possibility of encouraging viewers ______.",
            7: "He worried the programme could result in ______ not being carried out.",
            8: "He knows of no comparable programme based on a single person’s ______.",
            9: "The ______ of the show’s producer have been another pleasant surprise.",
            10: "Considering the genre, Ekman is happy with the show’s overall ______.",
        }
    else:
        raise AssertionError(code)
    assert template != original, code
    expected = list(range(1, len(questions) + 1))
    assert sorted(int(n) for n in re.findall(r"\[\[(\d+)\]\]", template)) == expected, code
    return {
        "group": group["title"],
        "template": template,
        "prompts": prompts,
        "old_checks": {questions[0]["number"]: questions[0]["prompt"][:12]},
    }


with connection() as db, db.cursor() as cursor:
    cursor.execute(
        "select code,builder_content from tests where code=any(%s) and status='PUBLISHED'",
        (CODES,),
    )
    rows = cursor.fetchall()
assert len(rows) == len(CODES)
for code, builder in rows:
    sections = builder.get("passages") or builder.get("parts")
    groups = [g for p in sections for g in p.get("questionGroups", []) if g.get("gapFillTemplate")]
    assert len(groups) == 1, code
    base.UPDATES[code] = proposal(code, groups[0])

base.UPDATES = {code: base.UPDATES[code] for code in CODES}
base.main()
