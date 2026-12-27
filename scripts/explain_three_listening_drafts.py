"""Add evidence-based explanations where the source detail pages provide transcript only."""
import copy
import json
from datetime import datetime
from pathlib import Path

from psycopg2.extras import Json

from repair_five_listening_drafts import connection


EXPLANATIONS = {
    "The scholarships offered by the hospitality industry in Scotland": [
        "D và E. Marie nêu điều kiện làm trong ngành ít nhất ba năm và không yêu cầu bằng cấp tối thiểu; chương trình dành cho người đang làm toàn thời gian, không đòi kinh nghiệm quản lý.",
        "D và E. Marie nêu điều kiện làm trong ngành ít nhất ba năm và không yêu cầu bằng cấp tối thiểu; chương trình dành cho người đang làm toàn thời gian, không đòi kinh nghiệm quản lý.",
        "C và D. Khoảng 10% người ở Scotland phụ thuộc vào ngành này để có thu nhập; học bổng giúp duy trì danh tiếng điểm đến chất lượng và trải nghiệm tốt cho khách.",
        "C và D. Khoảng 10% người ở Scotland phụ thuộc vào ngành này để có thu nhập; học bổng giúp duy trì danh tiếng điểm đến chất lượng và trải nghiệm tốt cho khách.",
        "B. Marie cần công việc phù hợp với gia đình trẻ và có thể nghỉ trong kỳ nghỉ học của con; sở thích làm việc với mọi người xuất hiện sau khi cô bắt đầu.",
        "B. Hồ sơ học bổng yêu cầu báo cáo về nơi đang làm việc và đề xuất thay đổi; cô lo sẽ phải thuyết trình nhưng thực tế không phải vậy.",
        "A. Marie tưởng mình sẽ thuộc nhóm trẻ nhất, nhưng ít nhất một nửa người thắng giải trẻ hơn cô.",
        "C. Ở Florida Beach Hotel, cả nhân viên dọn bàn cũng được khuyến khích trò chuyện với khách để tạo dịch vụ cá nhân.",
        "C. Những người cân nhắc đến Scotland chủ yếu chỉ muốn tham quan Edinburgh và St Andrews, tức một số ít địa điểm.",
        "A. Marie sửa mẫu khảo sát và gửi email khi khách đã về nhà để họ có thời gian cho ý kiến chi tiết hơn.",
    ],
    "Sports Information for Parents": [
        "C. Trạm nước nằm phía bên kia đường so với bãi đỗ xe phía bắc, ngay cạnh cột cờ.",
        "H. Đi theo lối mòn từ trường đến chỗ chia ba, rẽ sang nhánh trái hướng tây; điểm băng qua nằm ngay trước Summer Street.",
        "B. Điểm giữa đường nằm ngay bên phải cụm bốn tòa nhà ở mé trái sơ đồ.",
        "F. Đi theo lối mòn cạnh trường rồi rẽ phải lần thứ hai; trạm sơ cứu nằm gần như đối diện chảo vệ tinh.",
        "G. Khu nghỉ nằm gần bãi đỗ xe phía nam nhất, sát con đường.",
        "D. Từ trường đi tiếp theo lối mòn, để cột cờ bên trái và chảo vệ tinh bên phải; điểm quay phim nằm trước hàng cây.",
    ],
    "Information Day: Training courses for workers in the hospitality industry": [
        "C. John nói điều ông luôn thích nhất là sự đa dạng đáng kinh ngạc của những đồng nghiệp đã làm cùng.",
        "A. Phụ bếp đến làm đầu tiên và về cuối cùng; người ứng tuyển cần cân nhắc có đáp ứng được thời gian làm việc dài hay không.",
        "A. John cho rằng vai trò của người khuân vác quan trọng hơn nhiều người nghĩ, vì họ tạo ấn tượng đầu tiên cho khách.",
        "C. Kinh nghiệm lễ tân ghi trên CV là cách tốt để phát triển nghề nghiệp về lâu dài.",
        "B. Kỹ năng phỏng vấn có thể được cải thiện bằng một ít hướng dẫn và tập dượt; John không nói nó chỉ quan trọng trong ngành này.",
        "J. Từ hội trường rẽ phải, đi đến văn phòng; lớp Restaurant Service nằm ngay cạnh văn phòng.",
        "C. Băng qua quảng trường đến khối hai phòng học và chọn phòng bên trái.",
        "B. Tìm dãy phòng dài ở phía bắc khuôn viên; buổi học này ở phòng ngoài cùng phía đông.",
        "E. Đi qua văn phòng rồi hướng bắc giữa hai dãy phòng; phòng Receptionists đối diện phòng sơ cứu ở bên trái.",
        "F. Buổi Interview Skills ở phòng học lớn đơn lẻ phía tây quảng trường.",
    ],
}


def main():
    with connection() as db:
        with db.cursor() as cur:
            cur.execute("select id,title,builder_content from public.tests where title=any(%s) and status='DRAFT' for update", (list(EXPLANATIONS),))
            rows = {title: (test_id, builder) for test_id, title, builder in cur.fetchall()}
            assert set(rows) == set(EXPLANATIONS)
            backup = Path("data") / f"three-listening-explanations-backup-{datetime.now():%Y%m%d-%H%M%S}.json"
            backup.write_text(json.dumps({title: b for title, (_, b) in rows.items()}, ensure_ascii=False, indent=2), encoding="utf-8")
            for title, explanations in EXPLANATIONS.items():
                test_id, builder = rows[title]
                builder = copy.deepcopy(builder)
                questions = [q for part in builder["parts"] for group in part["questionGroups"] for q in group["questions"]]
                assert len(questions) == len(explanations), title
                for q, explanation in zip(questions, explanations):
                    q["explanation"] = explanation
                cur.execute("update public.tests set builder_content=%s,updated_at=now() where id=%s", (Json(builder), test_id))
                print("Explained: " + title)
            print("Backup: " + str(backup))


if __name__ == "__main__":
    main()
