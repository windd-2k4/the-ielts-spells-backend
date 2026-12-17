# Bàn giao Phase 4 — Personal Learning Analysis

15/12/2026, Asia/Saigon. Phase 3 đã được người dùng nghiệm thu trong phiên làm việc. Phase 4 triển khai trong development/test; không triển khai production hoặc chuyển Phase 5.

## A. Executive Summary

Tutor có ngữ cảnh phân tích học tập cá nhân, chọn 7/30/90 ngày. Backend truy xuất và tính thống kê, giao diện hiển thị số liệu có nguồn/giới hạn; cùng conversation engine hiện có diễn giải sau khi học viên đồng ý gửi dữ liệu tới provider đã được duyệt.

## B. Existing Components Reused

- Phase 2 Conversation/Streaming/Cancellation/Ownership và Phase 3 contexts, pinning/digest, consent, provider learning-data approval, per-feature quota và live reauthorization.
- Testing normalized version questions, response correctness, micro-practice selections, result visibility và existing Writing/Speaking student projections; giữ quy tắc partial Speaking không có overall band.
- Academic enrollments/course sessions, published available Assignment/course activities, Student Profile target bands, Progress vocabulary/FSRS memory/review ledger. Reporting sở hữu truy vấn tổng hợp liên module chỉ đọc; không sao chép thuật toán chấm điểm, SRS hoặc Adaptive.
- TutorWorkspace, TutorContextPanel, API client, error envelope, student theme tokens và Phosphor icons hiện có.

## C. Changes

Backend thêm `reporting/TutorLearningAnalysis.java` với typed DTOs, bounded queries và gate dữ liệu học viên. Thêm `LEARNING_ANALYSIS` vào shared context enum; mở rộng LearningContextService và facade Testing để lấy band hiện có từ student projection. Không sửa StudentLearningInsightsService/StudentPortalService hoặc thay đổi Adaptive hiện có.

Frontend thêm contract `TutorLearningAnalysis`, `TutorAnalysisCards`/CSS, chọn khoảng phân tích trong context panel và contextual prompts trong Workspace. Không thêm dependency. Management/Mobile không đổi mã nguồn.

Baseline: [baseline.json](baseline.json). Đối chiếu bảo toàn: [source-preservation.json](source-preservation.json).

## D. Database Migration

Không có migration/schema/env mới. Reference dùng cột JSONB đã có; không lưu snapshot analytics, bài làm hoặc PII vào bảng mới. Các enum wire mới chỉ nằm trong JSON context đã versioned. Rollback cần giữ resolver của reference `LEARNING_ANALYSIS` hoặc gỡ reference của các conversation liên quan qua luồng được chủ sở hữu cho phép; chạy binary Phase 3 thuần có thể không hiểu reference mới. Không xóa dữ liệu để rollback.

## E. API Contracts

Dùng API hiện có, student authority, identity lấy từ JWT:

- GET `/api/v1/student/ai/tutor/contexts`: thêm tùy chọn phân tích của chính học viên.
- POST `/api/v1/student/ai/tutor/contexts/resolve`: `{type:"LEARNING_ANALYSIS", questionKey:"DAYS_7"|"DAYS_30"|"DAYS_90", resourceId?:ownSubject}`; Backend chuẩn hóa owner, từ chối owner khác/range lạ/version giả bằng 404.
- PUT `/api/v1/student/ai/conversations/{id}/context`: cùng reference; giữ active-generation lock/ownership.
- History/generation/SSE giữ hợp đồng hiện có, context chứa `data.analysis`. Khi nguồn/quyền/số liệu thay đổi, digest cũ bị từ chối và phản hồi cũ được ẩn; không phát lại sang provider.
- Send/regenerate dùng consent `learning-context-v1` + provider; feature TUTOR do Backend xác định. Không bổ sung tool execution hoặc action ghi dữ liệu.

DTO có `from`, `toExclusive`, timezone Asia/Ho_Chi_Minh, sample count/limit/truncated, skill counts, accuracy denominator/unknown, daily completions, question types, recorded time coverage, source links, existing assessment source/scope/band, current course/assignment/vocabulary/goals và provenance/limitations.

## F. UI/UX

Trong AI Tutor, chọn cửa sổ rồi **Phân tích học tập** để xem số liệu mà không gọi model. Thẻ kỹ năng xuất hiện ngay; mở chi tiết để xem biểu đồ theo ngày, bảng dữ liệu truy cập được bằng bàn phím, phân bố sai, band và nguồn bài làm, mục tiêu và lịch ôn. Liên kết nguồn do Backend dựng; không nhận href/chart/metric từ LLM. Phản hồi AI ở phần hội thoại riêng, có nhãn ngữ cảnh.

Số buổi kết thúc là tiến độ lịch, không phải chuyên cần/mastery. Bài tập nộp bài đếm đã có lượt nộp, không phải đã duyệt; kiểm tra được giao nằm trong mẫu bài làm khi kết quả đủ quyền. Vocabulary/goals/course/assignment là trạng thái hiện tại, không hồi dựng lịch sử. Thời lượng chỉ lấy `duration_seconds` đã ghi ở kết quả WEB gắn với lượt được phép xem; thiếu dữ liệu hiển thị riêng, không tự lấy giờ mở/nộp làm thời gian học.

Ảnh và nhận xét visual: 6 ảnh thực tế: [desktop](screenshots/analysis-desktop.png), [chart/table](screenshots/analysis-chart.png), [empty](screenshots/analysis-empty.png), [mobile](screenshots/analysis-mobile.png), [mobile dark](screenshots/analysis-mobile-dark.png), [recoverable error](screenshots/analysis-error.png). 1366×768 / 390×844; phần nội dung chính hiện trong viewport..

## G. Test Results

Kết quả/log/hash: [verification.json](verification.json).

[Bộ tình huống đánh giá](quality-evaluation-dataset.json) ánh xạ câu hỏi phân tích với assertions phần mềm; actualModelBehavior=null, chưa có kết quả chuyên gia hoặc model thương mại.

| Kiểm tra | Kết quả thực thi |
| --- | --- |
| Backend JDK 21, PostgreSQL 16 Testcontainers, focused + nonfinancial AI regression + Modulith | **132 ca khác nhau đạt**, 0 failure/error/skipped; gồm 14 ca analysis, 21 context, browser harness và các suite hồi quy đã chọn; không cộng lặp các lượt verify trước |
| Frontend workspace typecheck | Đạt, exit 0 trên Main/Management |
| Frontend Main/Management build | Đạt, exit 0 trên Main/Management |
| Browser desktop/mobile/dark, actual analysis/Tutor APIs/SSE | **3/3 đạt**, 0 failed/skipped/flaky; Chromium/Chrome headless |
| git diff --check và bảo toàn source trên 3 repositories | Đạt, exit 0 cả 3 repositories; outsideTaskDrift/financeSourceChanges/baselineFilesMissing đều rỗng |

Lệnh backend nằm trong `.qa/spellie-phase4-build/selected-tests.txt`: `mvn -f D:\KLTN\.qa\spellie-phase4-build\pom.xml -Dtest=<selected-tests> -Dtutor.browser.output=D:\KLTN\.qa\spellie-phase4-build\browser-final verify`. Maven output tách khỏi target của IDE. Browser backend chỉ bật qua `TUTOR_ANALYSIS_BROWSER_QA=true`, NonFinancialIntegrationApplication; financial tables absent. Frontend: `pnpm typecheck`, `pnpm build` với isolated NEXT_BUILD_DIST_DIR; browser `TUTOR_READY_FILE=<test-ready> pnpm exec playwright test -c playwright.tutor-analysis.config.ts`.

QA authentication/shell và controlled HTTP/SSE provider được ghi rõ là giả lập; dữ liệu phân tích nằm trong business tables trên disposable PostgreSQL, API phân tích/Tutor không mock. Chỉ kịch bản recoverable failure chủ động giả lập 503 để kiểm tra lỗi; không có fallback dữ liệu giả trong production.

## H. Security Review

- Owner từ JWT, role student, conversation ownership; không tin `resourceId` tài khoản khác, fake mode/resultVisible/metric/feature từ client.
- Gate mọi attempt: submitted + completed, published test, result release, nonarchived assignment, active enrollment/system audience, không có active attempt cùng root test ở bất kỳ version.
- Micro-practice chỉ đếm persisted selected questions; câu không có correctness không coi là false; aggregate theo số câu, không lấy trung bình các tỷ lệ lượt làm.
- Teacher draft không vào DTO; band không đủ phạm vi Speaking bị loại theo student projection. Không truy xuất answer/passage/essay/transcript hoặc thông tin liên hệ vào analysis.
- Context JSON là untrusted data, trusted instructions riêng; số liệu/chart/action links không được nâng cấp từ model output. AI narrative vẫn cần đối chiếu thẻ nguồn; test fake provider không chứng minh độ chính xác chuyên môn.
- Provider-specific consent và learning-data approval, policy/quota có sẵn giữ nguyên. Source digest/live recheck bảo vệ history, replay và prompt cũ sau thay đổi.
- Không có write tools, thay điểm, mastery, SRS hoặc dữ liệu tài chính. Không gọi provider thương mại/production, không dùng key thật.

## I. Acceptance Checklist

- [x] Thẻ/biểu đồ và denominator khớp DTO Backend qua assertions deterministic; accuracy không lấy số do LLM sinh.
- [x] Owner/role/range isolation; publication, enrollment, active exam, archive và teacher draft được kiểm tra.
- [x] Phân biệt no-data/null với zero; date window, nguồn, sample count/cap và giới hạn được hiển thị.
- [x] Nguồn bài làm điều hướng đến kết quả thực; current snapshots được tách khỏi cửa sổ bài làm.
- [x] Consent/provider policy, chat/refresh/history/source invalidation được kiểm tra với fake provider ghi rõ.
- [x] Build/typecheck/selected backend regression/Modulith và real-flow browser đã thực thi.
- [ ] Độ chính xác chuyên môn của narrative từ model thương mại và đánh giá IELTS bởi con người: chưa thực hiện, không suy ra từ software tests.
- [x] Không sửa luồng tài chính hoặc thay đổi hiện có ngoài whitelist; chưa triển khai production/Phase 5.

## J. Remaining Issues

- Chưa đánh giá model thương mại hoặc chuyên gia IELTS; chưa chứng minh AI narrative luôn đúng. Structured metrics/charts là dữ liệu chuẩn của Backend, tách khỏi prose của model; không tự dựng số liệu model thành biểu đồ.
- Mẫu tối đa 1.000 lượt gần nhất trong cửa sổ; đồng bộ denominator/chart theo cùng mẫu, thông báo khi bị giới hạn. Hiện 20 source links và band từ 10 lượt Writing/Speaking gần nhất. Chưa có danh sách source phân trang riêng cho toàn bộ mẫu.
- Tích hợp Writing/Speaking theo test attempts hiện có. Các submission độc lập ngoài contract đó chưa được gom band vào analysis; không tự đọc bảng quản trị thay thế.
- Chưa có thời gian học đầy đủ, lịch sử snapshot khóa/mục tiêu, nguyên nhân sai được xác nhận hoặc xu hướng năng lực so sánh giữa các đề. FSRS count là trạng thái/ledger thật của các thẻ thuộc sở hữu hiện tại; thiếu lịch là null.
- Reauthorization chạy lại projection khi streaming; chưa load test quy mô lớn. Query bounded, không có cache quyền cũ; hiệu năng production cần đánh giá riêng.
- Giữ giới hạn context hiện có (14 KB data / request budget theo feature); ngữ cảnh quá lớn bị từ chối rõ ràng, không cắt dữ liệu bằng chứng âm thầm.
- Chưa triển khai production hoặc bật provider mới; approval mặc định của provider vẫn do cơ chế hiện có kiểm soát.

## K. Next Phase Preparation

Phase 5 chỉ bắt đầu khi được nghiệm thu/ủy quyền: reuse Adaptive read facade/recommendation thật, nguồn KC/mastery/coverage, giải thích đúng thuật toán hiện có; không suy ra prerequisite ảnh hưởng ranking nếu chưa được thực thi. Phase 4 chỉ có gợi ý học tập trong narrative, không tự gọi recommendation engine hoặc ghi mastery.
