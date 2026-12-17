# Quyền ghi placement: script chỉ được chuẩn bị

Chưa chạy trên production; 4c chỉ cập nhật tài liệu, không thực thi hai script SQL. Xem [checklist chưa thực hiện](../../docs/adaptive-release-checklist.md) và [đề xuất thứ tự migration](../../docs/migration-release-proposal.md).

## Điều kiện trước khi thu hồi

- Chốt bundle migration và thử V133/backend trên staging; kiểm tra backend ghi được bằng đúng role database triển khai.
- Rà Main Web, mobile, Management Web và các phiên client cũ còn ghi trực tiếp bảng placement/cột band/liên kết attempt; chuyển hết sang API rồi đóng hoặc tải lại phiên cũ. Chưa xác nhận đã rà hết mobile/Management.
- Client cũ còn ghi Supabase sẽ lỗi sau thu hồi; không thể coi việc deploy backend mới là đủ tương thích.
- Thử thu hồi và hoàn tác trên staging với Supabase Auth/RLS thật; chỉ theo checklist riêng sau phê duyệt mới thực hiện production.

## Cách dùng dự kiến, chưa thực hiện

Chạy bằng psql với quyền chủ bảng từ thư mục làm việc ghi được. `revoke.sql` lưu `placement-write-grants-before.sql` tại đó trước khi thu hồi. Giữ bản chụp này cùng môi trường/phiên thực hiện. `rollback.sql` dùng chính bản chụp từ cùng thư mục để khôi phục, không dùng file thiếu hoặc từ môi trường khác.

Script giữ policy RLS và quyền SELECT; thu hồi quyền bảng INSERT/UPDATE/DELETE/TRUNCATE và quyền cột INSERT/UPDATE của PUBLIC/anon/authenticated, rồi hoàn tác theo grant đã chụp. Quyền kế thừa qua role tùy chỉnh phải kiểm tra riêng. Không dùng lại kết nối đã lấy snapshot tần suất cho các bước này.

Hoàn tác quyền không xác minh band do client ghi; API gap vẫn phải dùng verified_placement_reading. Nguồn hiện trạng chưa chạy script và giới hạn Auth/RLS: [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md).
