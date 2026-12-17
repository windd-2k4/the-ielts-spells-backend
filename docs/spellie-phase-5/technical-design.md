# Adaptive integration — khảo sát và thiết kế

16/12/2026. Phạm vi development/test được tài liệu Phase 5 đính kèm cho phép; không tự nghiệm thu hoặc bật production. Baseline SHA-256 chụp trước sửa trong cả ba repositories, gồm các thay đổi chưa commit.

## Kết quả khảo sát

Adaptive sở hữu KC, mappings, events, states, policies, recommendations và plans. `process` nhận ReadingAttemptGradedEvent sau commit, ghi ledger/rebuild rồi engine.refresh; synchronize/refresh/accept/start đều có ghi dữ liệu nên Tutor không gọi. `currentRecommendation`, `readingGoalKnowledge`, selection và policy getters là read-only. Admin knowledgeGraph chứa số học viên khác nên không dùng projection đó cho Tutor.

Kernel v2: alpha=max(minAlpha, initialAlpha/sqrt(1+n/decay)); rate=min(1,alpha*typeWeight*(correct ? 1-guessRate : 1)); m'=round4(clamp(m+rate*(outcome-m))). Câu không trả lời hoặc correctness null không cập nhật. Support=min(1,n/supportCap)*(0.5+0.5*stability), stability từ số lần đổi đúng/sai trong recent window. Đây là evidence support, chưa calibrated probability. v1 dùng MasteryUpdatePolicy hiện có. Không sao chép tính toán vào Tutor.

Config seed v2 initialAlpha=.4, minAlpha=.05, decay=10, supportCap=20, recentWindow=10; guess TFNG/YNNG=1/3, MCQ=.25, default=0, defaultWeight=1. Runtime policy đọc bằng MasteryPolicies; không mặc định seed là config đang chạy. AssessmentRules: <2 UNASSESSED, từ 2 đến dưới confirmation là PROVISIONAL, đủ confirmation là ASSESSED; reached cần count>=confirmation và m>=.75. Confirmation runtime từ AssessmentPolicy (mặc định 5). Worktree trước sửa đã có V141 `priority-frequency-v1` và RecommendationPolicies mặc định phiên bản đó (trọng số dạng câu từ corpus snapshot, không phải band impact); giữ nguyên các thay đổi này. Không thêm migration trong nhiệm vụ.

Recommendation engine replay ledger theo primary explicit question mapping, fallback question-type mapping; rank hiện gọi weighted-average-v2 độc lập với activeVersion của stored state. Priority=weakness*impact+review+exploration: weakness chỉ đủ evidence và m<.75; provisional có exploration; reached có review theo số ngày. Type impact/default và review/exploration là engineering assumptions có version, không phải mức tăng band đã đo. Mappings ưu tiên priority/created/id; chọn group đã materialize có mapped keys, giữ cả group (có thể gồm câu của KC khác). Stored recommendation reason/plan giữ quyết định thực tế; không rank/recompute trong Tutor. Knowledge relations không xuất hiện trong công thức rank, chỉ mô hình hóa quan hệ. Phạm vi thực tế Reading.

## Contract

Mở rộng context registry/API hiện có với ADAPTIVE_PROFILE (resourceId null/own JWT subject), KNOWLEDGE_COMPONENT (resourceId null/own subject, questionKey=active Reading KC code), ADAPTIVE_RECOMMENDATION (resourceId=owned ACTIVE recommendation). testVersionId và skill giả không được dùng để mở quyền. Compact DTO tối đa 6 KC summary / 1 KC detail, 8 scoped relations, 1 recommendation; không gửi graph hoặc event payload đầy đủ. Luôn có evidence count/status/support kind, source time/version, cap/limitations. Chỉ hiển thị mastery do owner module trả; không đổi sang band hoặc tự đặt nhãn năng lực.

Tái sử dụng getter mục tiêu Phase 4 (giữ nguyên SQL, mở public API) để Context Engine ghép `data.studyGoal`: chỉ overall/Reading/href, owner được Adaptive kiểm tra trước. Đây là snapshot mục tiêu hiện tại, không phải band đã đạt. Không gọi toàn bộ analysis projection mỗi delta. UI có chuyển qua lại Personal Analysis/Adaptive và source links; không gộp question type thành KC khi thiếu mapping. Metadata KC có question-type mappings thực tế, ghi rõ config mapping khác với statistical population của Reporting.

## Quyền, freshness và hiệu năng

Facade công khai mới trong Adaptive chỉ đọc dữ liệu owner, tái sử dụng mastery/policy/recommendation DTOs, gate qua facade Testing. Tất cả ledger nguồn phải còn readable; không tự tính lại mastery trên một tập đã lọc vì sẽ đổi thuật toán. Nếu ledger quá lớn hoặc không còn quyền, fail closed thay vì trả aggregate không xác minh. Testing gate batch chỉ đọc headers trước mọi dữ liệu: owner, correct version/Reading, submitted/completed, result release, test publication, assignment not archived/enrollment, không có IN_PROGRESS cùng root test.

Resource plan gate chỉ trả availability/counts, không câu hỏi/đáp án: version hiện hành published, group/keys tồn tại, course scope hợp lệ, không active exam cùng root. Link đi tới luồng Journey hiện có, không POST start từ Tutor. Click của người dùng mới đi vào nghiệp vụ luyện tập hiện có.

Các context Phase 3–4 giữ digest strict cũ. Adaptive phân biệt DENIED và STALE: nguồn thu hồi vẫn chặn, cập nhật mastery/recommendation chỉ đánh dấu phản hồi cũ chưa còn khớp dữ liệu. Bản triển khai không lưu historical snapshot để tiếp tục hiển thị prose cũ: ẩn prose stale với thông báo riêng; regenerate dùng current authorized context và gắn notice. Không inference tự động do dữ liệu thay đổi. Live guard dùng authorization + scalar revision; không dựng lại graph/DTO mỗi delta. Không cache quyền qua delta. Giới hạn 14 KB giữ nguyên.

Digest Adaptive là SHA-256 của scalar revision từ owner và JSON mục tiêu đã lưu. Vì vậy đổi mục tiêu cũng làm phản hồi cũ STALE. Live guard đọc thêm một projection mục tiêu tối thiểu, không gom dữ liệu khóa học/vocabulary/attempt của Reporting. Kế hoạch học chỉ là văn bản AI gợi ý từ mục tiêu, KC/evidence, recommendation và học liệu khả dụng; không lưu lịch/giao bài.

## Luồng tích hợp

```mermaid
sequenceDiagram
  participant U as Học viên
  participant W as Tutor Workspace
  participant C as Context Engine
  participant A as Adaptive read facade
  participant T as Testing authorization facade
  U->>W: Xem hồ sơ / chọn KC / recommendation
  W->>C: Resolve/change reference
  C->>A: Read owned source
  A->>T: Batch source và resource authorization
  T-->>A: Allowed headers/availability
  A-->>C: Compact structured data + revision
  C-->>W: Cards / scoped relations / official reason
  U->>W: Consent + yêu cầu giải thích
  W->>C: Send via existing conversation engine
  C->>A: Pin current authorized reference
  Note over C,A: Delta: cheap live guard + revision; no graph reconstruction
  C-->>W: AI narrative riêng với nguồn/giới hạn
  U->>W: Mở bài luyện
  W-->>U: Navigate existing Journey; không tạo session trong Tutor
```

## Database và rollback

Không cần schema/migration hoặc dependency mới. References/revision dùng JSONB và source_digest đã có. Binary cũ không biết context type mới trong cả current conversation reference lẫn pinned generation references. Chỉ gỡ current context không làm lịch sử tương thích với binary cũ. Rollback phải giữ additive enum/resolver/freshness compatibility và authorization của các pinned references, hoặc chọn bản sửa tiến tiếp; không hỗ trợ đổi thẳng sang binary trước đó chưa có lớp tương thích. Không xóa conversation, sửa/null pinned reference hoặc digest để né kiểm tra quyền. Chưa diễn tập rollback production. Không sửa migration applied, graph, policies, financial data/config, source changes hiện có hoặc báo cáo Final.

## Verification

PostgreSQL fixtures và real services: metadata/source agreement, no-data/insufficient/low distinction, empty/unavailable rec, boundary/security/forged metrics, current plan and course/exam gates, post-practice update, stale vs denied/regeneration, no read-side writes, context budget and delta query work. Regressions Phase 1–4 + kernel/priority/assessment/Adaptive integration + Modulith. Browser real APIs/SSE, controlled fake provider, System/Personal/quota and responsive/dark/source-return flows. Commercial/human model quality NOT_RUN.
