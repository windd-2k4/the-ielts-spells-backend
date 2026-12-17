# Adaptive Learning hiện tại

Ghi chú tích hợp repo chính ngày 17/12/2026: projection/fallback Adaptive dùng V152. V142 trong báo cáo nghiệm thu worktree là tên lịch sử; V142 của repo chính thuộc AI/Spellie và được giữ nguyên. Chưa chạy migration này lên database từ xa.

Luồng: placement → evidence có source → mastery v2 → engine đề xuất → bài luyện nhỏ → kết quả, hoặc khóa ưu tiên theo giáo viên. Giao diện hiện tại gồm ba view Main Web và năm khu vực Management Web, theo [báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md) và [4b](D:/KLTN/artifacts/phase4b/review.md). Chưa deploy/push; các thay đổi tài liệu không thay cấu hình runtime.

## Luồng và nguồn dữ liệu

1. Backend tạo placement, liên kết attempt trước khi nộp và hoàn tất qua `StudentPlacementService`. Backend kiểm tra chủ sở hữu, nguồn placement, chấm/công bố và tính band Reading từ kết quả server; bỏ qua band do client gửi.
2. `verified_placement_reading` là liên kết tin cậy dành cho backend. Goal/gap không tin `estimated_reading_band` hoặc `reading_attempt_id` trong `student_placement_tests`. Placement cũ chưa có liên kết tin cậy vẫn là Chưa xác minh; backfill source V132 không xác minh band.
3. `ReadingAttemptGradedEvent` mang source `PLACEMENT | PRACTICE | MOCK_TEST`. Listener sau commit hoặc đồng bộ nhập evidence hợp lệ; sự kiện trùng không tạo thêm evidence. Explicit mapping theo câu ưu tiên hơn mapping theo dạng câu.
4. `MasteryKernel` cập nhật mastery theo policy số học, cùng kernel cho tính lại và mô phỏng. Placement dùng cùng công thức, không tăng trọng số riêng. Câu bỏ trống/không có kết quả chấm không âm thầm tính sai; bỏ trống có thống kê riêng. [Quy tắc và tham số](mastery-v2.md).
5. Engine xếp ưu tiên bằng mastery v2, trọng số tần suất và điểm ôn; giữ nguồn/version trong reason. Quan hệ tiên quyết chỉ là metadata, không khóa hoặc chọn bài. [Chi tiết](recommendation-engine-phase3.md).
6. Chọn nhóm câu đã xuất bản và có ánh xạ; thiếu nội dung thì thử kiến thức tiếp theo và ghi lý do. Bắt đầu gắn recommendation với attempt; chỉ hoàn thành sau khi nộp và chấm. Không coi click/accept là hoàn thành.
7. Giáo viên đúng phạm vi khóa có thể ghi đè có lý do và hạn khóa, xem/hủy sớm có lý do. Trong thời gian khóa không tự thay bài; giữ bài đang làm. Mở lại Hôm nay refresh để xét hạn khóa.

## Bảng và migration

| Bảng hoặc nhóm | Vai trò |
|---|---|
| student_profiles | target_reading_band và planned_exam_date; nguồn mục tiêu duy nhất |
| student_placement_tests, verified_placement_reading | Hồ sơ placement và liên kết/band đã được backend xác minh |
| test_attempts, test_attempt_responses | Bài làm và đáp án do Testing quản lý |
| adaptive_learning_events | Evidence có payload/source, chống trùng theo source_event_id |
| adaptive_knowledge_components, adaptive_question_type_mappings, adaptive_question_knowledge_mappings | Kiến thức và ánh xạ; quan hệ mô tả ở adaptive_knowledge_relations |
| adaptive_content_mappings | Liên kết hoạt động/học liệu |
| adaptive_learner_knowledge_states, adaptive_mastery_policies | Projection mastery, số câu, lịch sử gần đây, version số học/đủ bằng chứng |
| adaptive_recommendations, adaptive_recommendation_policies, adaptive_recommendation_runs | Quyết định, reason/practice_plan, version và trạng thái chọn bài |
| adaptive_recommendation_overrides, adaptive_model_audit | Khóa ưu tiên, actor/thời điểm/lý do và nhật ký |
| test_attempt_question_selections | Các câu thực sự được giao trong micro attempt |
| adaptive_engine_revisions, adaptive_evidence_revisions, adaptive_rank_projections | Revision và projection suy ra để tránh replay khi refresh không đổi |

| Migration | Nội dung |
|---|---|
| V132 | source mặc định PRACTICE; backfill PLACEMENT theo liên kết Reading đã lưu và khớp học viên; không suy ra band tin cậy |
| V133 | verified_placement_reading chỉ backend ghi; không backfill tin cậy từ cột client còn ghi được |
| V134 | Policy mastery v1/v2 bất biến, recent_outcomes |
| V135 | Version đủ bằng chứng và snapshot số câu/ngưỡng tại quyết định |
| V136 | Policy đề xuất, reason/plan, unique ACTIVE, runs, teacher overrides và selections micro |
| V141 | priority-frequency-v1 từ snapshot đề Reading của hệ thống |
| V152 | priority-frequency-v2 với fallback thấp nhất quan sát; projection/revision và refresh_key |

Các migration trước đó vẫn cung cấp schema nền. Không sửa/đổi tên migration đã áp dụng. [Đề xuất thứ tự với AI/Spellie](migration-release-proposal.md), [checklist và rollback](adaptive-release-checklist.md).

## API chính

Các path sau đặt dưới `/api/v1`. Subject học viên lấy từ JWT; frontend không truyền learner khác cho API self.

| API | Mục đích |
|---|---|
| GET /student/placement-tests/current; POST /student/placement-tests | Đọc/tạo placement |
| POST /student/placement-tests/{placementId}/attempts | Liên kết part và attemptId tin cậy trên server |
| POST /student/placement-tests/{placementId}/complete | Hoàn tất, tính band Reading ở backend |
| GET /student/placement-tests/goal-gap | Band verified hoặc unverified, mục tiêu Reading, gap, ngày còn lại và kiến thức yếu |
| PATCH /student/portal/target-band; PATCH /student/portal/exam-plan | Tái sử dụng mục tiêu/ngày thi hiện có |
| GET /student/adaptive-learning/profile; POST /student/adaptive-learning/refresh | Hồ sơ và đồng bộ evidence |
| POST /student/adaptive-learning/journey/refresh | Hồ sơ, bài ưu tiên, priorities, dueReview, weeklyProgress; xét lại khóa hết hạn |
| GET /student/adaptive-learning/recommendation-status | READY, NO_EVIDENCE, NO_CONTENT, NO_PRIORITY, LOCKED hoặc DISABLED |
| POST /student/adaptive-learning/recommendations/{id}/start | Bắt đầu/tiếp tục micro attempt; /accept chỉ ghi tương tác |
| GET /student/adaptive-learning/mistakes; /mistakes/items; /mistakes/review; /decisions | Sổ lỗi, quyền xem câu hỏi và lịch sử |
| GET /admin/adaptive-learning/classrooms | Khóa Reading được phép xem |
| GET /admin/courses/{courseId}/adaptive-learning | Tổng quan lớp |
| GET …/learners; GET …/learners/{learnerId}; GET …/learners/{learnerId}/evidence; GET …/learners/{learnerId}/decisions; POST …/learners/{learnerId}/refresh | Danh sách/hồ sơ theo khóa; dấu … cùng base /admin/courses/{courseId}/adaptive-learning |
| GET/POST /admin/courses/{courseId}/adaptive-learning/learners/{learnerId}/overrides; GET …/overrides/context; POST …/overrides/{id}/cancel | Ghi đè, lịch sử, dữ liệu form và hủy; hủy trả JSON cancelled=true |
| GET /admin/adaptive-learning/studio/policy; GET /admin/adaptive-learning/studio/recommendation-policy | Policy số học và đề xuất |
| POST /admin/adaptive-learning/learners/{learnerId}/recalculate; POST /admin/adaptive-learning/learners/{learnerId}/interventions | Tính lại/can thiệp quản trị; can thiệp cần courseId, contentMappingId, reason, lockedUntil |

CRUD mô hình, ánh xạ, hoạt động, mô phỏng và audit tiếp tục ở controller Studio hiện có. Giáo viên dùng quyền test.assignment.manage theo khóa và enrollment ACTIVE; đọc toàn hệ thống theo student.profile.read; sửa mô hình/mô phỏng/audit theo adaptive_learning.manage. UI không thay thế kiểm tra quyền backend.

## Cấu hình hiện tại

| Biến | Mặc định trong source | Ghi chú |
|---|---|---|
| ADAPTIVE_LEARNING_ENABLED | true | Tắt thì UI hiển thị trạng thái tắt |
| ADAPTIVE_MASTERY_VERSION | weighted-average-v2 | Chỉ chọn số học mastery; không tự đổi policy đề xuất |
| ADAPTIVE_CONFIRMATION_EVIDENCE | 5 | Tối thiểu cấu hình 2; chưa đủ ngưỡng là Sơ bộ |
| ADAPTIVE_RECOMMENDATION_VERSION | priority-frequency-v2 | V152; cũ: priority-frequency-v1 hoặc priority-v1 |
| ADAPTIVE_OVERRIDE_MAX_DAYS | 30 | Phải dương; server từ chối hạn vượt giới hạn |

Nguồn giá trị mặc định: [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md), [báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md), [báo cáo 2b và run config](D:/KLTN/artifacts/mastery-2b/simulation/run.json); đối chiếu .env.example/application.yml. Không suy ra cấu hình production đã được đổi.

## Giới hạn

- Chỉ Reading; Writing, Listening, Speaking chưa tích hợp vào pipeline adaptive.
- Mastery là ước lượng kiến thức, không phải band IELTS. Band chỉ lấy từ placement đã xác minh ở backend; chưa xác minh thì không gán số.
- Hệ số học, guess rate, trọng số tần suất, ngưỡng sơ bộ và điểm ôn là giá trị khởi đầu, chưa hiệu chuẩn bằng dữ liệu học viên thật. Không có độ khó từng câu đã hiệu chỉnh.
- Kết quả mô phỏng chỉ đo mức tuân thủ chính sách trên dữ liệu giả lập, không chứng minh hiệu quả học hay tăng band.
- Chưa kiểm chứng trên staging/production, Supabase Auth/RLS thật, tải lớn hoặc audit WCAG toàn bộ. E2E dùng backend/PostgreSQL thật cục bộ nhưng session/JWT QA và dữ liệu giả lập.

## Nguồn và kiểm chứng

- [Báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md), [tổng hợp backend](D:/KLTN/artifacts/phase4b/backend-test-summary.json): mvn verify có 677 test, 673 đạt, 4 skip SePay, không có failure/error test. Có log worker Speaking gọi container đã đóng; không coi đây là lỗi adaptive đã được sửa.
- [JUnit Management](D:/KLTN/artifacts/phase4b/management-final2/junit.xml): 2/2 E2E đạt; [JUnit Main](D:/KLTN/artifacts/phase4b/main-final/junit.xml): 3/3 đạt. [Báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md) ghi Main 41/41 và Management 22/22 unit test, typecheck/build đạt. Không gộp lượt lỗi cũ vào kết quả cuối.
- [Báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md), [manifest ảnh 4a](D:/KLTN/artifacts/phase3/screenshots-4a/manifest.json), [ảnh 4b](D:/KLTN/artifacts/phase4b/screenshots.md): nguồn giao diện, route và hình minh họa; ảnh QA chưa phải bằng chứng triển khai production.
- [Báo cáo 2b](D:/KLTN/artifacts/mastery-2b/verification.md), [run mô phỏng và cấu hình](D:/KLTN/artifacts/mastery-2b/simulation/run.json): nguồn tham số mastery/đủ bằng chứng. [Báo cáo mô phỏng engine](D:/KLTN/artifacts/phase3/frequency-simulation/engine-report.md) chỉ phản ánh dữ liệu giả lập.

Tài liệu mô tả source và kết quả QA cục bộ, không xác nhận phiên bản đang chạy trên production. Giai đoạn 4c chỉ cập nhật tài liệu; không chạy lại các bộ test ứng dụng hay kết nối database nguồn snapshot.
