# Placement, mục tiêu Reading và gap

GET /api/v1/student/placement-tests/goal-gap lấy subject JWT. Response bandStatus=VERIFIED/UNVERIFIED, bandSource/attemptId/readingBand nullable, targetType=READING, targetBand, gap, examDate, daysRemaining, timeZone=Asia/Ho_Chi_Minh và weakestKnowledge. Gap không âm, chỉ có khi cả band Reading và mục tiêu Reading hợp lệ; không đủ dữ liệu trả null, không quy mastery thành band.

Mục tiêu/ngày thi tái sử dụng student_profiles.target_reading_band và planned_exam_date qua StudentPortalController PATCH /student/portal/target-band, /student/portal/exam-plan. Không có bảng learner_goal hoặc fallback sang mục tiêu tổng. UI nêu rõ đang so Reading với mục tiêu Reading.

V133 tạo verified_placement_reading chỉ backend ghi. POST /student/placement-tests/{id}/attempts lưu liên kết tin cậy trước khi nộp; POST /{id}/complete tính band từ điểm chấm server và xác minh đúng liên kết trong transaction. Không tin estimated_reading_band/reading_attempt_id trong student_placement_tests khi quyền client chưa thu hồi. Placement mới nhất chưa được xác minh vẫn trả UNVERIFIED, không mượn band cũ để che trạng thái.

V132 chỉ backfill source PLACEMENT theo liên kết Reading đã lưu khớp chủ; không làm band đáng tin. Hồ sơ cũ thiếu liên kết backend vẫn Chưa xác minh. Hiện chưa có job xác minh hồ sơ cũ; trước phát hành cần thiết kế/duyệt job dựa trên dữ liệu server tin cậy, trường hợp không đủ căn cứ giữ UNVERIFIED hoặc yêu cầu placement mới. Không tự công nhận cột client từng ghi là chứng cứ.

Kiến thức dưới hai evidence hiện Chưa đánh giá, mastery null trong gap; Main không gán prior mặc định. Thiếu mục tiêu/ngày thi giữ thiếu, daysRemaining theo ngày Asia/Ho_Chi_Minh. Nguồn kiểm chứng và hành vi: [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md), [E2E Main](D:/KLTN/artifacts/phase4b/main-final/junit.xml), [luồng tổng thể](adaptive-learning.md).

Script thu hồi/hoàn tác hiện chỉ được chuẩn bị tại scripts/placement-access, [hướng dẫn](../scripts/placement-access/README.md). Chưa chạy production, chưa kiểm chứng bằng role/RLS thật. Backend/migration trước, Main/mobile/Management chuyển hết đường ghi rồi mới thu hồi quyền; client cũ ghi Supabase sẽ lỗi nếu chưa chuyển/tải lại. [Checklist chưa thực hiện](adaptive-release-checklist.md), [thứ tự migration đề xuất](migration-release-proposal.md).

## Giới hạn

- Chỉ Reading; Writing, Listening, Speaking chưa tích hợp vào pipeline adaptive.
- Mastery là ước lượng kiến thức, không phải band IELTS. Band chỉ lấy từ placement đã xác minh ở backend; chưa xác minh thì không gán số.
- Hệ số học, guess rate, trọng số tần suất, ngưỡng sơ bộ và điểm ôn là giá trị khởi đầu, chưa hiệu chuẩn bằng dữ liệu học viên thật. Không có độ khó từng câu đã hiệu chỉnh.
- Kết quả mô phỏng chỉ đo mức tuân thủ chính sách trên dữ liệu giả lập, không chứng minh hiệu quả học hay tăng band.
- Chưa kiểm chứng trên staging/production, Supabase Auth/RLS thật, tải lớn hoặc audit WCAG toàn bộ. E2E dùng backend/PostgreSQL thật cục bộ nhưng session/JWT QA và dữ liệu giả lập.
