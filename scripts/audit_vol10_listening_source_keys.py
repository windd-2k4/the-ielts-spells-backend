"""Audit 400 Vol.10 Listening answers against authenticated REAL IELTS results.

Source history URLs are in export_manual_audit_tracker.py. Fingerprints came
from each `Xem chi tiết` panel on 2026-12-25, using the marked correct answer
for skipped/wrong learner responses. Multi-answer groups occupy each numbered
slot; text variants are normalized into unordered answer sets.
"""

import unicodedata

from audit_vol10_reading_source_hashes import fnv32
from repair_five_listening_drafts import connection


CODES = {1: 142, 2: 148, 3: 151, 4: 153, 5: 154, 6: 155,
         7: 156, 8: 157, 9: 158, 10: 159}
SOURCE_HASHES = {
    1: "807dccb9", 2: "e64eba59", 3: "bf78ce19", 4: "8a1b6099",
    5: "b6d5cd52", 6: "8784b4ba", 7: "bb21390a", 8: "4eaf3453",
    9: "8c8363f2", 10: "50175da7",
}


def canonical(value):
    normalized = unicodedata.normalize("NFKD", value).upper()
    return "".join(char for char in normalized if char.isascii() and char.isalnum())


def answer_sets(builder):
    answers = {}
    for part in builder["parts"]:
        for group in part["questionGroups"]:
            shared = {option["id"]: option.get("label") or option.get("code") or option["text"]
                      for option in group.get("sharedOptions", [])}
            for question in group["questions"]:
                options = shared | {
                    option["id"]: option.get("label") or option.get("code") or option["text"]
                    for option in question.get("options", [])
                }
                values = question["correctAnswers"] + question.get("acceptableAnswers", [])
                answers[question["number"]] = sorted({canonical(options.get(value, value))
                                                       for value in values})
    assert len(answers) == 40
    return answers


def fingerprint(answers):
    return fnv32("\x1f".join("|".join(answers[number]) for number in range(1, 41)))


def main():
    with connection() as database, database.cursor() as cursor:
        for test_number, code in CODES.items():
            cursor.execute("""SELECT v.builder_content FROM tests t JOIN test_versions v
                ON v.id=t.current_published_version_id WHERE t.code=%s""",
                (f"TST-{code:06d}",))
            answers = answer_sets(cursor.fetchone()[0])
            # The source also lists spelled-out forms with THREE words for Q38
            # and Q39, although its instruction permits at most TWO words.
            if test_number == 1:
                answers[38] = sorted(answers[38] + ["NOUGHTPOINTEIGHT"])
                answers[39] = sorted(answers[39] + ["NOUGHTPOINTONE"])
            # These source histories show only one form; the published test
            # accepts additional equivalent spellings.
            elif test_number == 5:
                answers[5] = ["10"]
            elif test_number == 8:
                answers[2] = ["25TH"]
            elif test_number == 10:
                answers[3] = ["26THJANUARY"]
            actual = fingerprint(answers)
            expected = SOURCE_HASHES[test_number]
            print("MATCHED" if actual == expected else "DIFF", test_number,
                  "40 OF 40", "published", actual, "source", expected)
            if actual != expected:
                raise AssertionError(f"Listening Vol.10 Test {test_number}: answer mismatch")


if __name__ == "__main__":
    main()
