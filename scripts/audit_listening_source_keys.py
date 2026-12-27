"""Compare explicit answer lines in Intensive Listening source tabs to published keys."""

import html
import re

from import_intensive_lr_docs import DOCS, source_tabs, stable_id
from repair_five_listening_drafts import connection


def norm(value):
    return re.sub(r"[^a-z0-9]+", "", html.unescape(str(value)).casefold())


def main():
    compared = []
    unmatched = []
    with connection() as db, db.cursor() as cursor:
        for tab in source_tabs():
            pairs = re.findall(r"Câu\s+(\d{1,2}):\s*([^\n\x0b]+)", tab["text"])
            if not pairs:
                continue
            cursor.execute(
                "select code,primary_skill,builder_content from tests where id=%s",
                (stable_id("test", DOCS[tab["doc"]], tab["id"]),),
            )
            row = cursor.fetchone()
            if not row or row[1] != "LISTENING":
                continue
            code, _, builder = row
            questions = {
                question["number"]: (question, group)
                for part in builder.get("parts", [])
                for group in part.get("questionGroups", [])
                for question in group.get("questions", [])
            }
            for num, raw in pairs:
                number = (int(num) - 1) % 10 + 1
                if number not in questions:
                    continue
                question, group = questions[number]
                options = question.get("options", []) + group.get("sharedOptions", [])
                answers = []
                for answer in question.get("correctAnswers", []):
                    option = next((o for o in options if o["id"] == answer), None)
                    answers.append(
                        (option.get("label") or option.get("code") or option["text"])
                        if option else answer
                    )
                source = raw.strip()
                first = source.split(" ", 1)[0].strip(" -:.)")
                ok = any(
                    norm(answer) == norm(first)
                    or norm(answer) == norm(source)
                    or (norm(answer) and norm(answer) in norm(source))
                    for answer in answers
                )
                record = (code, number, source, answers)
                compared.append(record)
                if not ok:
                    unmatched.append(record)
    print("COMPARED", len(compared), "UNMATCHED", len(unmatched))
    for record in unmatched[:25]:
        print(repr(record))


if __name__ == "__main__":
    main()
