# Migration khi tích hợp Adaptive vào repo chính

Repo chính đã có V132–V136 và V141 của Adaptive, V137–V140 cùng V142–V150 của AI/Spellie và V151 của Zoom. V142__spellie_learning_actions.sql giữ nguyên nội dung, tên và checksum.

Phần projection và fallback priority-frequency-v2 từ V142 của worktree Adaptive được đưa vào **V152__adaptive_projection_and_frequency_fallback.sql**. Đây là migration mới ở repo chính, không đổi tên hoặc sửa bất kỳ migration đã áp dụng nào của repo chính. Policy cũ giữ nguyên để rollback cấu hình.

## Quy trình còn chờ triển khai

1. Kiểm kê flyway_schema_history và checksum ở đúng môi trường được phép. Không dùng lại kết nối snapshot tần suất.
2. Sao lưu và thử bundle repo chính trên staging/bản sao dữ liệu. Với môi trường đã ở V151, migration mới cần chạy là V152; môi trường thấp hơn phải kiểm tra toàn bộ migration còn thiếu trước khi chạy.
3. Không tự bật outOfOrder hoặc repair để vượt sai khác lịch sử. Database QA của worktree từng áp dụng V142 Adaptive không tương thích trực tiếp với lịch sử V142 AI của repo chính; không trỏ repo chính vào đó rồi sửa history.
4. Chỉ khởi động/restart backend có Flyway trỏ database từ xa sau khi chủ hệ thống cho phép chạy migration tại môi trường đó. Chọn giữ backend 8081 không tự được diễn giải thành cho phép chạy migration từ xa.

Hiện chỉ tích hợp source và kiểm thử trên Testcontainers cục bộ; chưa thực thi migration V152, script thu hồi quyền hoặc deploy vào môi trường từ xa.

## Rollback trong app hiện tại

ADAPTIVE_MASTERY_VERSION=weighted-average-v1 chỉ đổi số học projection mastery. ADAPTIVE_RECOMMENDATION_VERSION chọn riêng priority-frequency-v2, priority-frequency-v1 hoặc priority-v1; engine xếp hạng vẫn dùng mastery v2. Giữ schema/evidence/policy/history; không xóa dữ liệu để rollback.

Sau khi có micro, kể cả bài đã nộp, không quay toàn bộ app về code không hiểu test_attempt_question_selections. Phải giữ code giao/chấm/đọc kết quả và lịch sử của micro. Xem adaptive-release-checklist.md.
