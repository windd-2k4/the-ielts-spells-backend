"""Compare published Vol.10 Reading keys to authenticated REAL IELTS histories.

Source answers were read from the authenticated `Xem chi tiết` result on
2026-12-24. For incorrect source attempts, use `.coll-des .res` (the correct
answer), rather than `.result-display` (the learner's submitted answer).
"""

from audit_vol10_reading_source_hashes import fnv32
from repair_five_listening_drafts import connection


SOURCE_5 = [
    "NOT GIVEN", "FALSE", "TRUE", "FALSE", "NOT GIVEN", "TRUE", "NOT GIVEN",
    "TRUE", "worm", "clay", "dizziness", "accidents", "government", "iii",
    "v", "x", "vii", "viii", "i", "iv", "A,D", "A,D", "silence", "opera",
    "reward", "more permanent", "giant clams", "ten months", "marble and bronze",
    "wooden casing", "inscriptions", "mechanical clock", "C", "H", "F", "G",
    "B", "C", "C", "A",
]

SOURCE_8 = [
    "infection", "soldiers", "lecture", "sounds", "finger", "line", "decapoint",
    "NOT GIVEN", "FALSE", "TRUE", "NOT GIVEN", "TRUE", "FALSE", "D", "G", "B",
    "A", "H", "B", "A", "B", "C", "Poetics", "Tragedy", "landmarks",
    "weaknesses", "A", "C", "B", "A", "D", "YES", "NOT GIVEN", "NO", "NO",
    "YES", "C", "G", "B", "E",
]

SOURCE_9 = [
    "governess", "diary", "artists", "museums", "ambition", "mycology",
    "FALSE", "NOT GIVEN", "TRUE", "FALSE", "TRUE", "FALSE", "NOT GIVEN",
    "E", "B", "F", "C", "A", "E", "B", "E", "D", "C", "smile", "dialog",
    "tools", "A", "B", "C", "A", "YES", "NO", "YES", "NOT GIVEN", "NO",
    "F", "H", "C", "E", "A",
]

SOURCES = {
    145: (2988619, SOURCE_5),
    149: (2975723, SOURCE_8),
    150: (2985978, SOURCE_9),
}

# FNV32 of forty canonical answers, separated with U+001F. The source's
# `.res` value is used for wrong/skipped questions; accepted text variants are
# concatenated after the primary answer. Source history IDs are in the tracker.
SOURCE_FINGERPRINTS = {
    140: "49774270", 141: "e5a7b60f", 143: "1a518179",
    144: "57d8dcea", 146: "cf7d57d", 147: "2d4e3820",
    152: "4cd1bec8",
}


def canonical(value):
    return "".join(character for character in value.upper() if character.isalnum())


def audit(code, source):
    with connection() as database, database.cursor() as cursor:
        cursor.execute("""SELECT v.builder_content FROM tests t JOIN test_versions v
            ON v.id=t.current_published_version_id WHERE t.code=%s""", (f"TST-{code:06d}",))
        builder = cursor.fetchone()[0]
    matched = 0
    for passage in builder["passages"]:
        for group in passage["questionGroups"]:
            shared = {option["id"]: option.get("label") or option.get("code") or option["text"]
                      for option in group.get("sharedOptions", [])}
            for question in group["questions"]:
                options = shared | {
                    option["id"]: option.get("label") or option.get("code") or option["text"]
                    for option in question.get("options", [])
                }
                number = question["number"]
                published = ",".join(options.get(answer, answer)
                                     for answer in question["correctAnswers"])
                expected = source[number - 1]
                if canonical(published) != canonical(expected):
                    print("DIFF", code, number, repr(expected), repr(published))
                else:
                    matched += 1
    print("MATCHED", code, matched, "OF", len(source))


def main():
    for code, (_, source) in SOURCES.items():
        audit(code, source)
    with connection() as database, database.cursor() as cursor:
        for code, expected_hash in SOURCE_FINGERPRINTS.items():
            cursor.execute("""SELECT v.builder_content FROM tests t JOIN test_versions v
                ON v.id=t.current_published_version_id WHERE t.code=%s""",
                (f"TST-{code:06d}",))
            builder = cursor.fetchone()[0]
            answers = {}
            for passage in builder["passages"]:
                for group in passage["questionGroups"]:
                    shared = {option["id"]: option.get("label") or option.get("code") or option["text"]
                              for option in group.get("sharedOptions", [])}
                    for question in group["questions"]:
                        options = shared | {
                            option["id"]: option.get("label") or option.get("code") or option["text"]
                            for option in question.get("options", [])
                        }
                        values = question["correctAnswers"] + question.get("acceptableAnswers", [])
                        answers[question["number"]] = canonical(",".join(options.get(value, value)
                                                                         for value in values))
            actual_hash = fnv32("\x1f".join(answers.get(number, "")
                                           for number in range(1, 41)))
            print("MATCHED" if actual_hash == expected_hash else "DIFF",
                  code, "40 OF 40", "hash", actual_hash, "source", expected_hash)


if __name__ == "__main__":
    main()
