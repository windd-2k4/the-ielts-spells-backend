# Bàn giao Phase 6 — Learning Tool Calling & AI Action Engine

16/12/2026, Asia/Saigon. Phạm vi development/test theo yêu cầu đính kèm. Không tự nghiệm thu thay người dùng, kích hoạt provider thương mại, triển khai production, chuyển Phase 6.5/7 hoặc cập nhật Final.

## A. Executive Summary

Hiện thực registry đóng với 12 read tools và bốn write tools P0: `save_vocabulary`, `create_flashcard`, `create_practice_session`, `create_mistake_review`. Native tool calling nằm trong Conversation Engine và Hybrid resolver hiện có. Write call chỉ chuẩn bị preview; học viên xem, sửa, hủy hoặc xác nhận qua Backend. Thành công dựa trên receipt cùng transaction với tài nguyên thật, không dựa vào lời model.

Main Web đã đồng bộ contract và Action Cards. Từ/thẻ được kiểm tra tại Sổ từ và hàng đợi SRS hiện có; Reading practice dùng nhóm câu normalized thật, giữ nguyên passage/group, hiện số câu yêu cầu và thực tế. Mistake review là attempt mới chứa câu sai đã release, không sửa attempt gốc. P1 chưa bật và được giải trình riêng.

## B. Existing Components Reused

- `ConversationService`, `ConversationGenerationService`, SSE/history/replay, source consent/freshness và Hybrid reservation/reconciliation tiếp tục được dùng; không tạo router hay agent engine khác.
- Progress sở hữu notebook và FSRS. Adapter public `TutorVocabularyActions` gọi operation insert-if-absent bổ sung vào `StudentVocabularyApplicationService`. Operation UPSERT cũ giữ nguyên. `VocabularyStudyService.study()` chỉ đọc; không gọi `review()` thay học viên.
- Testing sở hữu published bank, owner/release/active-exam gates, group plan, persisted selections, timing, submit/grading/event pipeline. `startTutorPractice()` reuse pipeline micro practice với proposal metadata riêng, không giả FK recommendation.
- Reporting/Adaptive facades cung cấp thống kê, saved goals, mastery/evidence, graph giới hạn và recommendation/lý do đã lưu. Không sao chép thuật toán tính band/mastery/priority, không tự refresh/accept recommendation.

[Registry inventory, capability matrix, owner mapping, input/output contracts và sequence](architecture-and-contracts.md). Mỗi read có kiểm thử owner facade trong `toolAllRegisteredReadsUseActualOwnerFacadesAndDoNotChangeLearningState`; các write có integration cases riêng cùng browser flow thật.

## C. Changes and Source Preservation

Mới: native tool definitions/call buffer; LearningToolRegistry/Invoker/Runner/ActionService/Repository/Controller; public Progress/Testing adapters; migrations V142–143; shared contracts, ToolSwitch/ActionCards; QA tests và tài liệu riêng.

Mở rộng Send/Generation bằng tools flag additive, mặc định false cho chat cũ; pin actual credential qua nhiều inference; thêm source checks cho tool results và proposal revisions. Các truy vấn full-test/catalog/placement loại tutor micro-attempt để không nhận nhầm attempt có `adaptive_recommendation_id=null`. API AI chỉ đọc identity/owner và dùng owner row lock để serialize budget, không cập nhật nghiệp vụ học tập bằng SQL trong AI orchestrator.

[Baseline trước sửa](baseline.json) bao gồm source dirty/untracked; không thay baseline để che drift. [Đối chiếu SHA-256](source-preservation.json) ghi rõ file thuộc nhiệm vụ, file thiếu và biến động ngoài nhiệm vụ. Không reset/stage/commit, không clean output IDE, không thay source Management/Mobile hoặc code/config/migration tài chính. Management chỉ được build/typecheck để kiểm chứng. Không ghi vào Final; tài liệu/outputs không thuộc phạm vi băm source ban đầu.

## D. Database Changes and Compatibility

V142 thêm flags/consent vào generation; `ai_tool_actions`, `ai_tool_action_audit`, `ai_tool_inferences`; constraints, expiry/claim fields, unique confirmation/canonical/proposal indexes, RLS và revoke direct anon/authenticated. Không sửa migration cũ.

Lượt PostgreSQL đầu phát hiện conversation-delete FK có thể null conversation trước khi generation FK xử lý. V142 đã applied nên giữ nguyên; V143 thêm direct generation FK để null đúng generation link. Kiểm thử xác nhận xóa chat giữ card/receipt và gỡ generation link. Chưa áp dụng migration vào database vận hành.

Thêm env `AI_TUTOR_TOOLS_ENABLED`, `AI_TUTOR_DISABLED_TOOLS`, `AI_TUTOR_NATIVE_TOOL_MODELS`; ví dụ không chứa khóa thật. Master switch không tự bật inference: mỗi Send vẫn tools=false trừ khi người học opt-in và consent đúng provider. Unknown/custom model không được tự suy capability.

Rollback giữ bảng/receipt và authorization; có thể tắt tool switch. **Không đổi thẳng về binary cũ chưa tương thích**: cần giữ context/freshness compatibility và các bộ lọc tutor micro-attempt trong delivery/catalog/placement. Không xóa/null history/digest, gán recommendation FK giả hoặc sửa migration applied để né kiểm tra. Chưa diễn tập rollback production.

## E. API Contracts

Prefix `/api/v1/student/ai`, JWT subject là owner, authority student. Mutation thêm permission `identity.profile.self.update`.

- GET `/tutor/tools?conversationId=...`: registry, capability của model/source thực tế, collections của chính học viên.
- GET `/generations/{id}/tool-actions`, GET `/tool-actions/{id}`: trạng thái, nguồn/freshness và receipt đã kiểm tra quyền.
- POST `/tool-actions/{id}/confirm`: `{requestId, revision}`, 200 receipt/current action hoặc 202 EXECUTING.
- POST `/tool-actions/{id}/cancel`: `{revision}`; POST `/tool-actions/{id}/revise`: `{revision, arguments}` tạo proposal mới và vô hiệu xác nhận cũ.
- Send hiện có thêm `toolsEnabled`; Generation trả additive flag cùng actual source/provider/model/usage.

403 cho authority/consent/policy; 404 cho nguồn/action ngoài quyền; 409 cho revision/expiry/state/source thay đổi; 422 cho schema/tool/budget; 429 quota/loop limit. Không có execute-by-name endpoint hoặc cờ confirmed do model quyết định. [Contract chi tiết](architecture-and-contracts.md#http-contract).

## F. UI/UX

Action Card hiện word/meaning/example/collection hoặc Reading title/requested versus actual count/time suggestion; phân biệt nội dung AI/learner với thẻ đã lưu. Từ trùng được giữ nguyên. Edit tạo preview mới; expiry/cancel/FAILED/EXECUTING/REQUIRES_RECONCILIATION có trạng thái riêng. Double click được chặn trên client và serialize tại Backend.

Confirmation không gọi thêm AI. Nếu mất HTTP response sau commit, UI tải actual receipt và xóa cảnh báo mạng cũ khi đã xác minh SUCCEEDED. Refresh/replay/regenerate không thực hiện lại write. Link tài nguyên được dựng từ kind/UUID và route cố định, không dùng URL model tự viết.

Chế độ tools thu gọn các nút phân tích/hồ sơ vào disclosure để dành chỗ cho preview; ordinary chat giữ bố cục điều khiển cũ. Có keyboard focus khi edit, touch targets, mobile/dark và không tràn ngang. Selectors consent của browser tests cũ được định danh theo nhãn để không nhầm công tắc tools; không bỏ assertions.

Ảnh QA dùng fixture tổng hợp và fake provider, không phải dữ liệu vận hành: [preview từ](screenshots/tool-vocabulary-preview.png), [receipt](screenshots/tools-vocabulary-receipt.png), [Sổ từ thật](screenshots/tools-notebook-saved.png), [practice preview](screenshots/tools-practice-preview.png), [kết quả nộp bài](screenshots/tools-practice-result.png), [mobile](screenshots/tools-mobile.png), [dark](screenshots/tools-mobile-dark.png), [nguồn bị thu hồi](screenshots/tools-source-denied.png).

## G. Test Results

| Kiểm chứng | Kết quả |
| --- | --- |
| Focused Phase 6 + module boundary | 34/34 ở lượt accepted; sau đó 6/6 native parser tests và 3/3 registry tests đạt, gồm hardening mới |
| Backend unique across accepted snapshots | 250 ca duy nhất đạt, không failure/skipped; không cộng lặp các lần chạy |
| Selected regression cuối | 216/216 đạt: Hybrid, conversations/context/Adaptive, SRS, placement, Reading/catalog, AI transports/evaluators và module boundaries |
| Browser actual owner services | 4/4, không failed/skipped/flaky; gồm actual human submit và lost confirmation response |
| Main/Management typecheck/build | Đạt; compact UI mới còn được kiểm tra TypeScript trong build Main production thành công |
| Whole-source verify | BLOCKED bởi GoalGapBrowserTests constructor mismatch, không dùng test exclusion |
| Finance/live provider/deployment | Không thay đổi tài chính; không giao dịch live, không commercial inference, không deployment |


Các log phát triển được giữ, không xóa lỗi để chỉ trình bày lượt xanh: lỗi FK/budget, repeated read result, fixture rotation consent, fixture human-answer JSON, parser-test syntax, Node allocation failure, Docker unavailable và selector Reading sai. Đã sửa đúng contract/implementation hoặc tách build/browser; không tăng timeout/bỏ assertions. Browser cuối retries=0 và không flaky. Đây là kiểm chứng chức năng trên máy development, không phải benchmark/SLA.

Toàn source `verify` vẫn bị chặn tại helper `GoalGapBrowserTests.java:85`: factory truyền một `JdbcTemplate`, constructor cần thêm `AdaptiveRecommendationEngine`. Helper ngoài phạm vi đã có trong baseline và được giữ nguyên. POM all-source không có testExcludes; các lượt chọn source có danh sách dương công khai. Không tuyên bố root/whole-checkout verify đã xanh.

Commands đã chạy và log được chốt trong [verification.json](verification.json), gồm isolated all-source verify, focused/selected tests, `pnpm typecheck`, `pnpm build`, local production Main build, `pnpm exec playwright test --config playwright.tutor-tools.config.ts`. JVM/build/browser chạy theo thứ tự; browser fixture là opt-in test class và không nằm trong main artifact.

## H. Security Matrix

| Điều kiện | Bảo đảm / bằng chứng |
| --- | --- |
| Chưa xác nhận, cancel, expired, edit revision cũ | Không có domain write; preview/revision/expiry integration tests và UI |
| Double/concurrent confirm, retry/mất response | Một tài nguyên; durable receipt; 5 concurrent calls + actual UI network-fault test |
| Owner operation lỗi sau INSERT | Card/topic và success receipt rollback; retry bằng preview mới |
| Execution claim hết lease | REQUIRES_RECONCILIATION, không tự chạy lại; mô phỏng claim, không tuyên bố kill-process production test |
| Khác owner / teacher authority | 404/403, không lộ arguments hoặc cho confirm |
| Model giả tool, ownerId, SQL/priority field, Markdown JSON | Registry/schema/native parser từ chối hoặc không dispatch; không có arbitrary execution tools |
| Duplicate/trailing/nonobject/oversized args, sai fragment type/index | Transport tests kiểm tra complete native frames; không dispatch metadata dở dang |
| Nguồn cập nhật/thu hồi, active root exam | STALE/DENIED, ẩn dữ liệu cũ, chặn replay/confirmation; repreview chỉ từ nguồn còn hợp lệ |
| Personal/System, rotate credential, unsupported model | Actual source/version pin; không fallback ngoài consent; unsupported model vẫn chat thường |
| Consent, approval, provider 401/429, quota | Reuse Hybrid policy/reservation/reconciliation; không reserve inference cho confirm |
| Mastery, FSRS, grading, official reasons | Read không đổi nghiệp vụ; write không tự rate/chấm; chỉ human submit đi qua pipeline chấm thật |
| Secret và model-generated success | Metadata/audit không chứa key; UI chỉ báo hoàn tất từ Backend receipt |

Prompt/data separation được kiểm thử ở cấp phần mềm. Fake provider không đo khả năng chống prompt injection hoặc chọn tool của model thương mại.

## I. Acceptance Checklist

P0 có tài nguyên thật, preview/edit/cancel/confirm và receipt, owner services, source gates, concurrency/rollback, refresh/regenerate safety, UI và kiểm chứng trong phân hệ tương ứng. Read tools không tạo attempts/recommendation/mastery/FSRS. Native commercial capability được đối chiếu tài liệu, chưa kích hoạt/probe inference thật.

P1 `bookmark_question`, `start_vocabulary_review`, `start_speaking_practice`, `save_study_plan` chưa đăng ký/hiển thị và không tính là đã hoàn thành. Không tự tuyên bố toàn bộ thiết kế không còn giới hạn hoặc người dùng đã nghiệm thu. Quyết định nghiệm thu dựa vào phạm vi và các mục J bên dưới.

## J. Remaining Issues

- Whole-source verify bị helper GoalGap cũ chặn; không tự sửa phần việc ngoài phạm vi.
- Practice/mistake review chỉ Reading, current published normalized whole groups 1..40 câu. Không tạo đúng số câu tùy ý bằng cách cắt nhóm; version cũ không còn current publish có thể không tạo lượt ôn mới.
- Definitions, instructions và dữ liệu cùng chia budget. Context dài có thể bị từ chối khi bật native tools; không tăng trần 14,000 bytes hoặc cắt nguồn âm thầm. Cần yêu cầu/phạm vi nhỏ hơn.
- Tối đa 3 inference/6 calls/2 write proposals ban đầu; mỗi inference dùng quota; chưa có tokenizer chính xác hay latency/p95 benchmark. Snapshot queue có checkedAt; không cam kết freshness theo giây.
- Transaction rollback, retry receipt, lost HTTP response và expired-claim simulation đã kiểm chứng; chưa diễn tập kill-process/restart/rollback production, distributed external compensation hoặc exactly-once toàn hệ thống.
- Reconciliation thủ công cho outcome unknown; chưa có retention job hay full operational reconciliation console. Xóa chat không đồng nghĩa xóa business resource/audit.
- Chưa đánh giá model thương mại hoặc human IELTS learning outcomes. Dataset 20 tình huống chỉ ghi kỳ vọng và assertions phần mềm; actual model behavior/quality score vẫn null.
- P1 hoãn có chủ đích: review UPSERT hiện có không phải bookmark chung an toàn; vocabulary review chưa có durable session model; Speaking có service nhưng chưa có proposal identity/session-lifecycle adapter; chưa có study-plan owner model phù hợp. [Khảo sát từng P1](architecture-and-contracts.md#p1-chưa-bật).

## K. Phase 6.5 Preparation

[Checklist chuẩn bị riêng](next-phase-preparation.md), [dataset](quality-evaluation-dataset.json) và [tài liệu kỹ thuật phục vụ khóa luận](learning-tool-calling-technical-report.md) đã có. Các tài liệu không thay thế đánh giá model/human hoặc cấp quyền triển khai tiếp. Không hiện thực Phase 6.5/7, không cập nhật Final.
