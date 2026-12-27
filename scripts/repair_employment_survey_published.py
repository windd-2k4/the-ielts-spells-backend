"""Restore the source questions and answer alignment for TST-000260.

Dry run by default. --apply publishes a new version; existing attempts remain pinned.
"""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000260"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
TEMPLATE = """# Overview
- interviews from which subject: [[1]]
- two research methods: email questionnaires and [[2]]

# Findings
- 32% of students tended to acquire another [[3]]
- only 4% were unemployed
- most of the students work in the [[4]] sector
- majority are happy with: [[5]]

# Feedback
Useful skills learned in college:
- working as a [[6]] member
- personal organization
- [[7]] ability

Useless skills:
- [[8]] (lack of training)
- advice on [[9]] (unnecessary)
- advice on finding a [[10]] (not enough)"""
ANSWERS = {
    4: ("most of the students work in the ___ sector", "public", ["public"],
        "Hơn một nửa số người đã đi làm thuộc khu vực công, nên chỗ trống trước 'sector' là 'public'.",
        "More than half of them were in the public sector"),
    5: ("majority are happy with: ___", "salary", ["salary"],
        "Người tham gia khảo sát nhìn chung hài lòng với mức lương, nên đáp án là 'salary'.",
        "They were generally satisfied in terms of their salary"),
    6: ("working as a ___ member", "team", ["team"],
        "Người học đánh giá cao khả năng làm việc như thành viên của một nhóm, nên điền 'team'.",
        "They highlighted the fact that they'd developed the ability to work as members of a team."),
    7: ("___ ability", "problem-solving", ["problem-solving", "problem solving"],
        "Bài nghe nhắc đến các cách giải quyết vấn đề; kỹ năng cần điền là 'problem-solving'.",
        "what they'd learned about approaches to problem solving had been very useful"),
    8: ("___ (lack of training)", "presentations", ["presentations"],
        "Phần bị đánh giá thiếu đào tạo là thuyết trình, nên điền 'presentations'.",
        "the thing that was mentioned most often here was presentations"),
    9: ("advice on ___ (unnecessary)", "essay writing", ["essay writing"],
        "Nhiều người cho rằng phần hướng dẫn viết luận không cần thiết, nên điền 'essay writing'.",
        "work on essay writing"),
    10: ("advice on finding a ___ (not enough)", "job", ["job"],
         "Người học muốn được hướng dẫn thêm về cách tìm việc, nên điền 'job'.",
         "more guidance on the best way to go about looking for a job"),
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
        row = cursor.fetchone()
    if not row:
        raise RuntimeError("Published test missing")
    endpoint = f"{API}/{row[0]}"
    session = authorized_session("phong20040610a4@gmail.com")
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    assert builder["format"] == "SECTION_4"
    assert len(builder["parts"]) == 1
    group = builder["parts"][0]["questionGroups"][0]
    assert group["typeFormat"] == "NOTE_COMPLETION"
    questions = group["questions"]
    assert [q["number"] for q in questions] == list(range(1, 11))
    assert questions[3]["correctAnswers"] == ["unemployed"]
    assert [int(x) for x in re.findall(r"\[\[(\d+)\]\]", TEMPLATE)] == list(range(1, 11))
    source = builder["sourceMaterial"]["answerExplanationEvidenceText"]
    assert "- only 4% were unemployed" in source
    assert "- advice on finding a" in source and "job" in source
    group["title"] = "Questions 1–10"
    group["gapFillTitle"] = "EMPLOYMENT SURVEY ON GRADUATES"
    group["gapFillTemplate"] = TEMPLATE
    for number, (prompt, answer, acceptable, explanation, evidence) in ANSWERS.items():
        q = questions[number - 1]
        q["prompt"] = prompt
        q["correctAnswers"] = [answer]
        q["acceptableAnswers"] = acceptable
        q["explanation"] = explanation
        q["evidenceQuote"] = evidence
        group["questionEvidenceQuotes"][str(number)] = evidence
        assert answer.lower() in source.lower() and evidence.lower() in source.lower()
    if not args.apply:
        print("READY", CODE, "answers 4-10 and source layout")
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
    current = published["parts"][0]["questionGroups"][0]
    assert current["gapFillTemplate"] == TEMPLATE
    for number, (_, answer, _, _, _) in ANSWERS.items():
        assert current["questions"][number - 1]["correctAnswers"] == [answer]
    print("PUBLISHED", CODE, "answers and layout verified")


if __name__ == "__main__":
    main()
