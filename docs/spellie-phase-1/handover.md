# Bàn giao Phase 1 — Hybrid AI Access

Ngày 15/12/2026, Asia/Saigon. Phase 0 đã được người dùng nghiệm thu. Báo cáo này chỉ bàn giao Phase 1; không tự triển khai Phase 2.

## A. Executive Summary

Đã bổ sung nền tảng Hybrid AI Access trong module aimentor và mở rộng AI Router hiện có: personal connections, credential resolver, bốn source policies, consent/preferences, credential-scoped execution, quota/usage và admin controls. Main Web có trang Kết nối AI; Management Web mở rộng trang quản trị AI hiện tại. Luồng kiểm tra kết nối dùng API/backend/provider thật theo cấu hình; trong kiểm thử chỉ dùng provider giả lập loopback được ghi rõ.

## B. Existing Components Reused

AiProviderRouter, AiModelClient và adapters, AiSettingsService/operating policy, JWT authorities, ApiError/CodedApiException, JDBC/Flyway/PostgreSQL Testcontainers, NonFinancialIntegrationApplication, frontend apiFetch/shared contracts/design tokens/Phosphor, student shell và AiSettingsPage. Không tạo AI Engine thứ hai, không thay plan/payment activation và không mở BYOK hàng loạt cho caller cũ.

## C. Changes

Backend: `aimentor/application/access`, `infrastructure/access`, `presentation/access`; shared.ai scoped credential execution, nullable provider token usage và Retry-After metadata. Frontend: shared `ai-access.ts`, Main `features/ai-connections` và `/student/settings/ai-connections`, liên kết trong SettingsSidebar; Management `AiHybridAccessPanel` là tab trong AI settings hiện có. Mobile không thay đổi, Mentor contract cũ giữ nguyên.

Đã khảo sát lại trạng thái và hash của các tệp thay đổi so với Phase 0 trước khi sửa. Thay đổi hiện hữu ở Adaptive Learning/placement/Reading/contracts được giữ, không reset/reformat/overwrite; việc thêm export shared contract chỉ bổ sung dòng mới. Baseline đầu Phase 1 và báo cáo so hash cuối giúp nhận diện source drift ngoài phạm vi. Không sửa .env.example/application.yml đang dirty.

## D. Database Migration

V137__hybrid_ai_access.sql, additive, mặc định global/provider approvals off; không sửa bảng/migration tài chính. Đã chạy trên PostgreSQL 16 Testcontainers cùng schema phi tài chính của repository; không chạy database vận hành. Rollback/secret rotation/recovery trong [operations.md](operations.md). Chưa áp migration production hoặc đổi khóa thật.

## E. API Contracts

Xem [bảng API](operations.md) cho input/output, auth, source và error statuses. Student connection management/test/preferences/usage là API mới; admin access config/provider approvals/policies/usage/stats/audit nằm dưới `/api/v1/admin/settings/ai/access`. Existing AI settings, evaluation, Mentor/Main/Mobile APIs giữ nguyên. Không có clear-key response hoặc admin reveal API.

## F. UI/UX

Trang Connections có provider selector, masked metadata, nhập/thay/disable/delete, reencrypt, kiểm tra inference/model có consent và cảnh báo phí, internal quota và preferences có giải thích feature chưa tích hợp. Không lưu key trong localStorage/sessionStorage. Admin có global kill switch, quota + official allocation, provider review/model allowlist, bốn policies có khóa official, usage/statistics/audit. Loading/error/empty/submitting tách biệt, chống double-submit bằng ref, delete có xác nhận.

Ảnh và kết quả browser QA được ghi trong `verification.json` sau khi thực thi. Các dịch vụ portal/auth xung quanh dùng fixture test; endpoint AI đi tới Spring thật và PostgreSQL thật trong môi trường disposable. Provider inference là fake nội bộ, không phải model thương mại.

Ảnh cuối đã xem trực tiếp, có phần nội dung chính trong viewport:

- Main Web [desktop 1366×768](screenshots/student-desktop.png), [mobile 390×844](screenshots/student-mobile.png), [mobile dark](screenshots/student-mobile-dark.png).
- Management Web [desktop 1366×768](screenshots/admin-desktop.png), [mobile 390×844](screenshots/admin-mobile.png). Menu mobile đã nằm ngoài viewport trước khi chụp, tránh ảnh trong lúc transition.

Đây là ảnh QA với model `qa-model` và dữ liệu tổng hợp, không phải minh chứng chất lượng model thương mại. Chưa thực hiện audit accessibility thủ công đầy đủ.

## G. Test Results

Lệnh và số liệu cuối được trích từ Surefire/Playwright logs tại `verification.json`. Maven dùng JDK 21 và POM kiểm tra tạo riêng tại `D:/KLTN/.qa/spellie-phase1-build/pom.xml`, trỏ về cùng source/resources/test hiện tại, output riêng giữ suffix target/test-classes và working directory repo; không clean target của người dùng.

Các lệnh: `mvn -f <verification-pom> -Dspring.config.import= -Dtest=<AI/access/nonfinancial classes> verify`; `pnpm typecheck`; `pnpm build` với API/Supabase QA và Next build cache riêng; opt-in `HybridAiBrowserTests#serveHybridAccess` + `pnpm exec playwright test --config playwright.hybrid-ai.config.ts`; `git diff --check` cả hai repo. Không chạy toàn bộ test suite không giới hạn trên checkout đang có thay đổi của người dùng; phạm vi regression tập trung AI, crypto, adapters, settings và Modulith.

Kiểm thử bao gồm A/B owner isolation, staff/admin denials, ciphertext/response/log redaction với fake canary, actual personal credential header trên fake provider, 401/429 isolation, consent/model allowlist, no duplicate invoke, daily/concurrent quota, official allocation/source, existing operating-policy fallback, kill switch/age gate và HTTPS. Test pass không chứng minh độ chính xác chuyên môn IELTS hoặc mọi điều kiện production của provider.

| Lượt cuối | Kết quả |
| --- | --- |
| Backend access/transport/crypto/settings/Modulith — `verify-complete.log` | 62 đạt, 0 failure/error/skipped; BUILD SUCCESS |
| Backend HTTP browser harness + existing import/Writing/Speaking evaluator regression — `verify-browser-final.log` | 19 đạt, 0 failure/error/skipped; BUILD SUCCESS |
| Tổng ca backend khác nhau từ Surefire | **81 đạt / 81**, 0 failure/error/skipped |
| `pnpm typecheck` | Main Web + Management Web đạt, exit 0 |
| `pnpm build` | Main Web + Management Web đạt, exit 0; route Connections có trong Next build |
| Playwright — `browser-complete.log` | **2 đạt / 2**, 0 failed/skipped/flaky; học viên và admin qua API thật |
| `git diff --check` | Backend/frontend/mobile exit 0 |

Lệnh compile sơ bộ `mvn -Dspring.config.import= -Dmaven.test.skip=true compile -q` đã đạt trước các lượt verify sử dụng output riêng. Các lượt thử trung gian 53/60/62 ca không cộng thêm vào tổng 81. Browser lượt đầu có một lỗi selector exact-label của bài test quản trị; đã đổi sang combobox trong đúng editor và chạy lại thành công. Lượt cuối còn xác nhận 429 không đổi credential và header Retry-After từ provider được giữ khi biết. Không làm xanh kết quả bằng cách bỏ assertions hoặc thêm dữ liệu dự phòng production.

Chi tiết tên ca, số lượng, thời điểm, log và kích thước/hash ảnh: [verification.json](verification.json). Các log đầy đủ ở `D:/KLTN/.qa/spellie-phase1-build/`. Baseline và [source-preservation.json](source-preservation.json) ghi nhận các tệp Adaptive/Reporting/StudentPortal/contracts/migration V136 tiếp tục đổi ngoài thao tác của nhiệm vụ; không chứng minh checkout là snapshot nguyên tử, không tự ghi đè hoặc sửa các thay đổi đó.

## H. Security Review

Dedicated BYOK AEAD/key-ring + AAD owner/connection/provider, scoped router circuits, minimum disclosure, fixed server feature cho test, live owner checks mỗi thao tác, official immutable source, consent trước paid fallback, backend age/approval/model gate, pessimistic quota reservation, bounded retries/deadline và sanitized parsing/provider errors. Không đụng khóa tài chính, không log secret/URL chứa key, không gửi key vào prompt. Tuổi từ hồ sơ không là identity proof; retention/backup và human provider approval là gate vận hành còn lại.

## I. Acceptance Checklist

Các mục có kết quả test cụ thể được đối chiếu từ verification.json; không tự đánh dấu nghiệm thu sản phẩm:

- [x] API ownership và personal key isolation có kiểm thử A/B.
- [x] Management/official paths giữ System Key, official policy không thể đổi sang Personal qua admin API; enum official được kiểm thử với mọi source policy. Không migrate nghiệp vụ grading cũ sang resolver trong Phase này.
- [x] Response/log canary check không chứa clear key, ciphertext được xác minh trong PostgreSQL test.
- [x] Personal 401/429 không ảnh hưởng B/System; consent và operating policy kiểm soát source fallback; 429 không dùng đổi key để né giới hạn.
- [x] Connections và admin UI nối API, có build/typecheck và real-backend browser QA theo báo cáo cuối.
- [x] Không thay tài chính, dữ liệu production hoặc caller AI cũ ngoài transport extensions tương thích.
- [ ] Phê duyệt bật production và nghiệm thu Phase 1 từ người quản lý dự án — chưa có, không tự đánh dấu.

## J. Remaining Issues

Không activate BYOK production, không test key/model thương mại. Provider eligibility phụ thuộc agreement/tier/region/tuổi/data review của tổ chức; default off. Token quota dùng reservation bảo thủ, unknown usage không tính là actual 0. Usage mới chưa bao phủ các caller legacy chưa migrate; official reserve chỉ áp dụng Hybrid Access. Chưa bulk rotation/purge scheduler; backup retention cần chốt. Media/custom personal providers chưa hỗ trợ. Tutor chat/stream/context/tools và BYOK cho các nhóm hiện hữu thuộc Phase sau, không mock chúng trong production.

## K. Next Phase Preparation

Nghiệm thu Phase 1 dựa trên API/UI/tests và giới hạn nêu rõ; chuẩn bị secret manager/HTTPS/provider approvals/retention nếu muốn bật ở môi trường được phép. Phase 2 mới bổ sung common Conversation Engine, persistence và streaming/cancellation. Rà lại dirty worktree và module contracts trước Phase sau. Không cần thay payment/billing để sử dụng nền tảng này.
