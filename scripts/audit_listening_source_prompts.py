"""Rank Listening prompt text against the linked Google Doc tab text."""

import html
import re

from rapidfuzz.fuzz import partial_ratio

from import_intensive_lr_docs import DOCS, source_tabs, stable_id
from repair_five_listening_drafts import connection


def clean(value):
    value = html.unescape(re.sub(r"<[^>]+>", " ", value or ""))
    return re.sub(r"\s+", " ", value).strip().casefold()


def main():
    results = []
    with connection() as db, db.cursor() as cursor:
        for tab in source_tabs():
            cursor.execute("select code,primary_skill,builder_content from tests where id=%s",
                           (stable_id("test", DOCS[tab["doc"]], tab["id"]),))
            row = cursor.fetchone()
            if not row or row[1] != "LISTENING":
                continue
            code, _, builder = row
            source = clean(tab["text"])
            for part in builder["parts"]:
                for group in part["questionGroups"]:
                    for question in group["questions"]:
                        prompt = clean(question.get("prompt"))
                        if len(prompt) < 20:
                            continue
                        score = partial_ratio(prompt, source)
                        results.append((score, code, question["number"], prompt))
    results.sort()
    print("PROMPTS", len(results), "BELOW_65", sum(r[0] < 65 for r in results))
    for score, code, number, prompt in results[:30]:
        print(f"{score:.1f} {code} Q{number} {ascii(prompt[:140])}")


if __name__ == "__main__":
    main()
