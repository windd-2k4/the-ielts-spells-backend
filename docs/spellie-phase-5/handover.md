# Bàn giao Phase 5 — Adaptive Learning Integration

16/12/2026, Asia/Saigon. Phạm vi development/test theo yêu cầu đính kèm dựa trên bàn giao Phase 4. Không tự nghiệm thu, bật provider thương mại, triển khai production hoặc chuyển Phase 6. Báo cáo Final không được cập nhật.

## A. Executive Summary

Tích hợp hồ sơ Reading, KC, evidence coverage, quan hệ phạm vi nhỏ và recommendation chính thức vào Tutor Workspace. Số liệu và liên kết lấy từ module sở hữu; xem dữ liệu không cần gọi LLM. Hội thoại dùng engine/consent/quota có sẵn, phân biệt thay đổi dữ liệu với nguồn mất quyền. Gợi ý kế hoạch chỉ là narrative của AI, không tự lưu hoặc tạo phiên luyện.

## B. Existing Components Reused

AdaptiveLearningApplicationService.readingGoalKnowledge/currentRecommendation/selection, MasteryPolicies, AssessmentPolicy, RecommendationPolicies và AssessmentRules hiện có; không gọi synchronize/process/refresh/accept/start từ luồng Tutor. Testing owns header/resource authorization; không đọc bảng Testing trong AI module. Reporting Phase 4 và Conversation Engine/Hybrid Access Phases 1–4 tiếp tục hoạt động.

Main Web tái sử dụng TutorWorkspace, ContextPanel, transport, shared contracts/tokens/Phosphor và asset Spellie chính thức. Điều hướng tới Journey có sẵn; người học mở bài theo luồng nghiệp vụ hiện tại. Không tạo dashboard riêng hoặc engine tính mastery/recommendation thứ hai.

## C. Changes and Source Preservation

Mới: `adaptivelearning/TutorAdaptiveSource`, `testing/TutorAdaptiveResources`, adaptive wire contract và TutorAdaptivePanel/CSS. Mở rộng enum/context registry, structured metadata freshness, regeneration/replay guards và UI prompts/context actions. Shared QA fixture thêm overload để đưa tags vào INSERT phiên bản bất biến; hàm một tham số vẫn mặc định tags rỗng như trước. Không nới lỏng trigger/migration/validation của đề đã công bố.

Browser phát hiện luồng đổi ngữ cảnh có thể bị response history cũ sau streaming ghi đè. Workspace dùng load sequence hiện có để bỏ qua response đến muộn sau một lần open/change mới. QA chờ PUT context và state của bộ chọn trước khi xác nhận consent; không dùng sleep để che race hoặc nới consent.

Live guard trả ngay khi generation không có pinned reference, giữ một lượt đọc reference như trước cho chat tổng quát. Adaptive vẫn kiểm tra nguồn/revision/mục tiêu hiện tại; các context Phase 3–4 giữ digest strict.

Không sửa công thức hoặc thuật toán Adaptive, policies, graph, dữ liệu học tập vận hành, Management/Mobile hoặc luồng tài chính. Worktree có V141 và default priority-frequency-v1 trước nhiệm vụ; giữ nguyên. [Baseline gốc](baseline.json), [biến động đồng thời đã quan sát](concurrent-observations.json), [đối chiếu bảo toàn](source-preservation.json).

[Đối chiếu SHA-256](source-preservation.json) với [baseline trước sửa](baseline.json). Bảo toàn toàn bộ source tài chính, migrations và thuật toán Adaptive production. Có thay đổi đồng thời ngoài nhiệm vụ ở backend và frontend; danh sách/hash nằm trong [concurrent observations](concurrent-observations.json), được giữ nguyên, không thay baseline để che drift.

## D. Database Changes and Compatibility

Không có schema/migration/dependency/env mới. Reuse JSONB references/blocks và source_digest, không lưu bản sao bài làm hoặc graph. Adaptive fingerprint SHA-256 theo phạm vi; bỏ qua updated_at/accepted_at và thay đổi processed_at thuần sổ sách, giữ thay đổi meaningful source/model/reason/selection. History Adaptive stale được ẩn với thông báo riêng; không tạo historical snapshot mới.

Wire thêm ba context types; Pinned metadata thêm freshness CURRENT/STALE/DENIED và giữ constructor cũ. Binary trước đó không hiểu type mới trong cả current reference và pinned generations; chỉ gỡ current context chưa đủ. Rollback phải mang theo enum/resolver/freshness compatibility và authorization, hoặc dùng bản sửa tiến tiếp; không đổi thẳng sang binary cũ chưa tương thích. Không xóa conversation, sửa/null pinned reference/digest hoặc drop/sửa migration applied để né kiểm tra. Chưa diễn tập rollback production.

## E. API Contracts

Reuse student context APIs:

- GET `/api/v1/student/ai/tutor/contexts`: thêm Adaptive profile.
- POST `/api/v1/student/ai/tutor/contexts/items`: Adaptive profile trả danh sách tối đa 100 KC Reading đang active, sau kiểm tra owner/source.
- POST `/api/v1/student/ai/tutor/contexts/resolve`, PUT `/api/v1/student/ai/conversations/{id}/context`: `ADAPTIVE_PROFILE` resourceId omitted/own subject; `KNOWLEDGE_COMPONENT` questionKey=code, resourceId omitted/own subject; `ADAPTIVE_RECOMMENDATION` resourceId=owned ACTIVE ID. testVersionId giả không được dùng; skill/mastery/priority client không được tin cậy.
- Context `data.adaptive` typed fields: scope, component count/cap, stored mastery/status/support/counts/model/time, mapped types, source attempts/time, scoped relationships, current stored recommendation/reason factors/plan counts/time/resource link, runtime policy, provenance, limitations và revision.
- Context Engine ghép `data.studyGoal` từ getter mục tiêu Phase 4: overall/Reading target và fixed settings link. Đây là mục tiêu hiện tại, không phải band đã đạt; đổi mục tiêu làm phản hồi cũ STALE. Chỉ gợi ý kế hoạch bằng văn bản, không lưu lịch hoặc giao bài.
- History/generation bổ sung freshness. Numeric/recommendation update → STALE, prose cũ ẩn; source/ownership withdrawal → DENIED. Regenerate cùng reference dùng nguồn hiện tại và notice khi thay đổi. Reference recommendation không còn active cần chọn recommendation mới, không tự thay bằng ID khác.
- SSE kiểm tra replay trước khi mở emitter, rồi live-check từng delta/poll; không mở stream rỗng cho nguồn đã bị từ chối. Source invalid 404, context changed 409; không tự inference lại.

Không có write tool/API luyện tập mới. Link resource cố định do Backend cung cấp; Tutor không POST start. Các endpoint `tutor-adaptive-qa`/JWT decoder chỉ thuộc src/test và opt-in browser application, không có trong artifact main.

## F. UI/UX

Reading thích ứng trong Workspace có mastery table và trạng thái evidence trước phần lọc chi tiết; chọn KC để xem time/model/support/mapping và quan hệ có thật. Đề xuất hiển thị căn cứ chính thức, các yếu tố priority đã lưu và planned group size/duration gợi ý; không dùng số LLM để dựng bảng/biểu đồ/href.

Có empty/insufficient/unavailable/disabled/error states, source consent, refresh, thu gọn hồ sơ để xem hội thoại, gỡ context, chuyển Personal Analysis, System/Personal thực tế và nguồn bị thu hồi. Mở Journey rồi Quay lại trình duyệt giữ hội thoại đã lưu. Không tạo UI placeholder cho kỹ năng ngoài Reading.

9 ảnh QA: [adaptive-desktop.png](screenshots/adaptive-desktop.png), [adaptive-knowledge.png](screenshots/adaptive-knowledge.png), [adaptive-recommendation.png](screenshots/adaptive-recommendation.png), [adaptive-empty.png](screenshots/adaptive-empty.png), [adaptive-error.png](screenshots/adaptive-error.png), [adaptive-mobile-dark.png](screenshots/adaptive-mobile-dark.png), [adaptive-mobile.png](screenshots/adaptive-mobile.png), [adaptive-refreshed.png](screenshots/adaptive-refreshed.png), [adaptive-quota.png](screenshots/adaptive-quota.png). Metadata/kích thước/hash trong verification.json. Desktop 1366×768, mobile 390×844.

## G. Test Results

[Kết quả, lệnh, log và hashes](verification.json). Maven dùng JDK 21, output riêng `.qa/spellie-phase5-build/target`, giữ suffix test-classes, không clean target của IDE; PostgreSQL 16 Testcontainers và NonFinancialIntegrationApplication, financial tables absent. Lệnh chọn suite được lưu trong `.qa/spellie-phase5-build/selected-tests.txt`.

| Kiểm tra | Kết quả cuối |
| --- | --- |
| Backend Adaptive Tutor + regression AI/context/analysis + actual owner Adaptive/kernel/priority/assessment + Modulith | **180 ca khác nhau có report cuối đạt**, gồm **18 ca Adaptive Tutor mới**, owner Adaptive/kernel/assessment/priority và regression AI/context/analysis/Modulith. Broad run có 168 ca đạt và 12 timeout trong 3 suite. Sau khi bỏ lookup dư ở chat không ngữ cảnh, lượt kiểm tra tuần tự **69/69 ca** (18 Adaptive Tutor + 48 conversation/context/analysis + 2 window + 1 Modulith) đạt, 0 failure/error/skipped. 110 ca giữ kết quả broad và 1 browser harness dùng report mới nhất. Không cộng lặp và không tuyên bố một lượt broad hoàn toàn xanh. Chi tiết/log giữ trong verification.json |
| Workspace typecheck | Đạt, exit 0 toàn workspace Main/Management |
| Main/Management build | Đạt, exit 0 Main/Management |
| Browser actual Spring/Postgres/SSE; controlled fake provider | **4/4 đạt**, 0 failed/skipped/flaky; Chrome headless, actual disposable Spring/Postgres + controlled fake provider |
| Source/diff preservation | Task diff check exit 0 cả 3 repositories; financeSourceChanges/baselineFilesMissing rỗng. Source drift ngoài nhiệm vụ được công khai và bảo toàn, không tuyên bố toàn worktree không đổi |

Một helper browser ngoài phạm vi (`GoalGapBrowserTests`) có constructor mismatch trong worktree đang được sửa đồng thời. POM verification tách biệt loại riêng helper đó khỏi test compilation, không sửa source/giảm assertions. Vì vậy không tuyên bố root `mvn verify` không cấu hình đã đạt. Các ca được chọn vẫn thực thi; exclusion này được báo cáo riêng, không đổi thành số skipped giả của Surefire. Lỗi phát triển fixture tags/immutable version được khắc phục bằng cách INSERT metadata ngay từ đầu, không bypass trigger.

Trước lượt 69 ca cuối, một lần chạy riêng 48 ca còn 1 failure ở ca hủy streaming (chưa có nội dung đầu tiên trong 4 giây). Log được giữ trong `verify-recheck-before-null-guard.log`; sau khi bỏ lookup dư cho chat không ngữ cảnh, cả 69 ca đã đạt. Không tăng deadline hoặc bỏ assertion. Đây là kết quả chức năng trên máy development có tải đồng thời, không phải cam kết latency/SLA.

Browser fixtures chỉ ở authentication/portal shell và controlled provider. Adaptive, Tutor, Reading, submission và business event update dùng API/database thật trong QA. Kịch bản lỗi chủ động trả 503 được ghi rõ để kiểm tra recovery, không có runtime fake fallback. Lượt cuối 4/4 đạt dù dev server còn ghi warning Fast Refresh; không chạy kèm build/JVM kiểm thử khác do nhiệm vụ khởi tạo.

[Bộ tình huống đánh giá](quality-evaluation-dataset.json) mở rộng bộ Phase 4 với authorized context/source/software assertions; actualModelBehavior=null cho commercial model, human IELTS evaluation NOT_RUN. Fake text/SSE chỉ kiểm chứng phần mềm, không chứng minh nội dung model chính xác chuyên môn.

## H. Security Matrix

| Ranh giới | Cơ chế và kiểm chứng |
| --- | --- |
| Owner/role | Student JWT subject; profile chỉ own subject, recommendation SQL owner/active, KC active Reading; forged role/skill/metrics không mở quyền |
| Evidence | Toàn bộ nguồn ledger phải qua Testing header gate; không tính lại mastery trên subset sau khi mất quyền |
| Exam/release | Completed/submitted, đúng version/Reading, published, released result, assignment not archived/enrollment; active root test bất kỳ version chặn |
| Resource | Plan version/group/selected keys hiện hữu, published/current version, course scope, không active same root; không trả prompt/answer hoặc URL model |
| Source withdrawal | DENIED, ẩn history, replay/regenerate fail before provider |
| Legitimate data update | STALE notice, không gọi AI tự động, regenerate nguồn mới và không replay stale turns |
| Provider | Existing TUTOR policy, provider-specific consent, learning-data approval, credential source, quota/cancel/401/429 |
| Injection/UI | Source là user-turn JSON không đáng tin; trusted policy riêng; React/Markdown safe; không model-controlled metrics/graph/HTML/href |
| Read-only | Snapshot trạng thái/recommendations trước/sau view/chat, không cập nhật mastery/priority/XP/Streak/FSRS/grade; practice do người học đi vào luồng có sẵn |

Các ranh giới trên được kiểm chứng bằng 18 ca Adaptive Tutor mới và 4 browser scenarios cùng hồi quy đã chọn; mapping tình huống ↔ assertion có trong quality-evaluation-dataset.json. Fake provider chỉ chứng minh kiểm soát giao thức/dữ liệu, không chứng minh chất lượng lời giải thương mại.

## I. Acceptance Checklist

- [x] Reading mastery/status/support/counts lấy từ owner module, không tính lại hoặc đổi thành band.
- [x] Phân biệt thiếu dữ liệu, bằng chứng sơ bộ và mastery thấp; cung cấp phiên bản, thời điểm, giới hạn.
- [x] KC/graph theo phạm vi; chỉ quan hệ thực, không tạo lesson lock hoặc prerequisite ranking.
- [x] Recommendation/reason/priority/plan hiện có; tách nguồn chính thức với diễn giải AI.
- [x] Mục tiêu đã lưu, hoạt động nguồn và tài nguyên khả dụng phục vụ gợi ý kế hoạch; không lưu lịch/giao bài.
- [x] Ownership/role/release/enrollment/publication/active exam, stale/denied/replay/regenerate được kiểm tra.
- [x] System/Personal, consent/provider approval, quota/cancel/401/429 giữ chính sách hiện có.
- [x] Điều hướng luồng luyện tập thật, submit tạo event cập nhật mastery, quay lại/refresh/regenerate nguồn mới.
- [x] Responsive/dark/empty/error; build/typecheck/selected regression/Modulith/browser được thực thi.
- [x] Bảo toàn tài chính và thay đổi có sẵn; công khai source drift và helper compile exclusion.
- [ ] Chất lượng narrative từ model thương mại và chuyên gia IELTS: chưa đánh giá.
- [ ] Nghiệm thu người dùng/production/Phase 6: chưa được thực hiện trong nhiệm vụ.

## J. Remaining Issues

- Model thương mại và chuyên gia IELTS chưa được đánh giá; chất lượng narrative không được suy ra từ software tests.
- Chỉ Reading; không có band conversion, calibrated confidence, thuật toán mới hoặc prerequisite ranking/lesson lock. Current state và stored reason có thể dùng model/version khác nhau; hiển thị và giữ nguồn riêng.
- Header authorization xác minh tối đa 1.000 nguồn ledger; vượt cap hoặc state legacy thiếu provenance thì fail closed. Không tự phân tích lại mastery trên subset, không âm thầm bỏ nguồn. Hỗ trợ provenance lớn hơn cần thiết kế riêng.
- Profile tối đa 6 KC, danh sách chọn tối đa 100, một recommendation và tối đa 8 quan hệ; có giới hạn hiển thị. Descriptions quá dài có thể xem nhưng pin inference bị từ chối ở 14 KB; không tăng budget hoặc tự cắt trường trọng yếu.
- Resource gate bảo thủ chỉ chấp nhận version đang published/current và stored full group hợp lệ; plan legacy/no plan/old version báo unavailable, cần xử lý tại luồng owner hiện có. Không tự refresh hoặc tạo recommendation thay thế trong Tutor.
- Historical prose không lưu snapshot mới; dữ liệu stale được ẩn với thông báo thay vì giữ toàn văn cũ. Quyền/nguồn mất truy cập tiếp tục bị chặn, không được nới lỏng bởi freshness.
- Live guard không dựng DTO/graph mỗi delta; vẫn truy vấn quyền và scalar revision theo phạm vi. Spy đo 5 live checks: 40 prepared statements, 94.18 ms tổng tại môi trường QA; không gọi resolve/dựng graph DTO. Mỗi check gồm minimal saved-goal projection và authorization/revision; đây không phải benchmark tải. Chưa có load test/production scaling, distributed queue hoặc comprehensive accessibility audit.
- Có source drift đồng thời ngoài nhiệm vụ; giữ baseline gốc và ghi rõ giới hạn tái lập. Helper QA constructor mismatch ngoài phạm vi vẫn được giữ nguyên; compile exclusion giới hạn phạm vi kiểm chứng.
- Không bật commercial/provider mới, production, không sửa tài chính hoặc báo cáo Final.

## K. Phase 6 Preparation

Chỉ chuẩn bị thiết kế registry/permission/confirmation/idempotency cho tool calling sau nghiệm thu/ủy quyền; không hiện thực trong nhiệm vụ. Những điểm mở rộng hiện có là authorized references, structured data, context budget, live guards và conversation execution. Mọi thao tác ghi dữ liệu học tập tương lai phải gọi owner service, gắn xác nhận/idempotency khi cần, không cho LLM tự ghi mastery hoặc khẳng định thành công khi chưa có kết quả thực thi.

Tài liệu kỹ thuật tách riêng: [khảo sát/sequence/contracts](technical-design.md) và [mô tả nghiệp vụ, thuật toán, kiến trúc](adaptive-tutor-design.md). Không đưa nhật ký agent vào quyển báo cáo chính thức.
