# Bàn giao Phase 2 — Spellie Tutor Workspace & Conversation Engine

Ngày 15/12/2026, Asia/Saigon. Phạm vi development/test theo tài liệu Phase 2. Báo cáo cung cấp bằng chứng kỹ thuật để người quản lý xem xét nghiệm thu; không tự nghiệm thu hoặc bật production.

## A. Executive Summary

Đã triển khai Tutor Workspace và hội thoại đa lượt có persistence, streaming trực tiếp từ provider, stop, retry, regenerate, feedback và khôi phục sau mất kết nối. Tutor sử dụng Hybrid AI Access Phase 1 cho source, consent, provider/model approval, quota và usage. Chỉ dùng ngữ cảnh hội thoại thông thường; không lấy dữ liệu học tập, evidence, analytics hoặc tools.

## B. Existing Components Reused

Tái sử dụng AiProviderRouter, các provider adapters, operating policy, credential resolver/quota Phase 1, JWT authorities, ApiError, JDBC/Flyway và NonFinancialIntegrationApplication. Frontend tái sử dụng student shell, apiFetch/token refresh, shared contracts, design tokens, Phosphor và mascot Spellie hiện có. Không tạo engine hoặc credential store song song.

## C. Changes and Source Preservation

Backend mới: `aimentor/application/conversation`, `infrastructure/conversation`, `presentation/conversation`; shared.ai có typed chat request, cooperative cancellation và streaming transport. Các adapter hiện hữu opt-in streaming; synchronous callers giữ đường thực thi cũ. Resolver thêm Tutor execution với feature cố định phía server, pin một credential/source và không tự retry/fallback khi stream đã được chọn.

Frontend mới: `features/ai-tutor`, shared `ai-conversations.ts`, authenticated `apiStreamFetch`; route `/student/ai-tutor` thay placeholder bằng workspace. Sidebar/mobile/status và mô tả Connections/Management cập nhật đúng khả năng Tutor. Mobile app không thay đổi.

Đã khảo sát status/diff và hash các tệp đang dirty trước khi sửa. [Baseline](baseline.json) và [source preservation](source-preservation.json) ghi nhận phạm vi tệp cũ được sửa; các thay đổi Adaptive/Reading/Reporting/StudentPortal hiện hữu được giữ. Không reset, ghi đè hoặc reformat ngoài phạm vi. So sánh hash không phát hiện source drift ngoài danh sách nhiệm vụ tại thời điểm bàn giao; không tuyên bố checkout là snapshot nguyên tử.

## D. Database Changes

Migration additive `V138__spellie_conversations.sql`: `ai_conversations`, `ai_messages`, `ai_generations`, `ai_generation_events`, owner indexes, request idempotency, một active generation/conversation, FK cascade và RLS/revoke theo pattern hiện có. V137 và schema tài chính không thay đổi.

Đã áp migration trên PostgreSQL 16 Testcontainers dùng cấu hình phi tài chính; test xác nhận không có bảng tài chính. Không kết nối hoặc migrate database production. Owner delete xóa nội dung/events; metadata usage giữ theo Phase 1. Rollback bằng tắt TUTOR/global access và quay code cũ, giữ bảng additive; không drop/repair migration. Retention tự động và backup policy cần chốt trước rollout.

## E. API Contracts and Lifecycle

API dưới `/api/v1/student/ai`, authority student, ownership từ JWT subject. Có options, paginated conversation search/list/create/update/archive/delete, paginated messages, send, generation status, replay SSE theo sequence, cancel, regenerate và feedback. Không nhận owner/role/system instruction/feature từ client làm quyền thực thi.

[Technical design](technical-design.md) có bảng wire contracts, lifecycle diagram, streaming sequence, cancellation và quota reconciliation flow. Generation đi qua PENDING → STREAMING → COMPLETED/CANCELLED/FAILED/INTERRUPTED; terminal state không bị late delta đổi ngược. Duplicate client request ID cùng payload trả lại generation cũ; payload khác trả conflict. Regenerate tạo generation mới, giữ bản cũ. Reconnect chỉ GET persisted events, không tạo inference mới.

## F. UI/UX

Workspace có lịch sử/tìm kiếm/lưu trữ/đổi tên/xóa, welcome với gợi ý IELTS thông thường, source/model selector theo quyền server, usage nội bộ và actual route của phản hồi. Markdown hỗ trợ bảng/code, bỏ raw HTML, không render ảnh và chặn URL protocol nguy hiểm. Thêm `react-markdown`/`remark-gfm` vì repository chưa có safe Markdown renderer; chỉ Main Web nhập chúng, lockfile cập nhật. Có loading/error/empty, draft recovery, partial/error state, copy, feedback, regenerate, stop, reconnect và jump latest; tự cuộn khi người dùng đang gần cuối.

Enter gửi, Shift+Enter xuống dòng; composer co giãn. Mobile drawer có focus trap/Escape/focus return và body scroll lock. Desktop, mobile, dark mode đã chụp và xem trực tiếp:

- [Welcome desktop 1366×768](screenshots/welcome-desktop.png).
- [Chat desktop 1366×768](screenshots/chat-desktop.png).
- [Chat mobile 390×844](screenshots/chat-mobile.png).
- [Chat mobile dark 390×844](screenshots/chat-mobile-dark.png).

Ảnh dùng dữ liệu QA và model giả lập, không là minh chứng chất lượng IELTS của model thương mại. Browser QA dùng student shell/auth fixtures xung quanh; Tutor API và SSE đi trực tiếp tới Spring backend và PostgreSQL test thật.

## G. Test Results

Kết quả cuối, suite counts, hashes ảnh và đường dẫn log nằm trong [verification.json](verification.json). Maven dùng JDK 21 và POM output riêng tại `D:/KLTN/.qa/spellie-phase2-build/pom.xml`, trỏ tới source/test/resources hiện tại, working directory backend. Không clean target hiện hữu. Chạy `mvn ... verify` cho Conversation + Hybrid Access + AI Router/adapters/crypto/settings/Modulith + legacy Writing/Speaking/import regression; không chạy toàn bộ test suite ngoài phạm vi.

Backend lượt cuối: **97/97 đạt**, 0 failure/error/skipped, Maven BUILD SUCCESS. Frontend đã chạy `pnpm typecheck` và `pnpm build` cho Main/Management, đều exit 0; Next output riêng `.next-tutor-build`. Playwright `playwright.tutor.config.ts`: **3/3 đạt**, không failed/skipped, dùng backend HTTP và database thật với provider loopback giả lập. `git diff --check` backend/frontend/mobile đều exit 0; Git chỉ cảnh báo LF/CRLF ở package/lockfile.

Backend kiểm thử persistence/multi-turn, ownership/role/IDOR, concurrency/idempotency, partial/cancel đóng transport, timeout/stale recovery, regenerate/feedback, context bounds, source/key header, consent/key delete/recheck, approval/model/age/global gates, quota/usage và 401/429 không fallback. Fake SSE kiểm tra OpenAI, NVIDIA, OpenRouter, Gemini và Anthropic. Browser kiểm tra CRUD/archive, streaming trước completion, refresh, stop, regenerate, Personal source, quota, 401/429, cross-user, explicit reconnect không tăng request count, unsafe Markdown, clipboard, autoscroll và keyboard/mobile/dark.

Các lỗi trung gian đã sửa: nullable usage parsing gây unboxing lỗi; race tạo hội thoại làm mất draft đang gõ; draft khi generation lỗi quá nhanh; selector lịch sử trùng tên nút tạo mới. Không cộng các lượt chạy trung gian vào tổng kiểm thử cuối và không thêm fallback giả để làm xanh test.

## H. Security Review

Mọi read/mutation/SSE scoped owner; student authority bắt buộc. Key chỉ được resolver đọc tại execution, không vào DTO/context/event/localStorage/log. Provider/model/source là preference được server kiểm tra lại; official policy giữ System Key. TLS và dedicated personal cipher tiếp tục theo Phase 1; không dùng khóa tài chính. Quota reserve trước invoke, measured usage nullable, cancel giữ reservation bảo thủ và giải phóng concurrency; không suy diễn phí provider bằng 0.

Context có system instruction riêng và typed user/assistant turns, prune theo budget, không extra summarization call. Đây là giới hạn dữ liệu/quyền, không đảm bảo model miễn nhiễm mọi prompt injection hoặc hallucination. Bounded input/output/events/subscriptions, một active generation và request idempotency giảm amplification. Stop persist terminal trước rồi disconnect provider; browser disconnect chỉ dừng đọc. Provider body/key không được trả nguyên trạng trong lỗi.

## I. Technical Acceptance Evidence

- [x] Workspace nối API, hội thoại đa lượt lưu/khôi phục, CRUD và pagination.
- [x] Streaming thực với provider giả lập; cancel, retry/regenerate và replay có kiểm thử.
- [x] Hybrid source/consent/approval/quota/usage tích hợp với Tutor.
- [x] Ownership, role, model/source validation và secret/Markdown safety có kiểm thử.
- [x] Build/typecheck, browser QA và hồi quy AI hiện hữu có log để đối chiếu.
- [x] Không đổi tài chính, không chạy giao dịch, không migrate hoặc bật production.
- [ ] Nghiệm thu Phase 2 của người quản lý dự án — chờ xem xét.
- [ ] Kiểm chứng commercial provider/key thật — chưa được cấp phép và chưa chạy.

## J. Remaining Issues and Operational Limits

Live commercial smoke test `LiveTutorProviderSmokeTests` là opt-in, chỉ chạy khi `TUTOR_LIVE_SMOKE_AUTHORIZED=I_ACCEPT_PROVIDER_COST` cùng cấu hình riêng. Đã chuẩn bị auth/model/text/stream/usage/cancel checks nhưng **không chạy**, không có chi phí hoặc khóa thương mại. Fake protocol pass không chứng minh model compatibility/account tier/region thực tế. Global/provider defaults vẫn off.

Worker dùng virtual thread trong process, durable DB claim/events và cancel watcher; chưa có distributed job queue. Process crash không resume provider stream; đọc lại generation stale quá 90 giây chuyển INTERRUPTED, giữ partial và reconcile usage. SSE subscriptions giới hạn 4/account/instance. Daily token reservation bảo thủ không tự hoàn khi cancel; measured tokens có thể unknown. Không dùng số liệu này làm hóa đơn hoặc số dư provider.

Chưa có retention purge scheduler/bulk rotation, production load test, audit accessibility thủ công đầy đủ hoặc benchmark chất lượng chuyên môn IELTS. Tuổi dùng hồ sơ Phase 1, không là xác minh danh tính độc lập. Mobile Mentor và caller AI legacy chưa chuyển hàng loạt sang BYOK. Không triển khai attachments, learning context/evidence/analytics/adaptive/tools hoặc các Copilot.

## K. Phase 3 Preparation

Điểm mở rộng hiện có là typed chat request, bounded context builder, generation metadata và shared conversation contracts. Trước Phase tiếp theo cần quyết định phạm vi dữ liệu, ownership/consent, retention và kiểm thử tương ứng; không có API/UI placeholder hoặc truy xuất learning data được bật sẵn. Rà lại dirty worktree trước khi sửa tiếp. Nhiệm vụ kết thúc ở Phase 2; chưa triển khai Phase 3 hoặc production.
