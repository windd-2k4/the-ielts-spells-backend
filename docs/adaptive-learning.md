# Adaptive Learning: hồ sơ và bài tập

Backend giữ phạm vi Reading của MVP. `ADAPTIVE_LEARNING_ENABLED` mặc định `true`; có thể cấu hình `false` để tạm tắt. Frontend hiển thị trạng thái tắt trung thực.

## Hợp đồng bổ sung

- `GET /api/v1/student/adaptive-learning/profile`: quyền `identity.profile.self.read`; learner ID lấy từ JWT subject.
- `POST /api/v1/admin/adaptive-learning/learners/{learnerId}/interventions`: quyền `adaptive_learning.manage`; body `{contentMappingId: UUID, reason: string (1–1000)}`. Học liệu và component phải đang hoạt động, learner phải có state của component và một sự kiện đã xử lý. Trả hồ sơ sau cập nhật.
- `POST /api/v1/admin/adaptive-learning/learners/{learnerId}/recalculate`: cùng quyền quản lý; tái dựng state từ toàn bộ sự kiện đã lưu theo thời gian rồi tạo đề xuất mới theo mapping hiện tại. Đồng bộ các bài Reading đã chấm và công bố từ application API của Testing trước khi dựng lại state. Không xóa lịch sử đề xuất. Trả hồ sơ sau cập nhật.

Mutations trả 409 nếu tính năng tắt hoặc chưa có bằng chứng/học liệu hợp lệ; request không hợp lệ trả 400; sai quyền trả 403. API admin profile hiện tại tiếp tục dùng `student.profile.read`.

Profile thêm tối đa 20 `recentMistakes` từ payload sự kiện có `answered=true, correct=false`, kèm attempt ID, tên bài, question key/type và thời gian. Không trả đáp án để vượt chính sách công bố kết quả của Testing. Danh sách recommendation thêm href, nguồn quyết định và acceptedAt; limit 20 như trước.

## Persistence

Migration forward-only **V122** thêm `decision_source` (`AUTOMATIC`, `MANUAL`, `RECALCULATED`) và `created_by` vào recommendation. Dữ liệu cũ mặc định AUTOMATIC. Không cần sửa migration đã chạy, xóa DB hoặc cài dependency mới. Nếu cần quay lại ứng dụng cũ, giữ nguyên các cột bổ sung; không cần migration hủy dữ liệu.

Listener sau commit, thao tác can thiệp và tính lại dùng cùng advisory transaction lock theo learner để không đua ghi state/đề xuất ACTIVE. Event vẫn được chống trùng theo source_event_id. Tính lại thay projection trong một transaction; lỗi rollback toàn bộ.

Mastery vẫn là weighted-average-v1, không phải BKT/forgetting curve/RAG. Explanation là lý do thuật toán hoặc hướng dẫn quản trị đã lưu; không phát sinh lời đáp LLM. AcceptedAt vẫn chỉ là tương tác; V124 bổ sung practice_attempt_id, completed_at, mastery_before_start và mastery_after để theo dõi bài luyện thật. Sau nộp bài, event khớp attempt mới ghi COMPLETED và outcome. Refresh đọc lại dữ liệu Testing đã lưu nên khôi phục được bài chấm khi listener gián đoạn, không cần mô phỏng thành công.

## Verification

`mvn -Dtest=AdaptiveLearningIntegrationTests,MasteryUpdatePolicyTests,UpsertAdaptiveContentMappingRequestTests test` dùng JDK 21, PostgreSQL Testcontainers và MockMvc. Kiểm tra event sau commit, idempotency, phân tách learner, permission/validation, can thiệp có nguồn/người tạo, tính lại không nhân đôi evidence và giữ lịch sử/acceptedAt. `mvn verify` chạy toàn bộ kiểm tra repository.

## Hoàn thiện vòng luyện (V124)

- `POST /student/adaptive-learning/refresh` (self.update) và `POST /admin/adaptive-learning/learners/{id}/refresh` (student.profile.read) nhập các bài Reading GRADED/EXPIRED đã công bố, loại source_event_id đã có. Cập nhật projection theo thứ tự thời gian trong một transaction có lock learner. Không nhập kết quả đang bị ẩn hoặc bài thuộc khóa học viên không có quyền truy cập.
- `POST /student/adaptive-learning/recommendations/{id}/start` (self.update) chỉ cho chủ sở hữu và recommendation ACTIVE, mapping/component đang bật. PRACTICE_FILTER chọn đề trong catalog đã xuất bản có dạng câu khớp, ưu tiên đề chưa làm; TEST_VERSION phải có version ID còn được xuất bản. Tạo/tiếp tục attempt qua Testing API và lưu baseline mastery cùng attempt ID. Lặp request trả cùng attempt đang làm. Không có đề phù hợp trả 409, không giả thành công.
- Học liệu tham khảo khác chỉ trả link đã xác thực, không tự đánh dấu COMPLETED. Completion chỉ ghi khi nhận kết quả attempt đã gắn. Profile/history trả các trường kết quả mới.
- V124 thêm mapping mặc định cho 15 dạng Reading bổ sung, giữ mapping tùy chỉnh đã có; engine ngừng ưu tiên tự động khi mastery >= 0.75. Độ khó/duration không được tự bịa từ danh mục.
- Kiểm thử bổ sung lịch sử trước khi bật, idempotency refresh/start, đúng chủ sở hữu, thiếu đề phù hợp và toàn vòng start → submit → completed → mastery trước/sau bằng PostgreSQL và Testing service thật; test Modularity kiểm tra ranh giới qua facade công khai `testing.AdaptiveReadingPractice`. Các lượt Maven chạy tuần tự vì cùng dùng thư mục target.
