# Phase 4 — Personal Learning Analysis

Phase 3 được người dùng nghiệm thu ngày 15/12/2026; chỉ triển khai Phase 4 trong development/test. Baseline ghi SHA-256 của tệp hiện có trước sửa, bao gồm thay đổi chưa commit.

## Khảo sát và phạm vi

- `StudentLearningInsightsService` đã tính thống kê nhưng chưa áp dụng đầy đủ result release, active exam, enrollment và publication gates. Giữ nguyên dịch vụ và các thay đổi hiện có; không đưa projection đó vào prompt.
- Testing có normalized version questions/responses, selected micro-practice items, released Writing/Speaking student projections và Phase 3 live authorization.
- Student Portal có mục tiêu, course sessions và published course activities; Progress có vocabulary notebook và FSRS memory/review ledger.
- Tutor đã có context references, provider-specific learning-data consent, source digest, live reauthorization, structured blocks và streaming. Mở rộng engine này, không tạo engine khác.
- Reporting sở hữu projection tổng hợp chỉ đọc liên module (lý do kiến trúc: báo cáo cá nhân). Không gọi admin API; không đưa passage, đáp án, transcript, essay, teacher drafts hoặc thông tin liên hệ vào analysis. Facade band tái sử dụng student result projection bên trong Testing thay vì sao chép chính sách công bố/partial Speaking; không truy cập bảng tài chính.

## Contract và luồng

Thêm context `LEARNING_ANALYSIS`; `resourceId` được Backend chuẩn hóa thành JWT subject; chỉ chấp nhận null hoặc chính subject. `questionKey` là `DAYS_7`, `DAYS_30` hoặc `DAYS_90` (mặc định 30); không nhận metric/feature/userId client tự tính.

Dùng các API context hiện có: POST `/api/v1/student/ai/tutor/contexts/resolve`, PUT `/api/v1/student/ai/conversations/{id}/context`. Trả DTO có cửa sổ ngày đóng/mở theo Asia/Ho_Chi_Minh, nguồn, sample count, coverage/cap, skill counts, correct/incorrect/unknown, question-type distribution, daily completion counts, attempt source links, existing published feedback availability, current goals/course/assignment/vocabulary/SRS snapshots và giới hạn. Các snapshot hiện tại không được trình bày là lịch sử trong cửa sổ.

Backend tính số liệu; không quy đổi raw score thành band, không gộp accuracy Reading/Listening với Writing/Speaking, không tính xu hướng từ các bộ đề khác nhau. Accuracy = correct / (correct + incorrect); unknown excluded, denominator shown, null khi denominator=0. Biểu đồ chỉ đếm lượt hoàn tất được phép xem, không thể hiện tăng/giảm năng lực. Thời lượng chỉ lấy duration_seconds đã ghi ở student_activity_attempts source WEB gắn với lượt được phép xem, mỗi test attempt lấy một giá trị max để tránh nhân bản; kèm số lượt có thời lượng. Không có bản ghi thì seconds=null; không lấy wall-clock thành active study time hoặc cộng thời gian tự khai.

Giao diện thêm lựa chọn phân tích và cửa sổ thời gian trong Tutor. Cards/chart/table render từ structured DTO Backend đã kiểm tra; văn bản AI tách riêng, không điều khiển metrics/charts/links. Nút hỏi dùng cùng consent, routing/quota/source isolation như Phase 3. Không tích hợp thuật toán Adaptive (Phase 5), tools hoặc AI writes (Phase 6).

## Bảo mật và tương thích

Mọi aggregate attempt áp dụng: owner, completed + submitted timestamp, published test, result released, assignment not archived, active enrollment/system audience và không có IN_PROGRESS attempt cùng root test ở bất kỳ version. Micro-practice chỉ tính selected items. Không đọc teacher draft bands; nguồn Writing/Speaking chỉ là trạng thái đã công bố, không tự chấm lại. Live digest làm mất hiệu lực phản hồi cũ khi nguồn/quyền thay đổi; không lưu bản sao analytics vào database. Consent/provider learning-data approval tiếp tục bắt buộc. Không thay migration, env, dependencies, Management/Mobile hoặc tài chính.

## Verification plan

PostgreSQL integration: deterministic counts/denominators, date boundaries, no-data vs zero, user/role isolation, release/archive/enrollment/live exam, selected questions, source updates and old-history redaction, provider consent, aggregation prompt/structured UI separation; existing AI regressions và Modulith. Frontend typecheck/build và Playwright dùng actual Spring/PostgreSQL + explicitly fake SSE provider, desktop/mobile/dark/keyboard/source navigation. Không đánh đồng fake-provider software tests với chuyên môn hoặc độ chính xác của model thương mại.
