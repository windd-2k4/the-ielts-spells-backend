# Mastery weighted-average-v2

Ghi chú tích hợp repo chính ngày 17/12/2026: projection/fallback Adaptive dùng V152. V142 trong báo cáo nghiệm thu worktree là tên lịch sử; V142 của repo chính thuộc AI/Spellie và được giữ nguyên. Chưa chạy migration này lên database từ xa.

Đây là heuristic cấu hình được, chưa hiệu chuẩn bằng dữ liệu học viên thật; không phải mô hình đo lường tâm lý đã hiệu chuẩn hoặc bộ ước lượng band IELTS. [Luồng hiện tại](adaptive-learning.md), [đủ bằng chứng/bỏ trống](mastery-2b.md).

## Policy và công thức

V134 lưu policy bất biến weighted-average-v1 và weighted-average-v2. ADAPTIVE_MASTERY_VERSION mặc định v2. State/decision giữ model_version; thay version hoặc quy tắc đủ bằng chứng thì refresh/recalculate dựng lại từ evidence. Hoàn tất bài bắt đầu ở version khác không tự gán mastery_after để so sánh hai công thức. Thay tham số phải tạo version mới, không sửa policy cũ.

Với n câu đã trả lời/chấm/ánh xạ trước đó, p là mastery, y là đúng/sai:

    alpha(n) = max(0.05, 0.4 / sqrt(1 + n/10))
    rate = min(1, alpha(n) * typeWeight * (correct ? 1 - guessRate : 1))
    p_new = clamp(p + rate * (y - p), 0, 1)

Làm tròn HALF_UP bốn chữ số sau mỗi đáp án, cả khi replay. Prior nội bộ 0,5 không được hiện thành kết quả đánh giá khi dưới hai bằng chứng. Đáp án đúng ở dạng đoán được bị giảm mức tăng; không kết luận học viên cụ thể đã đoán mò.

| Tham số | Giá trị khởi đầu | Cơ sở |
|---|---|---|
| initialAlpha/minimumAlpha/decay | 0,4 / 0,05 / 10 | Giả định kỹ thuật, chưa fit học viên thật |
| guessRate T/F/NG và Y/N/NG | 1/3 | Giả định chọn ngẫu nhiên đều ba lựa chọn |
| guessRate MULTIPLE_CHOICE | 1/4 | Prior thô bốn lựa chọn, không suy ra số lựa chọn từng câu |
| guessRate còn lại/điền từ | 0 | Mặc định mô hình; không chứng minh không thể đoán đúng |
| typeWeight | 1 | Trung tính; chưa có độ khó từng câu đã hiệu chỉnh |
| supportCap/recentWindow | 20 / 10 | Giả định số câu và cửa sổ gần đây |

Nguồn các số/cấu hình: [run mô phỏng 2b](D:/KLTN/artifacts/mastery-2b/simulation/run.json), [báo cáo 2b](D:/KLTN/artifacts/mastery-2b/verification.md), đối chiếu V134 và MasteryKernel. Đây không phải hệ số đo thực nghiệm. Metadata EASY/MEDIUM/HARD của học liệu không được dùng làm độ khó từng câu.

## Hỗ trợ bằng chứng

    stability = 1 - số lần đổi đúng/sai liền kề / (số kết quả gần đây - 1)
    support = min(n/20,1) * (0.5 + 0.5 * stability)

Chưa đủ kết quả gần đây thì stability theo quy tắc kernel, không bịa lịch sử. API evidenceSupportScore và confidenceKind=EVIDENCE_SUPPORT_NOT_CALIBRATED; confidence còn là alias tương thích. Đây là chỉ báo số mẫu/độ ổn định, không phải xác suất hay khoảng tin cậy đã hiệu chuẩn. Liên tục sai có thể hỗ trợ bằng chứng cao nhưng mastery thấp. Main hiển thị Thấp/Vừa/Cao, Management giữ số kỹ thuật. V1 vẫn dùng min(n/10,1), có version phân biệt. Nguồn công thức/giới hạn: [run 2b](D:/KLTN/artifacts/mastery-2b/simulation/run.json) và [báo cáo 2b](D:/KLTN/artifacts/mastery-2b/verification.md).

## Evidence, replay và rollback

Câu bỏ trống/không có kết quả chấm không cập nhật mastery, evidence_count, correct_count hoặc stability; evidence chưa ánh xạ được giữ nhưng không gán vào kiến thức. PLACEMENT/PRACTICE/MOCK_TEST dùng cùng công thức, giữ source để đối chiếu.

Khi có sự kiện mới hoặc cần tính lại, xử lý evidence theo occurred_at/attempt_id và thứ tự câu trong payload để tái lập. Duplicate không thêm evidence. Kernel chung phục vụ cập nhật, replay, mô phỏng. V152 bổ sung cache bền vững cho xếp hạng v2: refresh không đổi không replay; không đồng nghĩa mọi lần có evidence mới đều cập nhật chi phí hằng số. Chưa đo tải lớn.

Đặt ADAPTIVE_MASTERY_VERSION=weighted-average-v1 rồi refresh/recalculate trong app hiện tại để quay về số học v1. ADAPTIVE_MASTERY_VERSION chỉ đổi số học mastery, không tự đổi policy đề xuất. Policy đề xuất mặc định priority-frequency-v2 được chọn riêng bằng ADAPTIVE_RECOMMENDATION_VERSION; engine xếp ưu tiên hiện vẫn tính mastery v2. Giữ toàn bộ evidence/schema/lịch sử; không quay về delivery app cũ sau khi có micro. [Vận hành](adaptive-release-checklist.md).

## Giới hạn

- Chỉ Reading; Writing, Listening, Speaking chưa tích hợp vào pipeline adaptive.
- Mastery là ước lượng kiến thức, không phải band IELTS. Band chỉ lấy từ placement đã xác minh ở backend; chưa xác minh thì không gán số.
- Hệ số học, guess rate, trọng số tần suất, ngưỡng sơ bộ và điểm ôn là giá trị khởi đầu, chưa hiệu chuẩn bằng dữ liệu học viên thật. Không có độ khó từng câu đã hiệu chỉnh.
- Kết quả mô phỏng chỉ đo mức tuân thủ chính sách trên dữ liệu giả lập, không chứng minh hiệu quả học hay tăng band.
- Chưa kiểm chứng trên staging/production, Supabase Auth/RLS thật, tải lớn hoặc audit WCAG toàn bộ. E2E dùng backend/PostgreSQL thật cục bộ nhưng session/JWT QA và dữ liệu giả lập.
