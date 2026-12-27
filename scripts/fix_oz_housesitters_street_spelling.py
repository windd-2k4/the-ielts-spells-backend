"""Correct the OZ Housesitters street spelling from the source transcript."""

from fix_intensive_source_gap_templates import API, checked_response
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


with connection() as db, db.cursor() as cursor:
    cursor.execute("select id::text from tests where code='TST-000272' and status='PUBLISHED'")
    test_id = cursor.fetchone()[0]
session = authorized_session("phong20040610a4@gmail.com")
endpoint = f"{API}/{test_id}"
detail = checked_response(session.get(endpoint, timeout=45))
assert detail["code"] == "TST-000272" and detail["status"] == "PUBLISHED"
checked_response(session.post(endpoint + "/revisions",
                              json={"draftRevision": detail["draftRevision"]}, timeout=45))
detail = checked_response(session.get(endpoint, timeout=45))
question = detail["builderContent"]["parts"][0]["questionGroups"][0]["questions"][0]
assert question["correctAnswers"] == ["Grey"]
question["correctAnswers"] = ["Gray"]
question["acceptableAnswers"] = ["Grey"]
question["evidenceQuote"] = "Is that G R E Y or G R A Y? A Y."
question["explanation"] = (
    "Jenny xác nhận cách viết G-R-A-Y khi được hỏi ‘G R E Y or G R A Y?’. "
    "Vì vậy tên đường là Gray Street; Grey cũng được chấp nhận theo đáp án nguồn."
)
payload = {key: detail.get(key) for key in
           ("title", "description", "skill", "testType", "durationMinutes", "version",
            "tags", "draftRevision", "collection")}
payload["builderContent"] = detail["builderContent"]
detail = checked_response(session.put(endpoint, json=payload, timeout=60))
validation = checked_response(session.get(endpoint + "/validation", timeout=45))
assert validation["publishable"], validation["issues"]
checked_response(session.patch(endpoint + "/status",
                               json={"status": "PUBLISHED", "draftRevision": detail["draftRevision"]},
                               timeout=60))
print("PUBLISHED TST-000272 q1 Gray")
