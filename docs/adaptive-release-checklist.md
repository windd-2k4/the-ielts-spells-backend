# Vận hành và điều kiện trước phát hành adaptive

Tài liệu mô tả cách thực hiện sau khi được phép, không ghi nhận đã deploy/push hoặc đã chạy script quyền. [Nguồn nghiệm thu 4b](D:/KLTN/artifacts/phase4b/review.md), [API/cấu hình](adaptive-learning.md).

## Checklist chưa thực hiện

- [ ] Thiết kế/duyệt/chạy job xác minh placement học viên cũ từ attempt và điểm server tin cậy; dry-run, thống kê hồ sơ không đủ căn cứ, giữ Chưa xác minh khi chưa chứng minh được. Không tin ngược cột client cũ.
- [ ] Kiểm tra Main Web, mobile và Management Web, kể cả phiên client cũ, có còn INSERT/UPDATE trực tiếp student_placement_tests hoặc cột liên kết/band không; chuyển qua backend trước khi thu hồi. Đây chưa phải kết luận đã rà soát hết mobile/Management.
- [ ] Kiểm tra role database triển khai có thể ghi qua backend; rà grant bảng/cột, RLS/policy và role kế thừa thực tế trên Supabase. Không chỉ dựa vào việc UI ẩn thao tác.
- [ ] Review scripts/placement-access/revoke.sql và rollback.sql; kiểm tra snapshot grant được lưu, thử thu hồi và hoàn tác trên staging, không dùng snapshot từ môi trường khác. Chưa chạy script trên production.
- [ ] Chạy staging với Supabase Auth/RLS thật: placement/link/complete, sửa band trực tiếp không làm gap sai, source evidence, refresh, micro đã nộp/lịch sử và khóa giáo viên đúng phạm vi. Kiểm tra backend/frontend/mobile cũ khi chuyển phiên bản.
- [ ] Chốt thứ tự/checksum migration với AI/Spellie theo [migration-release-proposal.md](migration-release-proposal.md); kiểm kê flyway_schema_history bằng kết nối quản trị riêng. Chưa chạy bundle gộp.
- [ ] Theo checklist riêng của chủ hệ thống: sao lưu, kiểm thử khôi phục, đo tải lớn, audit WCAG toàn bộ và phê duyệt phát hành. Không dùng lại kết nối snapshot tần suất.

## Thứ tự triển khai dự kiến

Sau khi chốt bundle và sao lưu: thử migration/backend trên staging, xác nhận role ghi và API; cập nhật các client để bỏ ghi trực tiếp placement; đóng/tải lại phiên cũ; thử thu hồi/hoàn tác quyền trên staging; sau khi được duyệt mới theo checklist production. Frontend cũ vẫn ghi trực tiếp không thể giữ tương thích sau thu hồi quyền. Không tự áp dụng các bước này trong 4c.

## Rollback trong app hiện tại

ADAPTIVE_MASTERY_VERSION chỉ chọn phiên bản số học mastery, không tự đổi policy đề xuất. Policy đề xuất mặc định priority-frequency-v2 được chọn độc lập bằng ADAPTIVE_RECOMMENDATION_VERSION. Engine xếp ưu tiên hiện vẫn dùng mastery v2; chọn policy ưu tiên cũ không đồng nghĩa đổi số học mastery.

| Mục đích | Thao tác dự kiến | Điều phải giữ |
|---|---|---|
| Số học mastery v1 | ADAPTIVE_MASTERY_VERSION=weighted-average-v1; khởi động lại theo quy trình, refresh/recalculate | Schema, evidence, version và lịch sử; engine đề xuất vẫn tính v2 |
| Policy đề xuất trước 4b | ADAPTIVE_RECOMMENDATION_VERSION=priority-frequency-v1 | Policy V141 và quyết định cũ; fallback cũ chưa quan sát là 1 |
| Policy ưu tiên trung tính cũ | ADAPTIVE_RECOMMENDATION_VERSION=priority-v1 | Policy V136; không xem đây là engine mastery-v1 |
| Tạm dừng adaptive | ADAPTIVE_LEARNING_ENABLED=false | Không xóa bài làm/lịch sử; xử lý bài đang làm theo quy trình |

Nguồn tên version/default: [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md), [báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md), [báo cáo 2b](D:/KLTN/artifacts/mastery-2b/verification.md); đối chiếu application.yml/.env.example.

Không sửa policy bất biến, xóa evidence, gỡ cột hoặc sửa Flyway history để rollback. Khôi phục quyền placement chỉ theo snapshot grant đúng môi trường đã ghi bởi script; RLS/policy/role kế thừa cần rà riêng. Rollback quyền có thể mở lại đường client ghi band, nên API gap vẫn phải dùng verified_placement_reading.

**Không quay toàn bộ app về code cũ sau khi đã có dữ liệu micro. Bài luyện nhỏ đã nộp cũng cần code mới hiểu test_attempt_question_selections để đọc kết quả/lịch sử đúng. Chỉ hoàn tất bài đang làm không làm app cũ tương thích.** Giữ delivery/chấm/kết quả/lịch sử hiểu selections và index phân biệt full/micro. Việc rollback số học/policy trong app hiện tại không đồng nghĩa rollback binary ứng dụng.

## Giới hạn

- Chỉ Reading; Writing, Listening, Speaking chưa tích hợp vào pipeline adaptive.
- Mastery là ước lượng kiến thức, không phải band IELTS. Band chỉ lấy từ placement đã xác minh ở backend; chưa xác minh thì không gán số.
- Hệ số học, guess rate, trọng số tần suất, ngưỡng sơ bộ và điểm ôn là giá trị khởi đầu, chưa hiệu chuẩn bằng dữ liệu học viên thật. Không có độ khó từng câu đã hiệu chỉnh.
- Kết quả mô phỏng chỉ đo mức tuân thủ chính sách trên dữ liệu giả lập, không chứng minh hiệu quả học hay tăng band.
- Chưa kiểm chứng trên staging/production, Supabase Auth/RLS thật, tải lớn hoặc audit WCAG toàn bộ. E2E dùng backend/PostgreSQL thật cục bộ nhưng session/JWT QA và dữ liệu giả lập.
