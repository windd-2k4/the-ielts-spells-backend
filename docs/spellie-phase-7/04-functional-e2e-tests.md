# Functional E2E verification — rc6

Các phiên dưới dùng backend và PostgreSQL thật trong môi trường disposable, provider cục bộ để điều khiển protocol/lỗi. Auth và portal shell tổng hợp được ghi rõ, không thay business API bằng phản hồi giả. Mỗi suite có fixture riêng cùng source rc6; không trình bày chúng như một phiên người dùng liên tục. Full Maven và browser là các lệnh riêng.

## Workflow A — Hybrid AI Access

- Điều kiện/input: Học viên tổng hợp, connection fake-loopback, provider/model chỉ được duyệt trong fixture.
- Các bước đã định: Mở Settings → nhập/test key giả → consent → chọn Personal → inference → actual source/usage → disable/delete → yêu cầu tiếp theo.
- Mong đợi: Owner connection được mã hóa, capability/consent gate trước network, usage ghi actual source, revoke chặn lần tiếp theo.
- Backend evidence: `HybridAiAccessIntegrationTests#actualPersonalInferenceTracksProviderModelSourceAndUsage(CapturedOutput)` → **PASSED**.
- Browser suite: `hybrid` → **PASSED**.
- Giới hạn: Đăng nhập là auth shell tổng hợp; không kiểm định IdP/credential thương mại.

- Actual run: `pnpm exec playwright test --config D:\KLTN\.qa\spellie-phase7\playwright.phase7-hybrid.config.ts`; exit=0, backend exit=0; log `.qa/spellie-phase7/rc6-browsers/hybrid/playwright.log`.
  - PASSED: `hybrid-ai-access.spec.ts:41#student connections persist, use actual personal credential, revoke and delete []`
  - PASSED: `hybrid-ai-access.spec.ts:75#AI administration configures hybrid policies and shows real usage metadata []`

## Workflow B — AI Tutor Conversation

- Điều kiện/input: Học viên tổng hợp, server Spring/PG thật và SSE provider cục bộ.
- Các bước đã định: Tạo hội thoại → gửi/hỏi tiếp → stream → Stop → regenerate → ngắt kết nối → mở lại lịch sử/events → đếm inference.
- Mong đợi: Partial/status bền vững; generation mới cho regenerate; replay không gọi inference trùng.
- Backend evidence: `ConversationIntegrationTests#realStreamingMultiTurnPersistenceAndUsage(CapturedOutput)` → **PASSED**.
- Browser suite: `tutor` → **PASSED**.
- Giới hạn: Browser stream trực tiếp, auth/portal shell là fixture; actual child-JVM recovery ghi riêng ở 09.

- Actual run: `node D:/KLTN/.qa/spellie-phase7/rc6/repositories/the-ielts-spells-frontend/node_modules/@playwright/test/cli.js test --config D:\KLTN\.qa\spellie-phase7\playwright.phase7-rc6-tutor.config.ts`; exit=0, backend exit=0; log `.qa/spellie-phase7/rc6-browsers/tutor/playwright.log`.
  - PASSED: `tutor-workspace.spec.ts:34#ordinary multi-turn chat, direct live SSE, persistence, cancellation, regeneration and responsive workspace []`
  - PASSED: `tutor-workspace.spec.ts:88#Personal consent, provider 401/429, internal quota and cross-user access []`
  - PASSED: `tutor-workspace.spec.ts:126#disconnect recovery reads persisted events without another AI request []`

## Workflow C — Context-aware Mistake Explanation

- Điều kiện/input: Bài Reading tổng hợp đã graded, nguồn công bố; Listening/Writing/Speaking có student projection được phép xem.
- Các bước đã định: Mở kết quả → Ask Spellie câu sai → resolve context → giải thích/reference → nguồn/offset → đổi câu → refresh → kiểm tra publication/owner.
- Mong đợi: Context/evidence từ nguồn thuộc owner; nguồn bị thu hồi/đang thi bị chặn trước provider và replay.
- Backend evidence: `LearningContextIntegrationTests#contextReadingEvidenceAndFollowUpUseSameEngine` → **PASSED**.
- Browser suite: `context` → **PASSED**.
- Giới hạn: Bài graded đầu vào được seed làm điều kiện trước, không phải ghi hình người dùng làm toàn bài. Human-submit pipeline được kiểm tra riêng trong E/F và backend.

- Actual run: `node D:/KLTN/.qa/spellie-phase7/rc6/repositories/the-ielts-spells-frontend/node_modules/@playwright/test/cli.js test --config D:\KLTN\.qa\spellie-phase7\playwright.phase7-rc6-context.config.ts`; exit=0, backend exit=0; log `.qa/spellie-phase7/rc6-browsers/context/playwright.log`.
  - PASSED: `tutor-context.spec.ts:52#Reading review, exact evidence, follow-up, question switch and workspace refresh []`
  - PASSED: `tutor-context.spec.ts:77#Listening transcript without timestamps, Writing and Speaking published feedback []`
  - PASSED: `tutor-context.spec.ts:94#Mistake Notebook opens the original wrong question in the shared Tutor []`
  - PASSED: `tutor-context.spec.ts:105#Context ownership, forged mode, Personal policy, provider failures, quota and Stop []`

## Workflow D — Personal Learning Analysis

- Điều kiện/input: Dữ liệu bài làm tổng hợp có correct/incorrect/unknown; owner thiếu dữ liệu riêng.
- Các bước đã định: Mở analysis → chọn range → đối chiếu API/dữ liệu → consent/chat → no-data/zero → owner/range/error recovery.
- Mong đợi: Biểu đồ và card dùng cùng sample; accuracy có trọng số; unknown không thành 0; authorization được recheck.
- Backend evidence: `LearningAnalysisIntegrationTests#analysisCountsUnknownSeparatelyAndUsesWeightedQuestionAccuracy` → **PASSED**.
- Browser suite: `analysis` → **PASSED**.
- Giới hạn: Không đo khả năng diễn giải thống kê của model commercial.

- Actual run: `pnpm exec playwright test --config D:\KLTN\.qa\spellie-phase7\playwright.phase7-analysis.config.ts`; exit=0, backend exit=0; log `.qa/spellie-phase7/rc6-browsers/analysis/playwright.log`.
  - PASSED: `tutor-analysis.spec.ts:28#structured analysis matches real API, source navigation and consent-gated chat []`
  - PASSED: `tutor-analysis.spec.ts:51#range, empty versus zero, mobile and dark states retain backend metrics []`
  - PASSED: `tutor-analysis.spec.ts:64#ownership, role and unsupported range denied; loading and recoverable request failure []`

## Workflow E — Adaptive Learning

- Điều kiện/input: Actual Reading submission và mastery/recommendation của owner module hiện hữu; không giả giá trị mastery.
- Các bước đã định: Mở KC/mastery/reason/graph → AI giải thích → mở practice → người dùng submit → owner cập nhật mastery → regenerate fresh context.
- Mong đợi: AI đọc persisted values/reason, không đổi thuật toán/priority; freshness dựa thay đổi có ý nghĩa và quyền nguồn.
- Backend evidence: `AdaptiveTutorIntegrationTests#adaptiveOwnerActivityChangesMasteryThroughExistingEventMechanism` → **PASSED**.
- Browser suite: `adaptive` → **PASSED**.
- Giới hạn: Không xem graph là tiên quyết bắt buộc hoặc mastery là xác suất tăng band đã được chứng minh.

- Actual run: `pnpm exec playwright test --config D:\KLTN\.qa\spellie-phase7\playwright.phase7-adaptive.config.ts`; exit=0, backend exit=0; log `.qa/spellie-phase7/rc6-browsers/adaptive/playwright.log`.
  - PASSED: `tutor-adaptive.spec.ts:31#actual mastery, evidence, scoped graph, official reason and System multi-turn []`
  - PASSED: `tutor-adaptive.spec.ts:53#empty state, switch Reporting, Personal source, mobile dark and error recovery []`
  - PASSED: `tutor-adaptive.spec.ts:66#existing practice navigation and actual submission update mastery; regenerate uses fresh context []`
  - PASSED: `tutor-adaptive.spec.ts:81#ownership and authority, quota, then revoked source cannot replay or regenerate []`

## Workflow F — Learning Tool Calling

- Điều kiện/input: Tool registry hiện hữu, native fake transport, actual vocabulary/Reading owner services và PG.
- Các bước đã định: Yêu cầu lưu từ → preview → chỉnh sửa/hủy/xác nhận → Notebook → Flashcard/new queue → Reading practice/human submit → mistake review → retry/refresh/receipt.
- Mong đợi: Không write trước confirm; không inference khi confirm; duplicate giữ một tài nguyên; ordinary JSON/regenerate không tự dispatch/write.
- Backend evidence: `LearningToolIntegrationTests#toolDoubleAndConcurrentConfirmationsCreateOneResourceAndRetriesReturnTheDurableReceipt` → **PASSED**.
- Browser suite: `tools` → **PASSED**.
- Giới hạn: Các “expired/unknown claim” fixture không được gọi là process-kill testing; actual JVM kill riêng.

- Actual run: `node D:/KLTN/.qa/spellie-phase7/rc6/repositories/the-ielts-spells-frontend/node_modules/@playwright/test/cli.js test --config D:\KLTN\.qa\spellie-phase7\playwright.phase7-rc6-tools.config.ts`; exit=0, backend exit=0; log `.qa/spellie-phase7/rc6-browsers/tools/playwright.log`.
  - PASSED: `rc6/repositories/the-ielts-spells-frontend/e2e/tutor-tools.spec.ts:27#real vocabulary preview, keyboard edit, cancel, confirm, refresh receipt and ordinary regeneration []`
  - PASSED: `rc6/repositories/the-ielts-spells-frontend/e2e/tutor-tools.spec.ts:48#flashcard uses real new queue; Personal source, expiry, mobile dark, and read-only tools []`
  - PASSED: `rc6/repositories/the-ielts-spells-frontend/e2e/tutor-tools.spec.ts:57#actual Reading micro practice and mistake review preserve groups, ownership and source release []`
  - PASSED: `rc6/repositories/the-ielts-spells-frontend/e2e/tutor-tools.spec.ts:71#denied source and forged cross-user confirmation do not create resources []`
  - PASSED: `phase7-tools.spec.ts:7#Phase 7 real Tutor responsive primary content, keyboard and dark review []`

## Workflow G — Official Assessment Protection

- Điều kiện/input: Self, assignment, placement, staff retry/import được tạo bằng source/owner paths trong test; exact approved local provider.
- Các bước đã định: Self Writing/Speaking Personal eligible → queued worker → official/assigned System → placement → import → forged mode → bỏ display link → kiểm tra actual source/grade/publication.
- Mong đợi: Server origin/binding quyết định System-only; client hint và Personal preference không đổi official; không sửa rubric/điểm.
- Backend evidence: `ExistingAiMigrationIntegrationTests#migrationEPlacementBindingIsAuthoritativeAndUsesSystemDespiteSelfPreference` → **PASSED**.
- Browser suite: `server integration only` → **NOT_RUN_FULL_UI_SEQUENCE**.
- Giới hạn: Đã chạy server integration/worker E2E, không có một browser script duy nhất đi toàn bộ Writing–Speaking–Placement–Import.


## Workflow H — Mobile Hybrid Access

- Điều kiện/input: Flutter QA shell nạp cùng owner tổng hợp; production widgets/API client; không dùng normal-entry APK làm QA web shell.
- Các bước đã định: Mở preferences/source/model/quota → Mentor gửi request thật → kiểm tra Personal response → quota rejection → rollout off → kiểm tra localStorage không có key rõ giả.
- Mong đợi: UI giữ actual source, lỗi không biến thành phản hồi giả; rollout off không spend System. Provider-error mapping có Flutter unit/widget assertions riêng.
- Backend evidence: `ExistingAiMigrationIntegrationTests#migrationAPersonalIsOwnerBoundAndDoesNotUseOtherAccountKey` → **PASSED**.
- Browser suite: `migration` → **PASSED**.
- Giới hạn: Flutter Web/Chrome có semantics; normal Android APK build riêng. Physical Android/iOS, real login và commercial provider runtime NOT_RUN.

- Actual run: `node D:\KLTN\.qa\spellie-phase7\rc6\repositories\the-ielts-spells-frontend\node_modules\@playwright\test\cli.js test --config D:\KLTN\.qa\spellie-phase7\playwright.phase7-rc6-migration.config.ts`; exit=0, backend exit=0; log `.qa/spellie-phase7/rc6-browsers/migration/playwright.log`.
  - PASSED: `rc6/repositories/the-ielts-spells-frontend/e2e/ai-migration.spec.ts:30#Main separates data consent, persists source and records actual personal inference []`
  - PASSED: `rc6/repositories/the-ielts-spells-frontend/e2e/ai-migration.spec.ts:52#Mobile Flutter settings reads the same live account source model and quota []`
  - PASSED: `rc6/repositories/the-ielts-spells-frontend/e2e/ai-migration.spec.ts:62#Management shows actual inference metadata and rollback preserves Personal choice []`
  - PASSED: `rc6/repositories/the-ielts-spells-frontend/e2e/ai-migration.spec.ts:81#Mobile displays blocked Personal after rollback and another owner has no connection []`
  - PASSED: `phase7-migration.spec.ts:8#Phase 7 Flutter Mentor actual Personal source, quota and rollout failure []`

## UI review và build

Actual screenshot index: `11-final-ui-evidence/index.json`. Viewports bắt buộc 1440,1366,768,390 được ghi bằng kích thước ảnh; keyboard Tab/Enter và editor focus trong browser assertions; dark/light dựa UI thực. Không dùng ảnh thiết kế hoặc AI-generated mockup. Loading, no-data, source denied, provider/quota failures, cancellation, confirmation và receipts có các assertion tương ứng; phần không có ảnh/assertion không tự đánh dấu đạt.

| Lệnh / nhóm | Trạng thái | Log |
|---|---|---|
| frontend-typecheck | PASSED | `.qa/spellie-phase7/frontend-typecheck.log` |
| frontend-unit-tests | PASSED | `.qa/spellie-phase7/frontend-unit-tests.log` |
| main-production-build | PASSED | `.qa/spellie-phase7/main-production-build.log` |
| management-production-build | PASSED | `.qa/spellie-phase7/management-production-build.log` |
| flutter-analyze | PASSED | `.qa/spellie-phase7/flutter-analyze.log` |
| flutter-tests | PASSED | `.qa/spellie-phase7/flutter-tests.log` |
| flutter-android-normal-apk | PASSED | `.qa/spellie-phase7/flutter-android-normal-apk.log` |
| flutter-devices | PASSED | `.qa/spellie-phase7/flutter-devices.log` |

Main/Management/Flutter tests/build chạy serial để tránh tranh chấp RAM. Backend output được tách khỏi IDE target. Next generated inputs và Flutter build metadata được lưu theo stage; mọi biến đổi source/config ngoài baseline phải đọc trong `02`/`03`, không bỏ qua source drift. Existing browser specs giữ assertions; external Phase 7 wrappers bổ sung responsive và Flutter Mentor probes.

Việc auth shell cho phép mở một route trong QA không chứng minh production login. Android APK debug dùng `lib/main.dart`, không phải test entry; chưa ký release/distribute và chưa cài trên thiết bị người dùng.
