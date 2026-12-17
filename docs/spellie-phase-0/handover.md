# Bàn giao Phase 0 — Spellie AI Tutor & Hybrid AI Access

Ngày: 15/12/2026, Asia/Saigon. Phạm vi: INSPECT_DESIGN_IMPLEMENT_TEST của **TARGET_PHASE 0**; implement ở đây là tạo hồ sơ khảo sát/thiết kế. Trạng thái: đã lập hồ sơ để review; chưa tự xác nhận nghiệm thu.

## A. Executive Summary

Đã khảo sát backend Modular Monolith, Main Web, Management Web và Mobile Companion; đối chiếu mã nguồn, contracts, migration và trạng thái worktree. Đã tạo technical design với 12 nhóm đầu ra bắt buộc. Có AI Router/System Key administration và nhiều dịch vụ học tập tái sử dụng; Tutor Main Web hiện là trang chờ phát triển, Mentor Mobile chưa phải conversation engine bền vững, BYOK chưa có trong phạm vi khảo sát.

## B. Existing Components Reused

Chưa thay/call các service để triển khai tính năng. Thiết kế reuse `AiProviderRouter`, `AiModelClient`, `AiSettingsService`, `AiSecretCipher` pattern, `AiSettingsPage`, JWT/PermissionPolicy, student delivery/review, `AdaptiveReadingPractice`, Adaptive Learning/Journey, VocabularyStudy/VocabularyApplication, reporting projections và shared UI/tokens/assets. Chi tiết use case/giới hạn trong reuse matrix của [technical-design.md](technical-design.md).

## C. Changes

Chỉ thêm `docs/spellie-phase-0/README.md`, `technical-design.md`, `handover.md`, `baseline.json`, `verification.json`. Không đổi backend/frontend/mobile source, dependencies, runtime config, tài chính hoặc khóa luận. Baseline lưu commit/branch, worktree changes có trước và source hashes; không chứa nội dung credential.

## D. Database Migration

Không thêm/chạy migration, không kết nối database. Đã đọc V117–V120 AI configuration và nhận diện V132–V136 đang có trong worktree. Database plan trong thiết kế chỉ là đề xuất additive cho các Phase sau; rollback Phase 0 chỉ là gỡ các tệp hồ sơ nếu cần, không tác động dữ liệu. Không repair/drop/reset database.

## E. API Contracts

Không có endpoint/DTO/enum được thay đổi. Đã lập plan connections/preferences/usage/access policies cho Phase 1, common conversations/generations cho Phase 2, context Phase 3 và tools Phase 6, cùng validation/ownership/status/error conventions. Mentor `/api/v1/ai-mentor/chat` và AI admin `/api/v1/admin/settings/ai` giữ nguyên.

## F. UI/UX

Không triển khai UI, không chụp ảnh màn hình. Thiết kế ba vùng Tutor + contextual sidebar dùng cùng engine; AI Connections và mở rộng trang AI Administration có loading/empty/error/quota/partial/cancelled states. Dùng DESIGN.md, shared tokens, Phosphor và asset Spellie có sẵn; kế hoạch responsive/keyboard/light-dark được ghi rõ. Không khẳng định layout đã kiểm chứng trên trình duyệt.

## G. Test Results

Các lệnh đọc/tìm kiếm chính đã chạy: `Get-Content` cho instructions/README/DESIGN/source/migration; `rg --files`, `rg -n` cho router/provider/chat/context/evidence/ownership; `git -C <repo> status --short`, `rev-parse HEAD`, `branch --show-current`, `ls-files --cached --others --exclude-standard` cho cả ba repo. `baseline.json` có HEAD và file hash để đối chiếu. Đã rà sơ bộ provider terms qua web công khai, không probe inference.

Một số lệnh khám phá đầu tiên gặp lỗi PowerShell brace/glob và đường dẫn giả định `StudentListeningDeliveryService` không tồn tại; đã chuyển sang tìm thư mục thật bằng `rg --files` và tìm trực tiếp service chung. Đây là lỗi lệnh khảo sát, không phải product-test failures; không che giấu bằng kết quả mẫu.

Kiểm tra hồ sơ: Python inline qua PowerShell (`@'…'@ | python -`) đọc local Markdown links, đủ 12 đầu ra, đủ A–K, bốn status labels, so SHA-256 nguồn với baseline và chạy `git diff --check` từng repo. Script kiểm tra tạo `verification.json`; kết quả cuối ghi ngay trong tệp đó. Các check này xác minh hồ sơ/source preservation, không xác minh logic sản phẩm.

Kết quả lúc 16:27 +07:00: **12 check đạt, 2 check lỗi, 0 bỏ qua**. 43 liên kết local tồn tại; đủ 12/12 nhóm thiết kế và 11/11 mục A–K; `git diff --check` cả ba repo exit 0; Markdown mới không có trailing whitespace. Hai check lỗi là baseline hash backend (8/1.031 tệp khác) và frontend (2/479 tệp khác); Mobile 144/144 hash khớp. Có hoạt động sửa nguồn đồng thời ngoài thao tác ghi tài liệu của lượt này. Đã đọc lại recommendation engine/reason/priority/adaptive application để đối chiếu phạm vi tích hợp, giữ baseline và lỗi gốc để review, không ghi đè nguồn hoặc làm xanh kết quả bằng baseline mới. Git status có thể tiếp tục đổi sau snapshot này; cần rà lại trước Phase 1.

Build/unit/integration/API/E2E/browser/AI benchmark: **0 ca thực thi, 0 pass, 0 fail, 0 skipped theo test runner**; các nhóm chưa chạy được ghi là NOT_RUN, không đếm thành tests skipped của framework. Không thay source nên dùng verification documentation-only theo AGENTS.md; không chạy full suite trên checkout đang có nhiều sửa đổi của người dùng. Không tuyên bố regression, credential leakage tests hoặc AI quality đã pass. Tình trạng runtime/production/provider quota đều REQUIRES_VERIFICATION.

## H. Security Review

Static review: subject-based JWT, permission checks, ownership ở vocabulary và attempt delivery, result/solution visibility, admin-only AI configuration, AES-GCM và DTO redaction, sanitized adapter exceptions, redirect disabled. Risks chính: credential circuit isolation, task/business-context separation, master-key fallback liên quan SePay, lack of rotation key IDs, missing usage tokens/Retry-After, Mentor fallback/client hints, student-safe analytics, prompt injection/tool authorization và exam leaks. Threat model chỉ rõ mitigation/tests cho từng điểm. Chưa chạy security tests, không đọc hoặc dùng key thật.

## I. Acceptance Checklist

- [x] Chỉ thực hiện Phase 0, đọc repository rules và kiểm tra dirty worktree.
- [x] Có Architecture Inventory, Current AI Data Flow, Existing Components Reuse Matrix và Feature Gap Analysis.
- [x] Có Proposed Architecture, Database Change Plan, API Contract Plan và UI/UX Design Plan.
- [x] Có Security Threat Model, Phase Roadmap, Acceptance Criteria và Risk Register.
- [x] Tính năng có bốn nhãn trạng thái; static findings tách runtime verification.
- [x] Không triển khai Phase 1+, không thay mã nghiệp vụ/database/finance/thesis.
- [x] Có baseline và kết quả xác minh hồ sơ riêng để review.
- [ ] Nghiệm thu Phase 0 bởi người quản lý dự án — chưa có bằng chứng chấp thuận.

Các checkbox về hồ sơ không đại diện việc Tutor/BYOK đã chạy hoặc đáp ứng tiêu chí nghiệm thu sản phẩm các Phase 1–7.

## J. Remaining Issues

Chưa xác nhận deployment/schema thực tế, keys/models/provider tiers, tuổi học viên áp dụng, production license/retention/data processing của từng provider, content coverage, chất lượng IELTS hoặc khả năng stream/tool của model trên account thật. NVIDIA terms URL không lấy được nội dung trong audit. Adaptive Learning/placement còn nhiều dirty/untracked changes; cần đọc lại trước tích hợp. Retention/backup purge cần quyết định sản phẩm. Tất cả chi tiết/risk nằm trong technical design, không đưa vấn đề chờ xác minh vào khóa luận.

Source-preservation check không thể chứng minh toàn checkout bất biến: đã có hash drift trong thời gian làm việc và baseline chỉ theo các phần mở rộng được liệt kê trong verification. Điều này giới hạn khả năng tái lập khảo sát tại đúng một thời điểm; không phải bằng chứng code nghiệp vụ do Phase 0 thay đổi.

## K. Next Phase Preparation

Trước khi chuyển Phase 1: project owner nghiệm thu Phase 0 và chỉ định Phase tiếp theo; chốt credential/policy/quota semantics, provider eligibility, dedicated BYOK key-ring và retention; đối chiếu baseline/source thay đổi; chốt API với shared contracts; chọn migration version còn trống; chuẩn bị isolated PostgreSQL QA, fake provider/canary secrets và regression fixtures official/self-practice/Mobile. Chưa được tự bật BYOK, thay key thật, gọi provider có chi phí hoặc deploy production. Không thay SePay/payment/subscription activation để phục vụ module này.
