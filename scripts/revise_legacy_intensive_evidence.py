"""Add transcript-backed evidence to older Intensive Listening tests.

Quotes are extracted from the published transcript and checked against its text
before a versioned revision is published. Existing published versions stay intact.
"""

import argparse
import html
import json
import re
import time

import requests
from rapidfuzz import fuzz

from author_intensive_lr_with_gemini import env_value
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
CODES = (
    "TST-000167", "TST-000170", "TST-000171", "TST-000172", "TST-000173",
    "TST-000174", "TST-000175", "TST-000176", "TST-000177", "TST-000178",
    "TST-000179", "TST-000180", "TST-000181", "TST-000182", "TST-000183",
    "TST-000184",
)


def transcript_text(builder):
    raw = html.unescape(re.sub(r"<[^>]+>", " ", builder["parts"][0].get("transcriptHtml", "")))
    # The source transcript inserts Vietnamese glosses inside English sentences.
    # Keep the spoken English for learner-facing evidence quotes.
    english = re.sub(r"\([^)]*[\u0080-\uffff][^)]*\)", "", raw)
    return re.sub(r"\s+", " ", english).strip()


def questions_for_prompt(builder):
    result = []
    for group in builder["parts"][0]["questionGroups"]:
        for question in group["questions"]:
            answers = []
            for answer in question["correctAnswers"]:
                options = question.get("options", []) + group.get("sharedOptions", [])
                option = next((item for item in options if item.get("id") == answer), None)
                answers.append((option.get("label") or option.get("code") or option.get("text")) if option else answer)
            result.append({"number": question["number"], "question": question["prompt"],
                           "answer": answers, "explanation": question["explanation"][:350]})
    return result


def generate_quotes(builder):
    transcript = transcript_text(builder)
    prompt = ("For every question, copy one short, contiguous English quote from the transcript "
              "that directly supports its answer. For a map question copy the relevant landmark "
              "or direction. Preserve exact wording and punctuation; do not paraphrase. "
              "Return one JSON object mapping the given question numbers (as strings) to quotes. "
              "Use an empty string if the transcript cannot support the answer.\n"
              "TRANSCRIPT:\n" + transcript + "\nQUESTIONS:\n" +
              json.dumps(questions_for_prompt(builder), ensure_ascii=False))
    base = env_value("GEMINI_BASE_URL") or "https://generativelanguage.googleapis.com/v1beta"
    url = base + "/models/gemini-2.5-flash:generateContent"
    body = {"contents": [{"parts": [{"text": prompt}]}],
            "generationConfig": {"responseMimeType": "application/json", "temperature": 0,
                                 "maxOutputTokens": 3500}}
    for attempt in range(4):
        response = requests.post(url, headers={"x-goog-api-key": env_value("GEMINI_API_KEY")},
                                 json=body, timeout=120)
        if response.ok:
            break
        if response.status_code not in (429, 500, 502, 503, 504) or attempt == 3:
            response.raise_for_status()
        time.sleep(2 * (attempt + 1))
    payload = response.json()
    raw = "".join(part.get("text", "") for candidate in payload["candidates"]
                  for part in candidate["content"]["parts"])
    return json.loads(raw), transcript


def align_quote(transcript, proposed):
    if proposed in transcript:
        return proposed, 100.0
    alignment = fuzz.partial_ratio_alignment(proposed, transcript)
    quote = transcript[alignment.dest_start:alignment.dest_end].strip()
    return quote, alignment.score


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--code", choices=CODES)
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select id::text,code,builder_content from tests
                          where code=any(%s) and status='PUBLISHED' order by code""",
                       ([args.code] if args.code else list(CODES),))
        rows = cursor.fetchall()
    session = authorized_session("phong20040610a4@gmail.com") if args.apply else None
    for test_id, code, builder in rows:
        generated, transcript = generate_quotes(builder)
        if code == "TST-000184":
            generated["4"] = "moving your career forward in the long run"
        expected = {str(question["number"]) for group in builder["parts"][0]["questionGroups"]
                    for question in group["questions"]}
        if set(generated) != expected:
            source_to_local = {
                str(question["sourceQuestionNo"]): str(question["number"])
                for group in builder["parts"][0]["questionGroups"]
                for question in group["questions"] if question.get("sourceQuestionNo")
            }
            if set(generated) == set(source_to_local):
                generated = {source_to_local[number]: quote for number, quote in generated.items()}
            elif all(number.isdigit() for number in generated):
                source_numbers = sorted(map(int, generated))
                if source_numbers == list(range(source_numbers[0], source_numbers[0] + len(expected))):
                    generated = {
                        str(int(number) - source_numbers[0] + 1): quote
                        for number, quote in generated.items()
                    }
        if set(generated) != expected:
            raise RuntimeError(f"{code}: evidence keys {set(generated)} != {expected}")
        if code == "TST-000178":
            generated["4"] = "they can watch the baby deer."
        if code == "TST-000183":
            generated["7"] = "We also have a games room with dartboards"
        aligned = {}
        for number in sorted(expected, key=int):
            proposed = generated[number]
            if not isinstance(proposed, str) or not proposed:
                raise RuntimeError(f"{code} q{number}: empty evidence")
            quote, score = align_quote(transcript, proposed)
            if score < 90 or len(quote) < 12:
                raise RuntimeError(f"{code} q{number}: weak transcript match {score:.1f}: {proposed!r}")
            aligned[number] = quote
            print(code, number, f"match={score:.1f}", repr(quote[:125]), flush=True)
        if not args.apply:
            continue
        endpoint = f"{API}/{test_id}"
        detail = session.get(endpoint, timeout=45).json()
        if detail["status"] != "PUBLISHED" or detail["code"] != code:
            raise RuntimeError(f"{code}: concurrent edit")
        response = session.post(endpoint + "/revisions", json={"draftRevision": detail["draftRevision"]}, timeout=45)
        response.raise_for_status()
        detail = session.get(endpoint, timeout=45).json()
        for group in detail["builderContent"]["parts"][0]["questionGroups"]:
            group["questionEvidenceQuotes"] = {str(q["number"]): aligned[str(q["number"])]
                                               for q in group["questions"]}
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes", "version",
                    "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        response = session.put(endpoint, json=payload, timeout=60)
        response.raise_for_status()
        detail = response.json()
        validation = session.get(endpoint + "/validation", timeout=45).json()
        if not validation["publishable"]:
            raise RuntimeError(f"{code}: validation failed {validation['issues']}")
        response = session.patch(endpoint + "/status",
                                 json={"status": "PUBLISHED", "draftRevision": detail["draftRevision"]},
                                 timeout=60)
        response.raise_for_status()
        print("PUBLISHED", code, flush=True)


if __name__ == "__main__":
    main()
