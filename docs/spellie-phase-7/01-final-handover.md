# Phase 7 — Final handover

## A. Executive Summary

Phase 7 tập trung QA, hardening và bàn giao; feature freeze giữ nguyên. Full backend rc6 **PASSED**: 1456 detected, 979 executed, 979 passed, 0 failed, 0 errors, 477 skipped. Browser: **PASSED**. Đây là hồ sơ để chủ dự án xem xét, không tự nghiệm thu hoặc xác nhận production ready.
Tỷ lệ backend đạt trên detected: 67.24%; trên executed: 100.00%. Đây không phải tỷ lệ yêu cầu được kiểm thử hoặc chất lượng IELTS; requirement coverage đọc từng hàng RTM với trạng thái/giới hạn riêng.

Baseline source digest: `556a8f44194c2a1ecf384a2989c693336ff762cc7bc13c19be27a5aefb28630a`. Branch/commit/dirty/untracked, file hashes, concurrent drift và artifact hashes ở [02-release-baseline.json](02-release-baseline.json). Snapshot thực: `D:/KLTN/.qa/spellie-phase7/rc6/repositories/`. Source test/build được giữ riêng, không reset worktrees hoặc đụng IDE target.

## B. Existing Components Reused

Tái sử dụng Hybrid resolver/consent/capability/quota, durable conversation/SSE, authorized learning context/evidence, reporting/adaptive owner facades và tool registry/action receipt. Giữ nguyên normal learning submission, scoring/rubric/publication, mastery/recommendation/FSRS và mọi luồng tài chính thật.

## C. Changes

Product hardening trong dictionary và chọn nguồn/model Tutor. Dictionary: hai public LLM fallback mặc định off; local/cache vẫn hoạt động; input bound; process-local online admission/kill switch; bỏ LibreTranslate retry trùng; log/error redaction và structured text validation. Test-only thêm guard/public integration, JDBC/JVM/pool metrics, QA server và actual owned child-JVM kill/restart. Test component scan được cô lập trong NonFinancialIntegrationApplication; không thêm test endpoint vào JAR. Tutor giữ nguồn/model đã chọn khi options cập nhật hoặc bị thu hồi, không tự chuyển sang System/model khác. Có 6 unit regression và browser kiểm tra selection.source trong POST. External wrappers bổ sung QA; không sửa UI tài chính.

Danh sách 14 source files thuộc task ở `02`. Mọi thay đổi đồng thời ngoài task được giữ; không quy công cho Phase 7 hoặc gán kết quả rc6 cho source phát sinh sau capture.

## D. Database Migration

Không có SQL/migration mới hoặc sửa applied migration trong Phase 7. Rà soát V137–V151; full Flyway integrity test chạy migrate/validate/migrate-again trên PostgreSQL disposable. Một số learning integration dùng bootstrap phi tài chính cũ; schema scope và actual test IDs ở `03`. Rollback review/runbook nằm trong [09](09-recovery-and-rollback.md); không Flyway repair hoặc downgrade production.

## E. API Contracts

Giữ business routes/DTO/roles. Public dictionary miss không tự gọi LLM mặc định. Lookup/suggest bound 120 ký tự; translate 3000. Online disabled: 503 `DICTIONARY_ONLINE_DISABLED`; rate/concurrency: 429 `DICTIONARY_ONLINE_LIMIT`; unavailable translation: sanitized 503 `TRANSLATION_UNAVAILABLE`. Defaults: `app.dictionary.public-ai-fallback-enabled=false`, `public-online-enabled=true`, `public-online-requests-per-minute=30`, `public-online-concurrent-requests=2`. Đây là admission mỗi process, không provider quota. Không đổi shared financial APIs/config.

## F. UI/UX

[04-functional-e2e-tests.md](04-functional-e2e-tests.md) ghi actual workflows A–H, mức UI/server coverage và auth/provider fixtures. [11-final-ui-evidence](11-final-ui-evidence/) lưu ảnh thật/index/hash, responsive/light-dark/keyboard/primary content. Main/Management production builds và Flutter normal-entry APK khác với Flutter QA web shell; không suy build thành device runtime pass.

## G. Test Results

[03-verification.json](03-verification.json) là ledger chính: command, exit, mọi backend/browser/Flutter identifier, skipped reasons và logs. Lệnh cuối backend: `mvn -B -f .qa/spellie-phase7/backend-rc6/pom.xml "-DargLine=-Xmx512m -Dspring.test.context.cache.maxSize=1" verify`. Không test includes/excludes. Production classes đã compile trong cùng candidate trước đó, final goal dùng Maven incremental; toàn bộ test source compile và all tests discovery, Flyway/Modulith, package/repackage đều nằm trong cùng final goal. Không ghép focused runs thành full verify.

| Nhóm client | Trạng thái |
|---|---|
| frontend-typecheck | PASSED |
| frontend-unit-tests | PASSED |
| main-production-build | PASSED |
| management-production-build | PASSED |
| flutter-analyze | PASSED |
| flutter-tests | PASSED |
| flutter-android-normal-apk | PASSED |

Whole-run skips được giữ đúng denominator:

- `AdaptiveStudioBrowserQaTests`: 23; xem reason từng identifier trong `03`.
- `GoalGapBrowserTests`: 23; xem reason từng identifier trong `03`.
- `ExistingAiMigrationBrowserTests`: 58; xem reason từng identifier trong `03`.
- `HybridAiBrowserTests`: 18; xem reason từng identifier trong `03`.
- `AdaptiveTutorBrowserTests`: 67; xem reason từng identifier trong `03`.
- `LearningAnalysisBrowserTests`: 49; xem reason từng identifier trong `03`.
- `LearningContextBrowserTests`: 35; xem reason từng identifier trong `03`.
- `LearningToolBrowserTests`: 92; xem reason từng identifier trong `03`.
- `Phase7QaServerTests`: 92; xem reason từng identifier trong `03`.
- `TutorBrowserTests`: 14; xem reason từng identifier trong `03`.
- `SepayEInvoiceSandboxIntegrationTest`: 4; xem reason từng identifier trong `03`.
- `LiveTutorProviderSmokeTests`: 2; xem reason từng identifier trong `03`.

Các browser host opt-in có inherited test methods nên số JUnit skip lớn không phải số scenario AI khác nhau. Browser chạy riêng không làm biến đổi số liệu full Maven. SePay live sandbox và commercial smoke không được chạy; không có cost authorization cho inference thương mại.

Recovery/load thực thi trên rc5 với mọi input backend byte-identical rc6, theo component-evidence-binding.json; không gán thành một lượt chạy lại JVM/load mới. Actual JVM recovery: PASSED, partial preserved, reservation EXPIRED, duplicate=0, chờ stale window 90 giây thật. Performance: read 1/10/25 VU không lỗi trong phiên ngắn; controlled completed=20, cancel=11, quota=2 sau phân loại; p95 ở 10 VU ~27.6s. Không có SLA/capacity pass. Dataset 63 case, commercial/human evaluation 0; response/score null. Chi tiết [06](06-performance-evaluation.md), [07](07-ai-quality-evaluation.json), [09](09-recovery-and-rollback.md).

Compilation provenance: 793 production Java inputs của rc6 đã compile toàn bộ trong bước chuẩn bị cùng candidate; final verify tái sử dụng class up-to-date và compile lại 151 test inputs. Đây là incremental official verify, không phải clean build. Log compile gốc và final được lưu; không có source/test exclusion.

Unit client: Main **47**, Management **22**, Flutter **131**; browser final selected **26**, đều PASSED. RTM **45** yêu cầu: 42 PASSED, 1 MEASURED, 1 REVIEWED, 1 NOT_RUN. Chưa thực thi commercial/human quality. Kiểm tra hồ sơ và XLSX đã lưu: `logs/handover-validation.json`; preview/reopen evidence: `logs/workbook-verification/`.

## H. Security Review

[05-security-evaluation.md](05-security-evaluation.md) phân biệt assertions đã chạy với source review và production gates. Source LLM integration vẫn 11/13; hai public gaps default off, không fake guest/student hoặc implicit Personal→System spend. Official server binding, exact data consent, credential rotation/revocation, source authorization, action confirmation/idempotency có test riêng. Không tuyên bố chống mọi commercial prompt injection hoặc redaction tuyệt đối.

## I. Acceptance Checklist

[14-final-acceptance-checklist.md](14-final-acceptance-checklist.md) tách Development Acceptance, Thesis Demonstration Readiness, Production Readiness. Trạng thái test không phải quyền triển khai. Chủ dự án/giảng viên ký duyệt; production gates chưa đủ. RTM: [10-requirements-traceability.xlsx](10-requirements-traceability.xlsx), liên kết 45 yêu cầu tới thiết kế/code/tests/evidence/status.

## J. Remaining Issues

[15-known-limitations.md](15-known-limitations.md): commercial quality/expert review, device runtime, realistic staging load/query plans, actual IdP, retention/KMS/backup/restore, unknown-write crash/production rollback chưa xác minh. Hiệu năng local controlled còn chậm. Các lỗi capture/compile/setup và phát hiện nguồn UI của candidate trước rc6 được giữ ở `02`, không che source drift hoặc tính vào kết quả final.

## K. Kết thúc và điều kiện vận hành

Bàn giao phạm vi Phase 7, không mở Phase tiếp theo, tool P1 hoặc thuật toán mới. [12-thesis-synchronization.md](12-thesis-synchronization.md) cung cấp Markdown Chương 1–5 và mapping rubric thứ cấp; [13-defense-demo-script.md](13-defense-demo-script.md) là kịch bản demo có công bố fixture/giới hạn. Không sửa Word Final. Không commit/reset/clean, thay tài chính, gửi credential hay deploy production. Quyết định nghiệm thu và các quyền vận hành tiếp theo thuộc chủ dự án.

Artifact inspection: `logs/packaging-verification.json` ghi SHA-256 JAR/APK; executable JAR không chứa Phase7 test helpers hoặc NonFinancial test bootstrap. APK debug dùng lib/main.dart; không cài thiết bị hoặc ký release.
