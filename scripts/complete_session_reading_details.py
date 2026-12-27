"""Complete Session 1–2 Reading drafts using the linked source passages.

Only the eight AI-imported drafts present in the user's Reading document are
changed. The ninth Reading draft, Riverside Library Garden, is unrelated.
"""
import copy
import difflib
import html
import json
import re
import uuid
from datetime import datetime
from pathlib import Path

from psycopg2.extras import Json

from repair_five_listening_drafts import connection


ROOT = Path(__file__).resolve().parents[1]
TITLES = {
    "A Brief History of Humans and Food",
    "A Survivor’s Story",
    "Ahead of Its Time",
    "Carnivorous plant",
    "Fishbourne Roman Palace",
    "The history of the guitar",
    "The Impact of the Potato",
    "The Tuatara of New Zealand",
}

HUMANS = [
    ("FALSE", "Darwin xếp nấu chín sau ngôn ngữ, nên không xem đây là phát triển quan trọng nhất.", "The 19th-century scientist Charles Darwin thought that cooking, after language, was the greatest discovery made by man."),
    ("TRUE", "Nhiệt khi nấu phá hủy một số chất độc mà thực vật tạo ra để tự vệ.", "Cooking can turn plants that are inedible into edible food by destroying toxic chemicals"),
    ("TRUE", "Thức ăn chín làm tỉ lệ năng lượng thu được so với năng lượng cơ thể bỏ ra cao hơn.", "the ratio of energy gained to energy expended by the body is greater when food is cooked."),
    ("NOT_GIVEN", "Bài chỉ kể Birdseye quan sát cách đông lạnh khi đi câu cá cùng người Inuit; không nói ông từng làm trong ngành thực phẩm ở Úc.", None),
    ("FALSE", "Việc đông lạnh nhanh tạo tinh thể đá nhỏ hơn là điều Birdseye không ngờ tới, trái với nhận định rằng chuyến đi xác nhận suy đoán cũ.", "This was something he had not expected."),
    ("populations", "Nông nghiệp thúc đẩy tạo công cụ mới và dân số tăng; chỗ trống sau 'larger' cần danh từ số nhiều populations.", "populations increased in size."),
    ("records", "Chữ viết giúp người dân lưu hồ sơ về mùa màng và thuế, nên điền records.", "allowed people to maintain records of the harvest and taxes."),
    ("salt", "Các cách bảo quản đầu tiên gồm hun khói, làm khô, thêm axit hoặc thêm muối; chỗ trống là salt.", "adding acid by fermentation or adding salt."),
    ("glass", "Appert đóng thực phẩm trong chai làm bằng thủy tinh, nên điền glass.", "bottles fabricated from glass"),
    ("texture", "Thực phẩm được bảo quản theo cách của Appert giữ hương vị và kết cấu gần như món mới nấu; điền texture.", "the flavour of the food as well as the texture were similar to the freshly cooked product."),
    ("light", "Durand làm hộp đựng nhẹ và khó bị hư hại. Câu hỏi đã cho sẵn ý 'hard to break', vì vậy từ còn thiếu là light.", "the first ones which were light and resistant to damage."),
    ("chisel", "Trước khi có dụng cụ mở hộp, người ta dùng đục và búa; điền chisel.", "cans were opened with a chisel"),
    ("meat", "Một hộp chứa thịt từ năm 1824 vẫn còn tốt khi được mở vào năm 1939; điền meat.", "one can which contained meat dating from 1824 was opened in 1939"),
]

HUMANS_PROMPTS = {
    6: "The development of equipment and larger 6. __________",
    7: "The ability to keep 7. __________ as writing developed",
    8: "Early methods of food preservation included smoking, drying and combining food with acid or 8. __________",
    9: "Nicholas Appert put food into containers made of 9. __________",
    10: "Appert’s method resulted in preserved food that had the same taste and 10. __________ as fresh food.",
    11: "Peter Durand introduced cans which had the advantage of being 11. __________ and hard to break.",
    12: "In 1855, the metal can opener replaced the 12. __________ which had been used with a hammer to open cans.",
    13: "Some food was still found to be edible after more than a hundred years, e.g. an old can of 13. __________",
}

POTATO = [
    ("FALSE", "Người Tây Ban Nha dùng nhầm từ batata để gọi khoai tây; chuño là tên món khoai tây phơi khô của người Inca.", "Early Spanish chroniclers who misused the Indian word batata (sweet potato) as the name for the potato"),
    ("FALSE", "Đoàn chinh phục đến Peru để tìm vàng và sau đó mới bắt gặp khoai tây.", "arrived in Peru in 1532 in search of gold"),
    ("NOT_GIVEN", "Đoạn nói họ dùng khoai tây làm khẩu phần nhưng không nêu họ tin gì về thành phần dinh dưỡng so với rau khác.", None),
    ("TRUE", "Ngay cả nông dân cũng từ chối ăn cây có củ xấu xí, méo mó.", "Even peasants refused to eat a plant that produced ugly, misshapen tubers"),
    ("TRUE", "Khoai tây chỉ thành lương thực chính ở Anh khi chính phủ khuyến khích trồng trong thời kỳ thiếu thực phẩm do các cuộc chiến.", "Potatoes did not become a staple until, during the food shortages associated with the Revolutionary Wars"),
    ("flower", "Louis XVI cài một bông hoa khoai tây lên khuy áo; điền flower.", "Louis XVI began to sport a potato flower in his buttonhole"),
    ("prejudice", "Frederick phải vượt qua định kiến của dân chúng đối với loại cây này; điền prejudice.", "overcoming the people’s prejudice against the plant"),
    ("reverse", "Ông dùng tâm lý học ngược khi canh gác ruộng khoai để dân muốn lấy trộm về trồng; điền reverse.", "Frederick used a bit of reverse psychology"),
    ("meat", "Trước năm 1800, khẩu phần của người Anh chủ yếu là thịt, thêm bánh mì, bơ và pho mát; điền meat.", "the English diet had consisted primarily of meat, supplemented by bread, butter, and cheese"),
    ("crops", "Đoạn bài nêu các giống khoai tây năng suất cao là cách xử lý vấn đề lương thực; điền crops.", "easily prepared potato crops"),
    ("soil", "Đất và khí hậu Ireland phù hợp với khoai tây; điền soil.", "well suited to the Irish soil and climate"),
    ("cultivation", "Việc trồng khoai tây gắn với sự tăng gấp đôi dân số Ireland giai đoạn 1780–1841; điền cultivation.", "cultivation of the potato"),
    ("investment", "Nông dân nghèo có thể tạo ra nhiều lương thực mà hầu như không cần đầu tư hay lao động nặng; điền investment.", "scarcely any investment or hard labour"),
]


def plain(markup):
    # Reading editor offsets are based on the visible passage, not HTML tags.
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", markup))).strip()


def all_questions(builder):
    return [q for passage in builder["passages"] for group in passage["questionGroups"] for q in group["questions"]]


def set_evidence(question, passage, quote):
    if quote is None:
        question["evidenceSpans"] = [{
            "id": str(uuid.uuid4()), "mode": "NO_DIRECT_EVIDENCE",
            "label": "Không có thông tin trực tiếp trong bài đọc", "quote": "",
        }]
        question.pop("passageSpan", None)
        return
    text = plain(passage)
    assert quote in text, (question["number"], quote)
    start = text.index(quote)
    span = {
        "id": str(uuid.uuid4()), "start": start, "end": start + len(quote),
        "quote": quote, "mode": "DIRECT_QUOTE", "label": "Dẫn chứng trong bài đọc",
    }
    question["evidenceSpans"] = [span]
    question["passageSpan"] = {"start": span["start"], "end": span["end"], "quote": quote}


def repair_old_evidence(question, passage):
    if question.get("correctAnswers") == ["NOT_GIVEN"]:
        set_evidence(question, passage, None)
        return "no_direct"
    spans = question.get("evidenceSpans") or []
    if not spans:
        return "none"
    text = plain(passage)
    old = spans[0].get("quote", "")
    if old in text and old:
        quote = old
    else:
        match = difflib.SequenceMatcher(None, old, text, autojunk=False).find_longest_match(0, len(old), 0, len(text))
        if match.size < 35:
            return "unresolved"
        quote = text[match.b:match.b + match.size].strip(" .,…")
        assert quote and quote in text
    set_evidence(question, passage, quote)
    return "repaired" if quote != old else "rebased"


def update_humans(builder):
    doc = (ROOT / "data/source-reading-docs/session-2.md").read_text(encoding="utf-8")
    segment = doc.split("# [\\[VOL 3\\] IELTS Reading Test 10", 1)[1].split("## **Questions 1–5", 1)[0]
    lines = [line.removeprefix("# ").replace("\\.", ".").replace("\\-", "-").strip()
             for line in segment.splitlines() if line.strip().startswith("# ")]
    assert len(lines) == 7, len(lines)
    passage = "".join(f"<p>{html.escape(line)}</p>" for line in lines)
    builder["passages"][0]["content"] = passage
    builder["passages"][0]["questionGroups"][1]["gapFillTemplate"] = (
        "THE DEVELOPMENT OF AGRICULTURE AND FOOD PRESERVATION\n"
        "The changes agriculture brought about were:\n"
        "The development of equipment and larger [[1]]\n"
        "The ability to keep [[2]] as writing developed\n"
        "The setting up of organised government\n"
        "Food preservation\n"
        "Early methods of food preservation included smoking, drying and combining food with acid or [[3]].\n"
        "Canning\n"
        "Nicholas Appert put food into containers made of [[4]].\n"
        "Appert’s method resulted in preserved food that had the same taste and [[5]] as fresh food.\n"
        "Peter Durand introduced cans which had the advantage of being [[6]] and hard to break.\n"
        "In 1855, the metal can opener replaced the [[7]] which had been used with a hammer to open cans.\n"
        "Some food was still found to be edible after more than a hundred years, e.g. an old can of [[8]]."
    )
    questions = all_questions(builder)
    assert len(questions) == len(HUMANS)
    for q, (answer, explanation, quote) in zip(questions, HUMANS):
        q["correctAnswers"] = [answer]
        q["explanation"] = explanation
        if q["number"] in HUMANS_PROMPTS:
            q["prompt"] = HUMANS_PROMPTS[q["number"]]
        set_evidence(q, passage, quote)


def update_potato(builder):
    passage = builder["passages"][0]["content"]
    questions = all_questions(builder)
    assert len(questions) == len(POTATO)
    for q, (answer, explanation, quote) in zip(questions, POTATO):
        assert q["correctAnswers"] == [answer], (q["number"], answer)
        q["explanation"] = explanation
        set_evidence(q, passage, quote)


def main():
    with connection() as db:
        with db.cursor() as cur:
            cur.execute("""select id,title,builder_content from public.tests
                where title=any(%s) and status='DRAFT' and builder_content ? 'aiImportMetadata'
                for update""", (list(TITLES),))
            rows = {title: (test_id, builder) for test_id, title, builder in cur.fetchall()}
            assert set(rows) == TITLES, TITLES - set(rows)
            backup = ROOT / "data" / f"session-reading-details-backup-{datetime.now():%Y%m%d-%H%M%S}.json"
            backup.write_text(json.dumps({title: b for title, (_, b) in rows.items()}, ensure_ascii=False, indent=2), encoding="utf-8")
            totals = {}
            for title, (test_id, original) in rows.items():
                builder = copy.deepcopy(original)
                if title == "A Brief History of Humans and Food":
                    update_humans(builder)
                elif title == "The Impact of the Potato":
                    update_potato(builder)
                else:
                    passage = builder["passages"][0]["content"]
                    outcomes = [repair_old_evidence(q, passage) for q in all_questions(builder)]
                    totals[title] = {x: outcomes.count(x) for x in set(outcomes)}
                cur.execute("update public.tests set builder_content=%s,updated_at=now() where id=%s", (Json(builder), test_id))
                print("Updated Reading:", title)
            print("Evidence outcomes:", json.dumps(totals, ensure_ascii=False))
            print("Backup:", backup)


if __name__ == "__main__":
    main()
