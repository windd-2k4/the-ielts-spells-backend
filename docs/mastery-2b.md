# Đủ bằng chứng, bỏ trống và mô phỏng

Ghi chú tích hợp repo chính ngày 17/12/2026: projection/fallback Adaptive dùng V152. V142 trong báo cáo nghiệm thu worktree là tên lịch sử; V142 của repo chính thuộc AI/Spellie và được giữ nguyên. Chưa chạy migration này lên database từ xa.

Đây là quy tắc hiện được giữ sau 4b, không phải mô tả thuật toán chọn bài cũ của 2b. [Mastery v2](mastery-v2.md), [engine hiện tại](recommendation-engine-phase3.md).

## Trạng thái

ADAPTIVE_CONFIRMATION_EVIDENCE mặc định 5, tối thiểu 2. Dưới 2 câu trả lời/chấm/ánh xạ: UNASSESSED, Chưa đánh giá, không hiện số mặc định. Từ 2 đến dưới ngưỡng: PROVISIONAL, Sơ bộ, dù mastery cao vẫn không Đạt ngưỡng. Đủ bằng chứng: ASSESSED; mastery từ 0,75 mới Đạt ngưỡng, dưới đó Cần luyện. Nguồn: [báo cáo 2b](D:/KLTN/artifacts/mastery-2b/verification.md), [run cấu hình](D:/KLTN/artifacts/mastery-2b/simulation/run.json).

State/decision lưu assessment_policy_version, ngưỡng và số câu tại quyết định theo V135; quyết định cũ thiếu dữ liệu giữ legacy, không suy diễn snapshot. Đổi quy tắc đủ bằng chứng thì refresh dựng lại. Engine hiện xếp điểm theo [policy đề xuất](recommendation-engine-phase3.md), không còn sắp mọi kiến thức yếu trước mọi kiến thức sơ bộ như thuật toán 2b cũ.

## Bỏ trống và hỗ trợ bằng chứng

profile.omissionMetrics gồm componentCode/name, presentedCount, unansweredCount, unansweredRate. Mẫu số là câu đã ánh xạ trong event được xử lý của bài nộp, không phải số lần học viên thực sự nhìn thấy câu trên màn hình. Explicit mapping ưu tiên fallback dạng câu. Chỉ bỏ trống vẫn có thể có hàng thống kê dù không có mastery; không có mẫu số thì không tạo tỷ lệ giả. Không đưa tỷ lệ bỏ trống vào công thức mastery/hỗ trợ bằng chứng hoặc một điểm phạt riêng khi xếp hạng.

Management giữ chỉ số hỗ trợ kỹ thuật và tỷ lệ bỏ trống. Tổng quan lớp tổng hợp Reading toàn hồ sơ của học viên đang học (kể cả đầu vào/tự luyện), không tuyên bố mọi câu là bài của lớp đó. Main dùng độ chắc chắn Thấp/Vừa/Cao; đây không phải xác suất đã hiệu chuẩn.

## Mô phỏng và kiểm thử

scripts/mastery-simulation/run.py gọi MasteryKernel/AssessmentRules và mô phỏng ưu tiên ở Java test, không khởi động production hoặc ghi dữ liệu học viên thật. Config/seed và báo cáo ở [run 2b](D:/KLTN/artifacts/mastery-2b/simulation/run.json), [báo cáo 2b](D:/KLTN/artifacts/mastery-2b/simulation/report.md), [báo cáo engine](D:/KLTN/artifacts/phase3/frequency-simulation/engine-report.md). Generator có thể thuận lợi cho prior v2; năng lực giả lập không có quá trình học/quên thật.

Kết quả chỉ đo ước lượng/thứ tự theo chính sách trên dữ liệu giả lập, không chứng minh hiệu quả học hoặc tăng band và không phải hiệu chuẩn học viên thật. Không dùng số mô phỏng làm cam kết cho từng cá nhân.

[Danh sách skip 2b](phase2b-skips.md) là lịch sử; kết quả hiện tại lấy [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md) và [danh sách skip cuối](D:/KLTN/artifacts/phase4b/skipped-tests.json), không cộng số skip giữa các giai đoạn.

## Giới hạn

- Chỉ Reading; Writing, Listening, Speaking chưa tích hợp vào pipeline adaptive.
- Mastery là ước lượng kiến thức, không phải band IELTS. Band chỉ lấy từ placement đã xác minh ở backend; chưa xác minh thì không gán số.
- Hệ số học, guess rate, trọng số tần suất, ngưỡng sơ bộ và điểm ôn là giá trị khởi đầu, chưa hiệu chuẩn bằng dữ liệu học viên thật. Không có độ khó từng câu đã hiệu chỉnh.
- Kết quả mô phỏng chỉ đo mức tuân thủ chính sách trên dữ liệu giả lập, không chứng minh hiệu quả học hay tăng band.
- Chưa kiểm chứng trên staging/production, Supabase Auth/RLS thật, tải lớn hoặc audit WCAG toàn bộ. E2E dùng backend/PostgreSQL thật cục bộ nhưng session/JWT QA và dữ liệu giả lập.
