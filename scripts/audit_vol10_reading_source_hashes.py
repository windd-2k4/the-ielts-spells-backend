"""Compare Vol.10 Reading passage paragraphs against source-page fingerprints.

Source fingerprints were captured from the authenticated REAL IELTS detail pages
on 2026-12-24. Each passage contains only direct text paragraphs; inline answer
widgets are excluded. No source text or credentials are stored in this script.
"""

import re
import unicodedata

from lxml import html

from repair_five_listening_drafts import connection


SOURCE = {
    1: [(10, "b7e3ca14"), (10, "2dc3d561"), (8, "d90750a3")],
    2: [(9, "9ebbd205"), (5, "e11bb8c3"), (10, "7debfc2")],
    3: [(9, "aa9bed38"), (8, "cbca211"), (9, "5b4dcb3")],
    4: [(11, "6223008d"), (7, "5e804db"), (11, "97f34445")],
    5: [(7, "73eb5888"), (8, "ab94b03"), (7, "e3320542")],
    6: [(9, "1cf525ff"), (11, "966e3212"), (8, "948f5e31")],
    7: [(16, "a95ef610"), (5, "ffd4c6f4"), (7, "24e74bc6")],
    8: [(7, "272908fd"), (8, "21dce56"), (18, "d7fd0fe9")],
    9: [(8, "f88ab942"), (9, "1877f593"), (9, "40271d6d")],
    10: [(8, "12f5b47d"), (9, "694805ba"), (14, "d2f79783")],
}

CODES = {1: 140, 2: 141, 3: 143, 4: 144, 5: 145, 6: 146,
         7: 147, 8: 149, 9: 150, 10: 152}


def normalize(value):
    return " ".join(unicodedata.normalize("NFKC", value).split()).lower()


def fnv32(value):
    result = 2166136261
    encoded = value.encode("utf-16-le")
    for index in range(0, len(encoded), 2):
        result = ((result ^ (encoded[index] | encoded[index + 1] << 8))
                  * 16777619) & 0xFFFFFFFF
    return format(result, "x")


def paragraphs(content):
    if re.search(r"<p(?:\s|>)", content, re.I):
        document = html.fromstring("<div>" + content + "</div>")
        sections = [html.tostring(p, encoding="unicode", method="html")
                    for p in document.xpath("./p")]
    else:
        sections = re.split(r"(?i)(?:<br\s*/?>\s*){2,}", content)
    return [text for section in sections
            if (text := normalize(html.fromstring("<div>" + section + "</div>").text_content()))]


def main():
    total = exact = 0
    with connection() as database, database.cursor() as cursor:
        for test_number, code in CODES.items():
            cursor.execute("SELECT builder_content FROM tests WHERE code=%s", (f"TST-{code:06d}",))
            row = cursor.fetchone()
            if not row:
                print("MISSING_TEST", test_number, code)
                continue
            parts = row[0].get("passages", [])
            for index, (expected_count, expected_hash) in enumerate(SOURCE[test_number]):
                total += 1
                if index >= len(parts):
                    print("MISSING_PASSAGE", test_number, index + 1)
                    continue
                current = paragraphs(parts[index].get("content") or "")
                actual_hash = fnv32("\x1f".join(current))
                if (len(current), actual_hash) == (expected_count, expected_hash):
                    exact += 1
                else:
                    print("DIFF", test_number, index + 1,
                          "source", expected_count, expected_hash,
                          "published", len(current), actual_hash)
    print("EXACT_PASSAGES", exact, "OF", total)


if __name__ == "__main__":
    main()
