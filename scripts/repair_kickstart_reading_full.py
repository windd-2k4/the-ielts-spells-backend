"""Restore the missing two sections (questions 7–17) of Kickstart Reading.

The source is the user's FULL TEST Google Doc, saved at
data/kickstart-full-test-source.txt. Dry-run by default; --apply publishes.
"""

import argparse
import copy
import html
import re
import uuid
from pathlib import Path

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000201"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
SOURCE = Path(__file__).resolve().parents[1] / "data/kickstart-full-test-source.txt"
SENTENCES = [
    (7, "Experts are unsure if cloud seeding is _____ or not.", "effective",
     "It is hard to tell how effective cloud seeding actually is", "Chuyên gia chưa chắc kỹ thuật tạo mưa có hiệu quả; từ cần điền là effective."),
    (8, "At the moment, there are over _____ where projects are being carried out to modify the weather.", "40 countries",
     "more than 40 countries", "Bài nêu các dự án điều chỉnh thời tiết đang diễn ra ở hơn 40 quốc gia."),
    (9, "Thanks to modern _____, it is now possible to get better results when clouds are monitored.", "technology",
     "Weather-monitoring technology is so good nowadays", "Khả năng theo dõi mây được cải thiện nhờ technology."),
    (10, "The Desert Research Institute project will finish in a couple of _____", "years",
     "there are still two years of the six-year project left to go", "Dự án còn hai năm, nên chỗ trống là years."),
    (11, "The CMA gets the equipment they need from the _____", "army",
     "use army rockets to fire silver-iodide particles", "CMA sử dụng tên lửa quân đội; đáp án là army."),
    (12, "A large number of _____ benefited from cloud seeding carried out by the CMA.", "farmers",
     "prevented thousands of farmers from losing their crops", "Hàng nghìn nông dân tránh được mất mùa; đáp án là farmers."),
]
MULTIPLE = [
    (13, "People went to Gimbels to buy a ballpoint pen because",
     ["they couldn’t get them anywhere else.", "they had been told how good the pens were.",
      "they had never seen a ballpoint pen before.", "they thought the price was good."], "B",
     "The advertisement described the pen as “fantastic” and “miraculous”.",
     "Quảng cáo giới thiệu chiếc bút là tuyệt vời và kỳ diệu; người mua đã được nghe về chất lượng của nó."),
    (14, "Why were early ballpoint pens not produced commercially?",
     ["Nobody wanted to buy one", "It cost too much to produce them.", "They used too much ink.",
      "They didn’t work properly."], "D",
     "The main problem was with the ink.",
     "Mực quá loãng thì chảy ra, quá đặc thì không ra; những mẫu đầu tiên không hoạt động tốt."),
    (15, "Why was Ladislas Biro’s pen better than earlier models?",
     ["It didn’t need to be filled with ink as often.", "It was designed by a chemist.",
      "The ink stayed in the pen until it was needed.", "It was easier to use."], "C",
     "he produced a ballpoint pen that didn’t leak when the pen wasn’t being used.",
     "Bút của Biro không rò mực khi không sử dụng."),
    (16, "Biro’s first commercially-produced pen",
     ["was produced in a factory owned by the Argentinian president.",
      "only worked if used in a certain way.", "was a major success.", "went on sale in 1944."], "B",
     "the pen needed to be held in a vertical position for the ink to come out.",
     "Mẫu bút đầu tiên chỉ viết được khi cầm thẳng đứng."),
    (17, "Patrick Frawley’s pen",
     ["was a better version of an earlier model.", "took time to become successful.",
      "was the USA’s first commercially successful ballpoint pen.", "was only successful in the USA."], "A",
     "Another American, Patrick Frawley, improved the design",
     "Frawley cải tiến thiết kế đã có, nên bút của ông là một phiên bản tốt hơn."),
]


def stable(kind, n):
    return f"{kind}-{uuid.uuid5(uuid.NAMESPACE_URL, f'{CODE}:{kind}:{n}')}"


def passage_html(source):
    blocks = [re.sub(r"\s+", " ", x).strip() for x in re.split(r"\n\s*\n|\x0b+", source)]
    return "".join(f"<p>{html.escape(block)}</p>" for block in blocks if block)


def passage_plain(markup):
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", markup))).strip()


def evidence(quote, content, n):
    plain = passage_plain(content)
    start = plain.find(quote)
    assert start >= 0, (n, quote)
    end = start + len(quote)
    return ({"start": start, "end": end, "quote": quote}, [{
        "id": stable("evidence", n), "mode": "DIRECT_QUOTE",
        "label": "Dẫn chứng trong bài đọc", "quote": quote, "start": start, "end": end,
    }])


def base_question(n, type_format, prompt, answer, quote, explanation, content, options=None):
    span, spans = evidence(quote, content, n)
    return {
        "id": stable("question", n), "number": n, "prompt": prompt,
        "options": options or [], "hasError": False, "isComplete": True,
        "typeFormat": type_format, "explanation": explanation,
        "passageSpan": span, "evidenceQuote": quote, "evidenceSpans": spans,
        "correctAnswers": [answer], "reasoningSteps": [], "acceptableAnswers": [],
    }


def base_group(type_format, first, last, title, instructions, questions, template=None):
    group = {
        "id": stable("group", first), "title": title, "titleMode": "AUTO",
        "typeFormat": type_format, "isCollapsed": False, "answerSource": "PASSAGE",
        "instructions": instructions, "startQuestionNo": first, "endQuestionNo": last,
        "gapFillLayout": "PARAGRAPH", "sharedOptions": [], "wordLimitRule": "",
        "allowOptionReused": False, "questions": questions,
    }
    if template is not None:
        group["gapFillTemplate"] = template
        group["wordLimitRule"] = "NO MORE THAN ONE WORD AND/OR A NUMBER"
    return group


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    source = SOURCE.read_text(encoding="utf-8")
    section2 = source.split("SECTION 2\n", 1)[1].split("Questions 7-12", 1)[0].strip()
    section3 = source.split("The ballpoint pen\n", 1)[1].split("13. People went", 1)[0].strip()
    section3 = "The ballpoint pen\n\n" + section3
    assert "Gang Liu" in section2 and "rain rage" in section2
    assert "Gimbels" in section3 and "Papermate" in section3
    content2 = passage_html(section2)
    content3 = passage_html(section3)
    sentence_questions = [base_question(n, "SENTENCE_COMPLETION", prompt, answer, quote, explanation, content2)
                          for n, prompt, answer, quote, explanation in SENTENCES]
    template = "\n".join(prompt.replace("_____", f"[[{i}]]")
                         for i, (_, prompt, *_rest) in enumerate(SENTENCES, 1))
    assert re.findall(r"\[\[(\d+)\]\]", template) == [str(i) for i in range(1, 7)]
    group2 = base_group("SENTENCE_COMPLETION", 7, 12, "Questions 7–12",
                        "Complete the sentences. Write NO MORE THAN ONE WORD AND/OR A NUMBER from the passage.",
                        sentence_questions, template)
    multiple_questions = []
    for n, prompt, texts, label, quote, explanation in MULTIPLE:
        options = [{"id": stable("option", f"{n}:{letter}"), "label": letter, "text": text}
                   for letter, text in zip("ABCD", texts)]
        answer = next(o["id"] for o in options if o["label"] == label)
        multiple_questions.append(base_question(n, "MULTIPLE_CHOICE", prompt, answer, quote,
                                                explanation, content3, options))
    group3 = base_group("MULTIPLE_CHOICE", 13, 17, "Questions 13–17",
                        "Choose the correct answer, A, B, C or D.", multiple_questions)
    with connection() as db, db.cursor() as cursor:
        cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (CODE,))
        test_id = cursor.fetchone()[0]
    endpoint = f"{API}/{test_id}"
    session = authorized_session("phong20040610a4@gmail.com")
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    assert len(builder["passages"]) == 1 and builder["expectedQuestions"] == 17
    assert len(builder["passages"][0]["questionGroups"][0]["questions"]) == 6
    builder["passages"].append({"id": stable("passage", 2), "passageNo": 2,
                                "title": "The rain makers", "content": content2,
                                "questionGroups": [group2]})
    builder["passages"].append({"id": stable("passage", 3), "passageNo": 3,
                                "title": "The ballpoint pen", "content": content3,
                                "questionGroups": [group3]})
    assert sum(len(g["questions"]) for p in builder["passages"] for g in p["questionGroups"]) == 17
    if not args.apply:
        print("READY", CODE, "17 questions, 3 passages")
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
    assert len(published["passages"]) == 3
    assert [q["number"] for p in published["passages"] for g in p["questionGroups"]
            for q in g["questions"]] == list(range(1, 18))
    print("PUBLISHED", CODE, "17 questions verified")


if __name__ == "__main__":
    main()
