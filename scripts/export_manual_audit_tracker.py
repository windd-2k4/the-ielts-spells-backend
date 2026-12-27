"""Export a conservative, source-linked tracker for editorial review of published tests."""

import csv
from pathlib import Path

from import_intensive_lr_docs import DOCS, source_tabs, stable_id
from repair_five_listening_drafts import connection


OUTPUT = Path("D:/KLTN/deliverables/doi-chieu-thu-cong-186-de-2026-12-24.csv")
VOL_READING_HISTORIES = {
    140: (1, 2972036), 141: (2, 2972142), 143: (3, 2972448),
    144: (4, 2972716), 145: (5, 2988619), 146: (6, 3029883),
    147: (7, 2974211), 149: (8, 2975723), 150: (9, 2985978),
    152: (10, 2974952),
}
VOL_LISTENING_HISTORIES = {
    142: (1, 3079114), 148: (2, 2974401), 151: (3, 2974986),
    153: (4, 2974996), 154: (5, 2975007), 155: (6, 2975023),
    156: (7, 2975024), 157: (8, 2988157), 158: (9, 2998383),
    159: (10, 3002449),
}
OTHER_SOURCES = {
    **{f"TST-{n:06d}": ("Listening Session 1–2", "Google Doc 19JyaqKVzMf8FkJ52xYXehofOZi3Kzcnu6OHUmIY7NxI")
       for n in range(167, 185) if n not in (168, 169)},
    **{f"TST-{n:06d}": ("Reading Session 1–2", "data/source-reading-docs/session-1.md hoặc session-2.md")
       for n in (168, 169, 194, 195, 196, 197, 198, 199)},
    "TST-000161": ("FINAL TEST - FOUNDATION Reading", "Google Doc 15hEoS9t4Dx_I_DeTTOwP5b2hVXrS4Evh7BhNl-W3lAA"),
    "TST-000162": ("FINAL TEST - FOUNDATION Listening", "Google Doc 1f2mvycYydggBeBrAhVcpnVAmA9H5BcplkRCo9ZlEqeo"),
    "TST-000200": ("FINAL TEST - Kickstart", "Google Doc 1cEz7mV2feKCTm3aVJm5Y04Cak5fGydDdiFRrC23wRbU"),
    "TST-000201": ("FINAL TEST - Kickstart", "Google Doc 1cEz7mV2feKCTm3aVJm5Y04Cak5fGydDdiFRrC23wRbU"),
    **{f"TST-{code:06d}": (f"REAL IELTS Reading Vol.10 Test {number}",
       f"https://realieltsexams.com/lich-su-lam-bai/?history={history}")
       for code, (number, history) in VOL_READING_HISTORIES.items()},
    **{f"TST-{code:06d}": (f"REAL IELTS Listening Vol.10 Test {number}",
       f"https://realieltsexams.com/lich-su-lam-bai/?history={history}")
       for code, (number, history) in VOL_LISTENING_HISTORIES.items()},
}
HEADING_REVIEWED = {
    "TST-000202", "TST-000203", "TST-000204", "TST-000205", "TST-000206",
    "TST-000207", "TST-000208", "TST-000209", "TST-000310", "TST-000326",
    "TST-000328", "TST-000331", "TST-000337",
}
PASSAGE_EXACT_EXCEPTIONS = {
    "TST-000203", "TST-000204", "TST-000205", "TST-000208",
    "TST-000219", "TST-000223", "TST-000310",
}
VOL_READING_VARIANTS = {
    "TST-000140": "2/3 passage khớp từng đoạn; passage 3 khác dấu câu ở một đoạn",
    "TST-000141": "2/3 passage khớp từng đoạn; passage 3 khác số thứ tự đoạn và dòng Example trong vùng câu hỏi nguồn",
    "TST-000149": "2/3 passage khớp từng đoạn; passage 3 khác khoảng trắng tại 'solutionsExperience' ở nguồn",
}
OTHER_QUESTION_REVIEW = {
    "TST-000202", "TST-000203", "TST-000204", "TST-000205",
    "TST-000206", "TST-000207", "TST-000208", "TST-000209",
}


def main():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select t.id::text,t.code,t.title,t.primary_skill,v.builder_content
            from tests t join test_versions v on v.id=t.current_published_version_id
            where t.status='PUBLISHED' and t.primary_skill in ('READING','LISTENING')
            order by t.code""")
        rows = cursor.fetchall()
    assert len(rows) == 186, len(rows)
    sources = {
        str(stable_id("test", DOCS[tab["doc"]], tab["id"])): tab
        for tab in source_tabs()
    }
    assert len(set(sources) & {r[0] for r in rows}) == 138
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with OUTPUT.open("w", newline="", encoding="utf-8-sig") as stream:
        writer = csv.writer(stream)
        writer.writerow([
            "Mã đề", "Tên đề", "Kỹ năng", "Số câu", "Tài liệu nguồn", "Tab nguồn",
            "Passage đối chiếu", "Lựa chọn Headings", "Các câu hỏi khác",
            "Đáp án và lời giải đối chiếu thủ công", "Audio nghe và khớp nội dung",
            "Luồng làm bài kiểm thủ công", "Trạng thái tổng",
        ])
        for test_id, code, title, skill, builder in rows:
            tab = sources.get(test_id)
            groups = [g for unit in builder.get("passages", []) + builder.get("parts", [])
                      for g in unit.get("questionGroups", [])]
            questions = sum(len(g["questions"]) for g in groups)
            heading_reviewed = code in HEADING_REVIEWED
            passage = (
                "Khớp văn bản trích xuất; cần đọc ảnh lần cuối"
                if skill == "READING" and tab and code not in PASSAGE_EXACT_EXCEPTIONS
                else VOL_READING_VARIANTS.get(code, "3/3 passage khớp từng đoạn theo văn bản trích xuất; cần đọc ảnh lần cuối")
                if code in {f"TST-{n:06d}" for n in VOL_READING_HISTORIES}
                else "Chưa đối chiếu đủ từng dòng"
            )
            headings = (
                "Đã đối chiếu ảnh nguồn" if heading_reviewed
                else "Không có dạng này" if not any(g["typeFormat"] == "MATCHING_HEADINGS" for g in groups)
                else "Chưa đối chiếu ảnh nguồn"
            )
            other_source = OTHER_SOURCES.get(code)
            writer.writerow([
                code, title, skill, questions,
                DOCS[tab["doc"]] if tab else other_source[1] if other_source else "Chưa ghép tài liệu gốc",
                tab["title"] if tab else other_source[0] if other_source else "",
                passage, headings,
                "Đã đối chiếu một phần" if code in OTHER_QUESTION_REVIEW else "Chưa đối chiếu từng dòng",
                "40/40 đáp án khớp nguồn; 2 biến thể 3 từ ngoài giới hạn" if code == "TST-000142"
                else "40/40 đáp án khớp trang kết quả nguồn (gồm biến thể chấp nhận)"
                if code in {f"TST-{n:06d}" for n in VOL_READING_HISTORIES}
                | {f"TST-{n:06d}" for n in VOL_LISTENING_HISTORIES}
                else "Chưa đối chiếu toàn bộ từng câu",
                "4 Part nguồn khớp vân tay audio full, đúng thứ tự; chưa nghe từng câu"
                if code == "TST-000153"
                else "4 Part đã nhập khớp audio full; Part 2 tên nguồn khác và chưa kiểm được file nguồn"
                if code == "TST-000159"
                else "Đã khớp cấu trúc 4 Section; chưa kiểm âm toàn bộ bản phát"
                if code in {f"TST-{n:06d}" for n in VOL_LISTENING_HISTORIES}
                else "Chưa kiểm âm toàn bộ" if skill == "LISTENING" else "Không áp dụng",
                "Chưa kiểm thủ công toàn bộ",
                "Đang rà soát; chưa chứng nhận đủ",
            ])
    print(OUTPUT, "rows", len(rows))


if __name__ == "__main__":
    main()
