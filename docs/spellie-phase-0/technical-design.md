# Phase 0 — System Audit & Technical Design

## 1. Phạm vi và phương pháp

Chỉ khảo sát, thiết kế và kiểm tra hồ sơ Phase 0. Các mục có nhãn **Đề xuất** chưa được triển khai. Tên bảng, endpoint và module đề xuất chưa phải hợp đồng đã xuất bản.

Đã đọc AGENTS.md tại workspace/backend/frontend, README ba repository, frontend DESIGN.md; tìm AGENTS.md trong ba repo bằng `rg --files -g AGENTS.md` (không tìm thấy tệp riêng của Mobile trong kết quả tìm kiếm). Đã kiểm tra git status cả ba repo trước khi tạo hồ sơ. Không đọc giá trị `.env`, JWT hoặc khóa thật; baseline chỉ lưu hash nội dung và metadata Git.

Phạm vi nguồn: backend `src/main/java`, `src/main/resources/db/migration`, các test AI hiện có; frontend hai app và shared packages; Mobile `lib`, cấu hình package và AI Mentor. Đọc controller, service, DTO, adapter, migration và call site liên quan. Tìm kiếm âm tính không chứng minh không có chức năng trong triển khai khác.

Không khởi động ứng dụng, gọi inference/provider probe, truy cập database hoặc kiểm thử trình duyệt. Không có xác nhận production schema, provider/model đang bật, kết quả học viên thực tế, streaming runtime hay chất lượng giải thích IELTS. Với thay đổi chỉ tài liệu, AGENTS.md yêu cầu inspect diff và `git diff --check`; không cần build toàn bộ sản phẩm để xác nhận nội dung thiết kế.

Baseline có nhiều tệp Adaptive Learning/placement chưa commit, migration V132–V136 chưa được track và frontend contracts thay đổi; Mobile có `android/local.properties` đã sửa. Các kết luận dựa trên **checkout đang có**, không khẳng định các thay đổi này đã được deploy hoặc nghiệm thu. Xem `baseline.json` để có danh sách chính xác.

Trong lần so hash lúc 16:27 +07:00, có 8 tệp backend và 2 tệp frontend khác baseline, gồm recommendation engine/reason/priority, adaptive application/tests/config và E2E. Các thao tác ghi của lượt Phase 0 chỉ tạo hồ sơ; không hoàn nguyên hoặc ghi đè phần đang thay đổi. Đã đọc lại các symbol liên quan ở recommendation engine/reason/priority và adaptive application: vẫn có Reading scope và reason DTO, không thay kết luận thiết kế ở mức tích hợp. `verification.json` giữ nguyên lỗi source drift, không coi hồ sơ là snapshot nguyên tử của một worktree đứng yên; những thay đổi tiếp tục diễn ra sau thời điểm này phải được rà lại trước Phase 1.

## 2. Architecture Inventory

Đường dẫn backend dưới đây tương đối với `src/main/java/com/theieltsspells/`, trừ khi có tiền tố khác. Bằng chứng trỏ theo symbol để tránh phụ thuộc số dòng khi người dùng tiếp tục sửa checkout.

| Thành phần | Trạng thái | Bằng chứng nguồn và giới hạn |
| --- | --- | --- |
| Backend Modular Monolith | EXISTS | `pom.xml`: Java 21, Spring Boot parent, Spring Modulith 1.4.12, JPA/JDBC, Security, Flyway/PostgreSQL; không cần AI Engine thứ hai |
| Main Web | EXISTS | Frontend `apps/main-web/package.json`, Next.js App Router; `packages/contracts`, `api-client`, `ui`, `design-tokens` là điểm dùng chung |
| Management Web | EXISTS | Frontend `apps/management-web/package.json`, React/Vite; `src/pages/AiSettingsPage.tsx` |
| Mobile Companion | EXISTS | Mobile `pubspec.yaml`: Flutter/Dart, Dio, Riverpod/Bloc, Supabase; `lib/core/network/api_client.dart` |
| Authentication/Authorization | EXISTS | `shared/security/SecurityConfig.java`: JWT resource server, method security, subject `sub`; `PermissionPolicy.java`; chưa chạy ma trận quyền runtime |
| User Profile/manual access plan | EXISTS | `identity/StudentPlanService.java`: BASIC/PRO, weekly usage, `consume`; không đồng nhất entitlement với token/provider quota; không đổi kích hoạt thanh toán |
| AI Router/fallback | EXISTS | `shared/ai/AiProviderRouter.java#execute`: task routes, media filter, timeout, bounded retry/jitter, circuit breaker, total budget |
| System Key administration | EXISTS | `shared/ai/AiSettingsService.java#runtime/save/credential`, `AiSecretCipher`, `AiSettingsController`; V117–V120 |
| Personal Key/resolver/preferences | MISSING | Chưa thấy personal credential ownership, source policy hoặc personal connections API trong module AI/migration/call site đã khảo sát |
| Model catalog/probe | PARTIALLY_IMPLEMENTED | `AiModelClient#listModels`, `AiSettingsService#authenticate/test`; catalog không chứng minh inference hoặc quyền production |
| Streaming/cancellation contract | MISSING | `AiGenerationRequest/Result` là request/response đồng bộ; adapters NVIDIA/additional đặt `stream=false`; không có stream/tool schema trên `AiModelClient` |
| Tool calling nghiệp vụ | MISSING | Mentor có JSON actionCard để gợi ý/điều hướng; chưa có registry, schema authorization, confirmation hay idempotent execution của Tutor |
| Main Web AI Tutor | PARTIALLY_IMPLEMENTED | `apps/main-web/src/app/student/ai-tutor/page.tsx`: thông báo chờ phát triển, không gửi chat; `StudentAiStatusCard` và navigation đã có |
| Mobile AI Mentor | PARTIALLY_IMPLEMENTED | `aimentor/AiMentorApplicationService#chat`, `/api/v1/ai-mentor/chat`; Mobile `AiMentorService#sendMessage`, `_messages` trong screen; history do client gửi, không có server conversation persistence |
| Test Bank/published content | EXISTS | `testing/application/ReadingVersionMaterializer`, `ReadingPublishedSnapshotSanitizer`, normalized version questions/evidence; không lấy draft builder làm nguồn hội thoại |
| Reading/Listening delivery/review | EXISTS | Cùng `StudentReadingDeliveryService`: `getAttempt/getResult/configureListeningTiming`, `ListeningReviewMetadata`; không có service Listening delivery độc lập trong thư mục application |
| Reading evidence/explanation | PARTIALLY_IMPLEMENTED | `StudentReadingDeliveryService#evidenceSpans/result`, `ReadingEvidenceOffsets`; có quote/offset/mode và lời giải theo dữ liệu đã biên soạn; độ phủ ngân hàng đề chưa xác minh |
| Listening transcript/timestamp | PARTIALLY_IMPLEMENTED | `ListeningReviewMetadata#apply`: `reviewAudio`, `questionReviewTimestamps`, offset có điều kiện hiển thị; cần kiểm tra từng version có transcript/timestamp thật |
| Writing evaluation | EXISTS | `writingevaluation/infrastructure/WritingAiEvaluator`, `WritingEvaluationApplicationService#requestAi/review`; student API request AI nhận subject; Tutor explanation adapter chưa có |
| Speaking evaluation/examiner | EXISTS | `StudentSpeakingDeliveryService`, `SpeakingEvaluationService`, `SpeakingExamSessionService`, `SpeakingTurnService`, `SpeakingAdaptiveFollowUpService`; teacher feedback có điều kiện PUBLISHED |
| Mistake Notebook | EXISTS | `adaptivelearning/application/AdaptiveJourneyService`, `StudentAdaptiveLearningController` `/mistakes`, `/mistakes/items`, `/mistakes/review`; Main `features/adaptive-learning/MistakeNotebook.tsx` |
| Learning Analytics | PARTIALLY_IMPLEMENTED | `reporting/application/StudentLearningInsightsService#get/getAttemptDetail` có aggregates; HTTP controller hiện tại là admin, không thể cấp nguyên payload đó cho Tutor học viên |
| Adaptive Learning/Knowledge Graph | PARTIALLY_IMPLEMENTED | `AdaptiveLearningApplicationService#process` nhận Reading event; `AdaptiveRecommendationEngine`, `AdaptiveStudioService`; graph/mastery có nguồn, tích hợp Tutor chưa có và worktree đang sửa |
| Vocabulary Notebook | EXISTS | `progress/application/StudentVocabularyApplicationService#notebook/addCard`, owner check topic/card; `StudentVocabularyController` |
| Flashcard/SRS | EXISTS | `progress/application/VocabularyStudyService#study/review`, ownership và review id; Main `features/flashcards`, Mobile `features/vocab_srs`; chưa xác nhận mọi mô hình SRS client/server đồng nhất |
| Practice Session | EXISTS | `testing/AdaptiveReadingPractice#start/startPlan`, `StudentPracticeCatalogService`, `StudentReadingDeliveryService#startOrResumeSelfPractice` |
| Assignment/Course data | EXISTS | `studentportal/application/StudentCourseWorkspaceService`, `StudentPortalService`; `assignment`, `academic` và các student delivery controllers; phải giữ course skill pair và membership |
| Runtime, provider permissions, AI quality | REQUIRES_VERIFICATION | Không chạy ứng dụng/model, không truy vấn dữ liệu vận hành; mã nguồn có mặt không đủ làm bằng chứng |

### 2.1. Inventory nơi gọi AI

Tìm `AiProviderRouter`, `execute(AiTaskType`, host provider và `/chat/completions`/`generateContent` trong backend. Các call site nghiệp vụ tìm được:

| Call site | Task hiện tại | Tích hợp đề xuất |
| --- | --- | --- |
| `testing/application/AiTestParserService#parse` | IMPORT | Luôn SYSTEM_ONLY, không tin provider/source từ client để vượt policy |
| `aimentor/application/AiMentorApplicationService#chat` | CHAT | Tự học có thể BYOK sau Phase 1; giữ hợp đồng Mobile cũ |
| `aimentor/application/QuickSpeakingService` | QUIZ | Phân nhóm riêng; không suy ra policy từ tên QUIZ; có nhánh chỉ Gemini khi yêu cầu media |
| `writingevaluation/infrastructure/WritingAiEvaluator` | WRITING | Tách official/self-practice bằng dữ liệu attempt/assignment phía server |
| `testing/application/SpeakingAiEvaluator` | SPEAKING | Tương tự Writing, không mở BYOK hàng loạt |
| `testing/application/SpeakingAdaptiveFollowUpService` | SPEAKING_FOLLOW_UP | Phân biệt examiner tự luyện với chính thức bằng session server |
| `dictionary/application/DictionaryApplicationService` | DICTIONARY | Lookup/translation có luồng public; BYOK yêu cầu authenticated owner; cache output cần đánh giá trước rollout |
| `testing/application/SpeakingVocabService` | DICTIONARY | Vocabulary/translation tự luyện, kiểm tra ownership và context |
| `shared/ai/presentation/AiSettingsController#trial` | Task được admin thử | Admin-only, system draft runtime; probe có thể phát sinh usage, không gọi trong Phase 0 |

Các HTTP adapter tập trung tại `shared/ai/infrastructure`: Gemini, NVIDIA và `AdditionalAiModelClients` (OpenAI, Anthropic, OpenRouter, custom). Speaking speech/audio services là dependency bổ sung cần regression khi thay transport; không mặc định TTS/STT cùng capability với text router.

### 2.2. Model/capability audit

`AiRoutingProperties` có defaults Gemini CHAT `gemini-3.5-flash-lite`, `gemini-2.5-flash`, `gemini-flash-latest`; IMPORT/QUIZ còn `gemini-2.5-pro`. NVIDIA defaults gồm `nvidia/nemotron-3-super-120b-a12b`, `nvidia/nemotron-3.5-lightning-30b-a3b`, `mistralai/mistral-nemotron`. Đây là **chuỗi trong source**, không khẳng định model tồn tại/khả dụng cho account. Runtime có thể thay bằng DB routes hoặc cấu hình môi trường; không truy xuất giá trị đó trong audit.

| Adapter | Khả năng trong code | Streaming/tool calling tại adapter | Khả năng model thực tế |
| --- | --- | --- | --- |
| Gemini | Text, khai báo image/audio; header `x-goog-api-key`; generateContent | Chưa có transport stream hay tool schema | REQUIRES_VERIFICATION theo model/account/region |
| NVIDIA | Text-only trong adapter hiện tại, kế thừa media capabilities=false | `stream=false`, chưa tool schema | REQUIRES_VERIFICATION; không suy từ model catalog |
| OpenAI/Anthropic/OpenRouter/custom | `AdditionalAiModelClients` text-only theo interface hiện tại | `stream=false`, chưa tool schema | REQUIRES_VERIFICATION; provider có khả năng không có nghĩa app đã tích hợp |

Phase 1/2 cần capability registry theo provider + model + task (text/image/audio/stream/tool/structured output), thông tin nguồn và lần xác minh. Không dùng boolean cấp provider để chứng minh mọi model hỗ trợ media. Không lựa chọn model mới theo tên/độ phổ biến trong Phase 0.

## 3. Current AI Data Flow

```mermaid
flowchart LR
    W[Management / Main Web] --> C[Controller + JWT / permission]
    M[Mobile Mentor: message + history + profile hints] --> MC[ai-mentor/chat: authenticated]
    C --> S[Business service: import / evaluate / dictionary]
    MC --> MS[AiMentorApplicationService]
    S --> R[AiProviderRouter]
    MS --> R
    DB[(AI settings V117–V120)] --> AS[AiSettingsService.runtime]
    ENV[Server config defaults] --> AS
    AS --> R
    R --> A[HTTP provider adapters]
    A --> P[External provider]
    P --> A
    A --> D[Result decoder / business DTO]
    D --> W
    D --> M
    MS --> F[On error: SMART_FALLBACK]
```

System secret precedence: defaults lấy từ `AiRoutingProperties`; stored `encrypted_key=null` giữ inherited default, chuỗi rỗng vô hiệu key, ciphertext được decrypt trong `runtime()`. View trả trạng thái/keySource, không trả clear key. Không thấy personal owner/source trong runtime.

`AiSecretCipher`: AES-GCM, IV ngẫu nhiên 12 byte, tag 128 bit, format `enc:v1:iv:ciphertext`; master nhận `APP_ENCRYPTION_KEY`, nếu thiếu thì fallback `SEPAY_MASTER_KEY`. Đây là phụ thuộc cấu hình cần ghi nhận, **không sửa tài chính hoặc thay khóa trong Phase 0**. `key_version` trong provider settings là revision của credential, không phải encryption key-ring identifier. Chưa có multi-key decrypt/reencrypt rotation workflow.

Router lọc provider cấu hình/media, duyệt routes, tối đa 0–3 retries/model theo policy, timeout và tổng budget. Circuit key hiện là `(provider, model, revision)` và provider cooldown `(provider, revision)`: không phân lập người sở hữu credential. `AbstractHttpAiModelClient#translate` làm sạch HTTP lỗi; 429/408/5xx gộp TRANSIENT, chưa truyền Retry-After cho router. `AiGenerationResult` chỉ có provider/model/content, thiếu token usage và finish/stream metadata.

Mentor backend nhận history/profile hints từ client, ghép prompt và trả JSON. Không nhận subject vào service để truy xuất hồ sơ chính chủ. Khi exception, trả `SMART_FALLBACK`; Mobile transport catch trả null rồi có local fallback. Nội dung này không phải bằng chứng rằng inference thành công hay phân tích dựa trên dữ liệu học tập chính thức. Không mở rộng cơ chế này thành Tutor mới.

## 4. Existing Components Reuse Matrix

| Nhu cầu | Thành phần tái sử dụng | Cách dùng và phần còn thiếu |
| --- | --- | --- |
| Route/provider invocation | `AiProviderRouter`, `AiModelClient`, HTTP adapters | Mở rộng typed execution context/capabilities; giữ execute cũ SYSTEM_ONLY để không đổi caller hiện hữu |
| Provider settings/audit | `AiSettingsService`, `AiSettingsRepository`, `AiSettingsController`, `AiSettingsPage` | Dùng trang AI admin hiện có; thêm policy/quota/usage, không nhân bản provider configuration |
| Secret storage | Pattern AES-GCM/redacted DTO trong `AiSecretCipher`, `AiSettingsService` | Thiết kế credential key-ring riêng cho BYOK, AAD owner/provider, rotation; không thay cipher tài chính |
| Student identity/plan | JWT subject, `PermissionPolicy`, `StudentPlanService` | Reuse permission/access decisions; BYOK không tự cấp PRO hay kích hoạt thanh toán; không gọi billing |
| Reading answer/evidence | `StudentReadingDeliveryService#getResult`, `AdaptiveReadingPractice#review`, `ReadingEvidenceOffsets` | Facade thuộc testing trả DTO tối thiểu, preserve resultVisible và solutionVisible; facade review hiện tại chưa mang đủ evidence/passage |
| Listening review | Cùng delivery service, `ListeningReviewMetadata` | Lấy transcript/audio metadata đã được phép; timestamp thiếu thì trả unavailable |
| Writing/Speaking results | Student delivery và evaluation services hiện có | Adapter chỉ lấy feedback đã cho học viên xem; không dùng admin evaluation endpoint |
| Mistakes/mastery/KG | `AdaptiveJourneyService`, `AdaptiveLearningApplicationService`, `AdaptiveStudioService` | Dùng application API hoặc facade công khai của module; không import repository; graph admin không tự trở thành student-readable |
| Analytics | `StudentLearningInsightsService`, `StudentPortalService` | Student-safe projection có release filter/time window/sample count, không trả nguyên admin DTO |
| Save vocabulary/create flashcard | `StudentVocabularyApplicationService#addCard` | Một thao tác nghiệp vụ hiện có, tránh lưu đôi cùng một từ khi user chọn cả vocabulary/flashcard |
| Due flashcards/reviews | `VocabularyStudyService#study/review` | Reuse lịch ôn; Tutor không cập nhật mastery thay review thật; kiểm tra `study` có side effect trước xếp loại tool read |
| Practice launch/search | `StudentPracticeCatalogService`, `AdaptiveReadingPractice#start/startPlan` | Dùng test version đã publish, owner + entitlement; idempotency request cần kiểm thử |
| Course/assignment context | `StudentCourseWorkspaceService`, student delivery APIs | Membership, deadline và release do backend quyết định; giữ cặp kỹ năng khóa |
| UI/assets | `packages/ui`, `packages/design-tokens/theme.css`, student shell, Phosphor, `public/images/spellie-examiner-2d` | Reuse assets chính thức, dark/light tokens; kiểm tra quyền dùng từng asset theo repo |
| Mobile interaction | Mentor screen, message/chip/action presentation, existing ApiClient | Giữ contract v1 và trạng thái hiện có; chuyển engine sau khi có parity/regression, không tạo backend chat riêng thứ hai |

## 5. Feature Gap Analysis

| Nhóm | Hiện tại | Khoảng trống cần xử lý trong Phase phù hợp |
| --- | --- | --- |
| Hybrid access | MISSING | Owner credential, 4 policies, trusted feature classification, consent, preferences, per-credential isolation |
| Quota/usage | PARTIALLY_IMPLEMENTED | Có plan weekly usage và admin probe limit; thiếu token accounting source/model/provider, reservation, concurrency toàn cụm, official budget allocation |
| Error taxonomy | PARTIALLY_IMPLEMENTED | Provider kinds có sẵn; thiếu credential disabled, owner/source quota, rate-limited/Retry-After riêng và tool/context errors |
| Conversations | MISSING | Persistence, CRUD/search/archive, feedback, dedupe, streaming/cancellation, retention |
| Contextual sidebar | MISSING | Không thấy engine/context API chung với Tutor; cần trusted context registry và exam integrity |
| Grounded explanation | PARTIALLY_IMPLEMENTED | Có source evidence; thiếu authorized Context DTO, citation validation và UI phân biệt curated/AI-generated |
| Personal analysis | PARTIALLY_IMPLEMENTED | Backend thống kê có sẵn; thiếu student-safe projection/coverage và Tutor/chart integration |
| Adaptive integration | PARTIALLY_IMPLEMENTED | Reading recommendation/mastery có code; thiếu Tutor adapter, không mở rộng kỹ năng khi chưa có thuật toán |
| Learning tools | MISSING | Registry, schemas, permission, preview/confirm token, transaction + idempotency, execution cards |
| Provider compliance/capability | REQUIRES_VERIFICATION | Cần account/tier/age/region/data policy/production evidence và model tests, không suy ra từ catalog |

Không khẳng định prerequisite đã điều khiển thứ tự luyện. Phase 5 phải trace thuật toán ở checkout được nghiệm thu, trả reason DTO từ backend và nêu quan hệ nào chỉ hiển thị graph.

## 6. Proposed Architecture — đề xuất

Giữ Modular Monolith. Dùng `shared.ai` cho transport, routing/capability và error kỹ thuật; mở rộng module `aimentor` hiện hữu cho use cases Tutor/conversation, user AI connections và learning orchestration. Nếu module lớn cần tách về sau, chỉ làm sau khi kiểm tra Modulith boundaries. Không tạo engine gọi provider song song.

```mermaid
flowchart TD
    UI[Main workspace / contextual sidebar / Mobile adapter] --> API[Authenticated aimentor application API]
    API --> CO[Conversation orchestration + ownership + dedupe]
    CO --> CX[Context registry + release/attempt checks]
    CX --> B[Public application facades: testing/progress/adaptive/reporting]
    CO --> CR[Credential Resolver: trusted feature + policy + consent]
    CR --> Q[Atomic quota/concurrency reservation]
    Q --> RT[Existing shared.ai Router: scoped execution]
    RT --> AD[Existing adapters + capability / stream extension]
    AD --> PR[Provider]
    CO --> TR[Allowlisted Tool Registry + authorization]
    TR --> CF[Preview / account-bound confirmation]
    CF --> B
    RT --> U[Usage + sanitized operational events]
```

### 6.1. Trusted execution context và resolver

Server tạo execution context gồm actor subject, verified permission/role, business origin, attempt/session/assignment identity, feature, policy revision, consent revision và request ID. Client chỉ gửi resource reference/lựa chọn ưu tiên; không có quyền quyết định feature, owner, official status hoặc actual credential source. Official status truy ngược attempt → assignment/placement/session do module sở hữu cung cấp.

Tách **feature nghiệp vụ** khỏi `AiTaskType` kỹ thuật: cùng WRITING có official và self-practice; cùng CHAT có Mentor/Tutor; QUIZ đang được QuickSpeaking sử dụng. Chưa thêm enum/task constraint migration trước khi thống nhất bảng mapping call site.

| Context đã xác minh | Policy khởi tạo đề xuất |
| --- | --- |
| Admin import/material generation/operations, official placement, teacher assignment grading | SYSTEM_ONLY, khóa override cá nhân |
| Tutor/Mistake Explanation tự học | SYSTEM_PREFERRED mặc định; PERSONAL_PREFERRED/PERSONAL_ONLY chỉ sau chọn và consent |
| Writing/Speaking/Examiner/Quick Speaking/Mentor/dictionary tự luyện hiện có | Giữ SYSTEM_ONLY trong lần rollout đầu; mở từng nhóm sau regression |

| Policy | Candidate order | Điều kiện fallback |
| --- | --- | --- |
| SYSTEM_ONLY | System | Không sang Personal |
| PERSONAL_ONLY | Personal của subject | Không sang System |
| SYSTEM_PREFERRED | System → Personal | Chỉ nếu personal consent còn hiệu lực cho feature/provider, model hỗ trợ và fallback policy cho phép |
| PERSONAL_PREFERRED | Personal → System | Chỉ nếu quyền/quota System cho phép và source fallback được cấu hình |

Không có consent Personal: bỏ Personal khỏi candidate set, kể cả System hết quota. Lựa chọn PERSONAL_ONLY thiếu key trả lỗi, không âm thầm đổi nguồn. Không reset quyền/entitlement vì đã có key riêng. Unknown/ambiguous official context: fail closed, không coi là tự luyện.

Execution handle chỉ chứa một credential đã resolve cùng owner/source, provider/model allowlist, quota reservation và deadline; không dùng `runtime()` tải tất cả personal keys. Router không tự tìm System secret khi Personal thất bại. Giữ signature execute cũ hoạt động SYSTEM_ONLY; migrate từng caller, không làm thay đổi System fallback hiện tại ngoài phạm vi được nghiệm thu.

Circuit/limiter key mới: credential opaque ID + version + provider/model + policy revision; System pool dùng ID system riêng. Không dùng clear key làm map key. Personal 401/429 chỉ ảnh hưởng credential tương ứng; provider outage đã xác minh mới dùng circuit provider chung. Không đổi official allocation thành lời hứa provider luôn còn quota.

### 6.2. Quota, usage, retry

Tách Smart IELTS allowance (account/feature/official reservation) với provider response quota. BYOK vẫn chịu giới hạn request, input/output tokens, concurrency và tools của Smart IELTS. Không đổi `StudentPlanService` thành subscription/payment resolver; những feature hiện tại giữ hành vi hiện hành.

Phase 1 bổ sung atomic reserve → invoke → settle/release theo request ID; concurrent requests trên nhiều instance không vượt limit. Token reserve theo upper bound output + input estimate; actual token provider nếu có, `usageKnown=false` khi thiếu. Không ghi 0 như usage thực khi không đo được. Retry tạo usage attempt riêng, parent request không tính gấp đôi quota logic. Cancellation có thể vẫn bị provider tính phí; phải lưu trạng thái usage unknown/pending reconciliation, không hoàn quota theo giả định.

429 nhận Retry-After (delta seconds hoặc HTTP date), cap trong deadline, không vòng lặp vô hạn; phân biệt 401/403, timeout, model unsupported và provider unavailable. Dùng bounded retry hiện có với budget theo request; không rotate account/key để né rate limit. Usage lưu provider/model/source/feature/outcome/time, latency, token measurement source; không lưu key, prompt hoặc response body trong operational logs.

### 6.3. Context, integrity, tools

Context reference gắn immutable test version + attempt + question key. Module testing kiểm tra owner, membership, attempt status, result visibility, solution visibility và nguồn dữ liệu trước trả projection. Kiểm tra lại mỗi lượt chat/tool/citation, sau reconnect và đổi conversation; không chỉ kiểm tra lúc tạo context. Cache có owner/version/release-policy key, invalidate khi quyền đổi; không chia sẻ cache chứa dữ liệu cá nhân giữa người dùng.

Exam đang làm/chưa cho xem kết quả: mặc định không attach nội dung câu hỏi/passage/transcript/đáp án của exam vào Tutor; chặn explanation/hint tools cho attempt, cho phép thông báo giới hạn. Đánh giá khả năng dùng hội thoại khác để hỏi lại nội dung đề; cần policy hoạt động thi theo account/context ở backend, không dựa cờ client. Không tuyên bố có thể nhận diện mọi nội dung đề do học viên tự gõ nếu chưa có giải pháp kiểm chứng; đây là residual risk phải nghiệm thu Phase 3.

Citation gồm sourceId/versionId/questionKey/quote/offset, kiểm tra quote có thật trong nguồn được phép; Listening timestamp chỉ từ metadata có sẵn. Thiếu curated explanation: UI báo thiếu, nếu cho phép sinh AI explanation thì gắn nhãn riêng và chỉ dựa nguồn được phép. Không tự tạo transcript/timestamp/điểm/band.

Tool registry Phase 6 chứa input/output JSON schema, permission, allowed contexts, read/write/side-effect classification, confirmation policy, timeout và idempotency. Validate server-side trước khi gọi module application API; cấm SQL/URL/file/endpoint tùy ý. Preview + confirmation opaque token bind actor/tool/normalized parameters/hash/context version/expiry, dùng một lần trong transaction; confirm lại vẫn trả execution result cũ theo idempotency. Model chỉ được nhận tool output đã lọc; chỉ backend trả success khi service thành công. Không đăng ký tool sửa điểm/mastery hoặc tài chính.

### 6.4. Conversation lifecycle/stream đề xuất cho Phase 2

Persist user message và generation record trước invoke. Một clientRequestId chỉ tạo một generation; stream có event ID/sequence. States: QUEUED, STREAMING, COMPLETED, CANCELLED, FAILED, INTERRUPTED; terminal transition atomic. Message partial không thành COMPLETED khi disconnect. Stop gửi cancellation cho backend; kiểm tra transport thực sự ngắt, không chỉ dừng render. Reconnect đọc generation state/events, không tự POST lại; regenerate tạo generation mới tham chiếu response cũ. Không fallback provider/source sau khi đã phát token nếu không có giao thức reset rõ ràng. Context window giới hạn bằng token budget, summary có provenance, không tóm tắt thành chỉ dẫn có quyền cao hơn.

## 7. Database Change Plan — đề xuất, chưa có migration

Không đổi bảng tài chính, payment activation, SePay/e-invoice hoặc migrations đã áp dụng. Migration AI hiện có V117–V120 được giữ nguyên. Không đặt số phiên bản mới: V132–V136 đang xuất hiện trong worktree, phải kiểm tra số còn trống ngay trước Phase 1.

| Phase | Bảng/nhóm đề xuất | Thuộc tính/constraint/index chính |
| --- | --- | --- |
| 1 | `ai_personal_connections` | UUID, owner FK theo user convention thực tế, provider FK/validated ID, ciphertext, encryption key ID, credential version, masked suffix, state, checked/used timestamps, optimistic revision; unique(owner,provider) nếu mỗi provider một active key; owner/state index; admin không có decrypt API |
| 1 | `ai_feature_access_policies` | Feature + trusted origin, source policy, enabled/kill switch, model allowlist và revision; official origins bất biến SYSTEM_ONLY ở backend |
| 1 | `ai_user_preferences` + consent records | Owner + feature preference; consent scope/provider/version/time/revoked time; không nhận consent owner từ body |
| 1 | `ai_usage_requests`, `ai_usage_attempts`, quota reservations/counters | Unique(owner,feature,clientRequestId); source/credential opaque reference, provider/model, measured/estimated tokens, outcome, timestamps; owner/time + feature/time indexes; counter atomic/lock và reservation expiry |
| 2 | `ai_conversations`, `ai_messages`, `ai_generations`, feedback | Owner FK, archive/deleted status, title, timestamps; message order unique; generation idempotency/event seq; owner/updated index, tìm kiếm scoped owner; retention policy |
| 3 | Context references | Immutable source/version/resource IDs và permission snapshot metadata; snapshot không thay thế live authorization; không nhân bản answer keys không cần thiết |
| 6 | Tool executions/confirmations | Owner, tool, params digest, context version, expiry, state, idempotency unique; output references thay raw sensitive payload |

Encryption: authenticated encryption + AAD(owner/provider/credential ID), secret-managed key-ring tách DB, active key ID, decrypt old key IDs khi rotate. BYOK dùng dedicated secret namespace, không dựa khóa tài chính. Backfill/rotation là job có audit và resume, không log plaintext. Metadata retained chỉ theo retention đã chốt, xóa credential thu hồi quyền dùng ngay, không giữ ciphertext trong audit. Bản backup cần chính sách retention/khóa riêng, không hứa xóa tức thời khỏi backup.

RLS/revoke theo pattern V117–V120 cho bảng mới; backend owner predicates vẫn bắt buộc. Migrations additive, null/default an toàn, PostgreSQL Testcontainers; kiểm tra schema drift và mixed app versions. Rollback: tắt feature flags, chạy code cũ SYSTEM_ONLY, giữ bảng mới để bảo toàn dữ liệu, không drop/repair Flyway hay sửa migration cũ. Key rotation cần rollback key-ring, không được thay/xóa khóa cũ trước khi kiểm chứng reencrypt. Phase 0 không chạy bất kỳ bước nào ở đây.

## 8. API Contract Plan — đề xuất

API hiện hữu giữ nguyên: admin `/api/v1/admin/settings/ai` và provider credential/authenticate/custom/test/trial/history; Mentor `POST /api/v1/ai-mentor/chat`; student vocabulary, adaptive-learning và attempt APIs. Không expose admin learning-insights cho học viên.

Đường dẫn trong bảng gồm prefix `/api/v1`. UUID, ISO-8601 timezone, `PageResponse<T>` và `ApiError(code,message,path,timestamp)` theo repository; output không chứa secret. Không có endpoint mới được triển khai trong Phase 0.

| Phase | Method/path đề xuất | Input/response và kiểm soát |
| --- | --- | --- |
| 1 | GET `/student/ai/connections` | Subject owner; list metadata `{id,provider,maskedKey,state,checkedAt,lastUsedAt,revision}`; empty list khác lỗi |
| 1 | PUT `/student/ai/connections/{provider}` | `{apiKey,revision}` write-only; server allowlist provider; key chỉ trong HTTPS body; response metadata; optimistic 409 |
| 1 | PATCH/DELETE `/student/ai/connections/{id}` | PATCH `{enabled,revision}`; DELETE thu hồi/xóa ciphertext, 204; ID phải thuộc subject, sai owner trả 404 |
| 1 | POST `/student/ai/connections/{id}/test` | Explicit test, rate limit; kết quả authentication/inference/model compatibility tách biệt; thông báo có thể phát sinh usage trước bấm; không lưu raw provider body |
| 1 | GET/PUT `/student/ai/preferences` | `{feature,preference,consentVersion}` là lựa chọn, server trả effective policy + consent state; không override official feature |
| 1 | GET `/student/ai/usage` | Period + feature filter validated; internal limits/used/reserved, provider quota unknown nếu không có nguồn |
| 1 | GET/PUT `/admin/settings/ai/access-policies` | Admin-only, revision và official immutable constraints; reuse AI Administration |
| 1 | GET `/admin/settings/ai/usage` và `/personal-connection-statistics` | Aggregates/metadata, không raw key; period/provider/model/source filters, pagination khi là list |
| 2 | GET/POST `/student/ai/conversations` | List page/size/sort/query/archive scoped subject; create trả 201 `{id,title,createdAt}` |
| 2 | GET/PATCH/DELETE `/student/ai/conversations/{id}` | Ownership mỗi thao tác; title/archive update revision; delete theo retention đã duyệt |
| 2 | GET/POST `/student/ai/conversations/{id}/messages` | POST `{clientRequestId,text,contextRef?,attachmentIds?}` → 202 `{messageId,generationId,status,eventsUrl}`; no client role/owner/actual source |
| 2 | GET `/student/ai/generations/{id}/events?after={sequence}` | Authenticated fetch SSE: metadata, delta, usage, completed/cancelled/error; không token trong URL; event chứa actual source/provider/model khi đã resolve |
| 2 | POST `/student/ai/generations/{id}/cancel` | Owner, idempotent; trả terminal/current status, không đồng nghĩa provider chưa tính phí |
| 2 | POST `/student/ai/messages/{id}/regenerate` hoặc `/feedback` | ClientRequestId cho regenerate; feedback bounded enum/comment; ownership |
| 3 | POST `/student/ai/context/resolve` | Reference `{kind,attemptId,questionKey}`; authoritative release checks, minimal allowed DTO + source references |
| 6 | POST `/student/ai/tool-actions/{id}/confirm` | One-time token + idempotency; server binds actor/params/context; response execution state và persisted result |

Error mapping đề xuất dùng code trong ApiError, không đổi envelope: INVALID_CREDENTIAL/CREDENTIAL_DISABLED 422; SYSTEM_QUOTA_EXCEEDED/PERSONAL_QUOTA_EXCEEDED/PROVIDER_RATE_LIMITED 429 (Retry-After khi biết); PROVIDER_UNAVAILABLE 503; MODEL_NOT_SUPPORTED 422; REQUEST_TIMEOUT 504; ACCESS_DENIED 403; CONTEXT_NOT_AVAILABLE 404/409 tùy resource/visibility; TOOL_EXECUTION_FAILED 422 hoặc 503 tùy nguyên nhân. 401 chỉ cho JWT/session không hợp lệ; sai owner 404; revision/idempotency body conflict 409; schema invalid 400. Chốt với global handler/test convention trước Phase 1, không rò provider payload.

Attachment contract Phase 2 chỉ bật nếu có upload flow an toàn, model hỗ trợ, owner/size/MIME/retention kiểm chứng; nếu chưa đủ thì disabled có lý do, không tạo nút đính kèm không hoạt động.

## 9. UI/UX Design Plan — đề xuất, không có UI mới

Giữ `/student/ai-tutor`, student shell, navigation và tokens hiện có. DESIGN.md quy định Outfit, sắc hồng/xám, surface light/dark, Phosphor, target 44px, reduced motion; tái sử dụng Spellie chính thức dưới `public/images/spellie-examiner-2d` sau chọn asset phù hợp. Không tự đổi tên toàn hệ thống hay palette.

Desktop: ba vùng co giãn trong workspace, trái khoảng 240px lịch sử, giữa flex có cột nội dung dễ đọc, phải khoảng 320px context; hai panel có nút collapse và trạng thái focus. Đây là kích thước khởi đầu để kiểm chứng, không thay responsive tokens chung. Header gọn; nội dung/chip hoặc tin nhắn đầu tiên xuất hiện ở viewport 1366×768. Không dùng hàng loạt card đồng dạng; context đọc dạng nguồn/outline, chỉ action/result dùng card.

Sidebar trái: new conversation, search debounced, history theo ngày, rename/archive/delete có xác nhận, link AI Connections. Conversation mới không tạo nhiều bản khi click lặp. Trung tâm: welcome/chips nghiệp vụ khi empty; Markdown/table/math có sanitize; streaming/stop/copy/feedback/regenerate gắn trạng thái backend; actual source badge hiển thị cả khi provider fallback. Citation mở panel phải và đúng nguồn/question. Context unavailable/answer locked không render nội dung bị chặn.

Panel phải: attempt/question, câu trả lời người học, solution được phép, passage/transcript/evidence offsets/audio timestamp có nguồn, vocabulary/KC/recommendations. Curated explanation và AI explanation có nhãn phân biệt. Contextual sidebar trên review page dùng cùng conversation ID, transport, source selection và context registry với workspace, không có chat store/backend riêng.

390×844: một vùng chat chính; lịch sử là drawer, context là drawer/bottom sheet; tránh hai modal chồng; focus trap/return, Escape và aria labels. Kiểm chứng keyboard, screen reader notices và `prefers-reduced-motion`; light/dark theo cơ chế ứng dụng.

AI Connections là route student settings dự kiến `/student/settings/ai-connections`, liên kết từ Tutor; kiểm tra settings route convention trước hiện thực. Chọn System/Personal theo effective feature policy; password input chỉ trong memory, không local/sessionStorage hoặc URL. Save thành công xóa input, hiển thị masked metadata, replace/disable/delete và checked/used time. Test button thông báo provider call có thể phát sinh usage. Nếu feature SYSTEM_ONLY, hiện giải thích và disabled selection có lý do. Không hiển thị quota provider giả. Hiển thị consent, data destination và khả năng phí theo provider/tier đã xác minh.

Management mở rộng `AiSettingsPage` hiện có ba tabs providers/models/operations thành các nhóm policy/quota/usage/personal metadata theo nhu cầu; giữ editor revision/dirty/error patterns, không thêm trang provider trùng. Admin không có reveal/decrypt/export personal key.

Các trạng thái phải có trong mỗi flow: loading, empty, ready, validation error, saving/testing, disabled, quota exhausted, provider limited/unavailable, connection interrupted, cancelled, partial response, permission expired, retry. HTTP failure không biến thành empty list hoặc fallback mẫu. Phase 0 không có ảnh chụp UI mới vì không thay UI/không mở browser.

## 10. Security Threat Model

Tài sản: key System/Personal, dữ liệu học viên, answer keys/evidence chưa công bố, conversation, tool permissions/quota. Trust boundaries: client → authenticated API → application policy → module facades → provider, và DB/secret store/log/backup. Message, passage, transcript, history và output LLM đều là dữ liệu không đáng tin để ra lệnh.

| Threat | Tác động | Biện pháp thiết kế / phép kiểm chứng bắt buộc |
| --- | --- | --- |
| IDOR connection/conversation/attempt | Dùng key hoặc đọc bài người khác | Subject-derived owner trong mọi query + A/B tests GET/update/test/delete/stream/tools, admin cũng không decrypt |
| Client giả feature/self-practice | Personal trả phí cho nghiệp vụ chính thức | Resolve assignment/placement/session server; signed context không thay live check; tamper tests |
| Key leakage | Lộ credential/log/LLM/browser | HTTPS, AEAD/key-ring, write-only DTO toString redacted, logging filters/APM exclusion, no prompt/URL/localStorage; test fake canary key across responses/logs/errors |
| Shared circuit poisoning | Personal key A ảnh hưởng B/System | Opaque credential-scoped circuit/limiter; concurrency tests A401/A429 → B/System vẫn hoạt động |
| Silent paid fallback | Phát sinh phí ngoài lựa chọn | Versioned consent + resolver candidate policy; bảng 4 policies × failures × consent tests |
| Prompt injection trong source/history/tool output | Lộ đáp án, thực thi tool trái phép | Structured context đánh dấu untrusted, allowlist schemas và live authorization độc lập LLM; adversarial source/message tests |
| Exam answer leakage | Bypass kết quả khóa | Testing-owned release projection, recheck mỗi turn/tool/context, cấm attach active exam; cross-conversation/cache/reconnect tests |
| Tool replay/tampered confirmation | Ghi học tập sai hoặc lặp | Actor+params+context-bound expiring token, unique idempotency và atomic execute; replay/race/timeout tests |
| HTML/Markdown injection | XSS, đánh cắp session | Sanitize rendering, controlled link protocols, no raw HTML/script; attachment MIME/content validation |
| Custom endpoint SSRF | Gửi secret ra host trái phép/nội bộ | Reuse `CustomAiEndpoint` + redirects disabled; BYOK chỉ allowlisted configured providers, không student baseUrl; DNS rebinding/egress cần xác minh thêm |
| Quota race/DoS/retry storm | Vượt allowance/cost, chiếm official pool | Atomic reservations, distributed concurrency, bounded prompt/tools/retry/deadline, respect Retry-After, load/race tests |
| Over-sharing/retention | Gửi PII/feedback chưa công bố | Minimal DTO, no admin profile dump, owner-scoped caches, data policy/age/provider gates, retention/purge/backup tests |
| Rotation/config dependency | Mất giải mã hoặc ảnh hưởng tài chính | BYOK key-ring tách namespace; không đổi SePay key; dry run reencrypt + rollback trên dữ liệu test |

Hiện có: JWT/method security, admin-only AI config, cipher GCM, redacted credential/runtime DTO, sanitized provider exceptions, no redirects. Chưa thực thi penetration/security integration tests trong audit; không khẳng định hệ thống không rò secret chỉ từ việc thấy các biện pháp này.

### 10.1. Provider eligibility review — nguồn truy cập 15/12/2026

Đây là rà soát sơ bộ theo nguồn công khai, không xác nhận quyền của account/tier vận hành. Phải lưu provider + agreement version + tuổi/region được hỗ trợ + tier/data-use + production permission + approver trước activation. Unknown → không bật BYOK/student rollout mới; không tự tắt/đổi provider hiện hành trong Phase 0.

| Provider | Nguồn chính thức và kết quả sơ bộ | Gate còn lại |
| --- | --- | --- |
| Gemini | [Gemini API Additional Terms](https://aistudio.google.com/docs/terms): yêu cầu API user từ 18 tuổi và không dùng API client hướng tới/có khả năng được người dưới 18 truy cập; unpaid data có thể được dùng để cải thiện và review; paid treatment khác | Xác minh tập học viên/tier/region và dữ liệu; không coi trả phí tự giải quyết hạn chế tuổi |
| OpenAI | [Services Agreement](https://openai.com/policies/services-agreement/) cho phép tích hợp ứng dụng; có điều kiện consent cho minors và hạn chế transfer key/circumvent limits; [Under-18 API guidance](https://developers.openai.com/api/docs/guides/safety-checks/under-18-api-guidance) đặt safeguard và điều kiện dữ liệu trẻ em | BYOK custody/account permission, data retention/DPA/tier và quy trình minors cần review riêng |
| Anthropic | [Commercial Terms](https://www.anthropic.com/legal/commercial-terms): API thuộc commercial terms, cho phép sản phẩm cho end users, không train trên Customer Content theo điều khoản này | Chưa kết luận tuổi từ consumer terms; cần Usage Policy, minors safeguards, region, retention và account-specific production terms |
| OpenRouter | [Terms](https://openrouter.ai/terms), bản hiển thị 31/08/2026: minimum 18 cho người dùng dịch vụ, credentials/charges và organizational settings | Cần xác định end-user applicability; từng upstream model/provider có data policy/region riêng, không coi aggregator là một chính sách chung |
| NVIDIA | Không lấy được nội dung URL trial terms trong lần mở web của audit | REQUIRES_VERIFICATION: trial/developer permission không là production approval; cần đúng hợp đồng account/model license/age/data terms |
| Custom | Không thể xác định chỉ từ OpenAI-compatible protocol | REQUIRES_VERIFICATION theo nhà cung cấp, model license, lưu trữ, region và quyền thương mại |

Không có bằng chứng đã đáp ứng tất cả gates; không activate provider hay gọi key thật. Số quota provider còn lại chỉ hiển thị nếu API trả dữ liệu có định nghĩa rõ; không suy từ internal usage.

## 11. Phase Roadmap

| Phase | Công việc sau khi Phase trước nghiệm thu | Điều kiện ra |
| --- | --- | --- |
| 0 | Hồ sơ khảo sát/thiết kế này | Hồ sơ có nguồn, trạng thái và giới hạn; project owner review, chưa mặc định nghiệm thu |
| 1 | Connections, resolver/policies, key-ring, usage/quota, admin extensions | A/B ownership, official SYSTEM_ONLY, no secrets, consent/no unexpected fallback, circuit isolation + regression; provider gates |
| 2 | Persistent common conversation engine, Tutor workspace, streaming/cancel/search/feedback | Actual provider hoặc fake ghi rõ trong test; persistence, dedupe, interrupted semantics, actual source; Mobile v1 không hỏng |
| 3 | Context registry, review sidebar, source-grounded explanation | Owner/release/exam gating, verified citations, missing-data honesty, Listening timestamp source |
| 4 | Student-safe analytics projections và structured chart cards | Time/source/sample count, no fabricated metrics/band, unpublished feedback excluded |
| 5 | Reading adaptive explanation + existing launch actions | Real recommendation/resource, reason DTO, no mastery writes, no unsupported prerequisite claims |
| 6 | Registry, previews/confirmations, bounded tool execution/cards | Authorization/schema/idempotency/race/confirmation binding và real service outcome |
| 7 | Functional/security/reliability/AI evaluation + readiness | Evidence-based results, migration/rollback/retention/monitoring/provider permission reviewed; không tự deploy |

BYOK hiện hữu rollout nhóm: Tutor/mistake explanation trước, sau đó từng nhóm Mentor/Quick Speaking/dictionary, Writing/Speaking tự luyện, Examiner tự luyện; mỗi nhóm có owner, regression baseline, allowlist, feature flag và rollback. Đây là thứ tự đề xuất, không triển khai trong Phase 0.

## 12. Acceptance Criteria

### 12.1. Phase 0 evidence checklist

- [x] Đọc TARGET_PHASE, workspace/repository instructions và kiểm tra worktree trước thay đổi.
- [x] Inventory ba ứng dụng/backend, call sites, System Key, router/retry/fallback/capabilities có source anchors.
- [x] Reuse matrix và gaps có trạng thái EXISTS/PARTIALLY_IMPLEMENTED/MISSING/REQUIRES_VERIFICATION.
- [x] Có current flow, proposed architecture, database/API/UI plans, threat model, roadmap và risk register.
- [x] Phân biệt static audit với runtime; không tạo kết quả build/unit/AI evaluation giả.
- [x] Hồ sơ baseline và kết quả so hash được ghi riêng, có báo chênh lệch; xem verification.json/handover.
- [ ] Checkout giữ nguyên hash trong suốt khảo sát — không đạt vì có source drift bên ngoài thao tác ghi hồ sơ.
- [ ] Người quản lý dự án nghiệm thu thiết kế Phase 0. Agent không tự đánh dấu điều này.

### 12.2. Verification plan cho Phase 1 trở đi — chưa chạy

Phase 1: focused `AiSecretCipherTests`, `AiProviderRouterTests`, `AiOperatingPolicyTests`, HTTP adapter tests, `AiSettingsIntegrationTests` hiện có + tests mới về personal ownership/consent/policy/circuit/quota/rotation; PostgreSQL migration tests. Sau thay code cần backend `mvn verify`, frontend `pnpm typecheck`/`pnpm build` theo AGENTS.md trong môi trường QA không giao dịch tài chính; serialize startup/build hoặc output riêng như repository yêu cầu. Không coi tên test hiện có là bằng chứng đã pass trong lượt này.

Phase 2–3: persistence/reconnect/cancel/duplicate-submit API tests; A/B conversation/context tests; active mock exam và delayed release; curated/AI evidence phân biệt, offsets/timestamps đúng nguồn. Frontend browser checks 1366×768 và 390×844 light/dark/keyboard, screenshot có primary content. Mobile regression bằng Flutter tests/real dev backend cho Mentor contract v1, không biến local fallback thành kết quả provider.

Phase 4–6: deterministic DTO statistics/recommendation fixture, coverage/sample counts, no unauthorized mastery/grade update; tool param tampering/confirmation replay/multi-click/concurrent execution, verified real result cards. Phase 7 AI benchmark cần câu hỏi/chuyên gia IELTS đánh giá chất lượng riêng; unit tests không thay chuyên môn.

## 13. Risk Register

| ID | Mức | Bằng chứng/rủi ro | Xử lý và thời điểm | Residual / người xác minh |
| --- | --- | --- | --- | --- |
| R01 | Cao | Circuit router không có credential owner | Scope credential trước BYOK, Phase 1 | QA A401/A429 không ảnh hưởng B/System |
| R02 | Cao | Cipher fallback `SEPAY_MASTER_KEY`, chưa key-ring | BYOK namespace/key-ring độc lập, không sửa financial config | Backend/security; rotation/restore test |
| R03 | Cao | Task enum không phân biệt official/self-practice | Business-origin resolver, locked SYSTEM_ONLY | Backend + QA assignment/placement tampering |
| R04 | Cao | Provider tuổi/data/production chưa đủ bằng chứng | Eligibility gate, provider/feature kill switch | Project owner xác minh hợp đồng/account; chưa pass |
| R05 | Cao | Mentor fallback có thể che provider failure, client hints không authoritative | Tutor dùng explicit error/source; migrate Mentor có compatibility plan | Mobile QA, không sửa trong Phase 0 |
| R06 | Cao | Đáp án có thể lộ qua context/tool/cache/analytics | Live release facade, exam account/context policy | Security QA; free text copying vẫn cần giải pháp/thỏa thuận |
| R07 | Cao | Usage chưa có provider tokens, quota/concurrency chưa thống nhất | Atomic reserve/settle và unknown usage | Backend/load QA; provider quota không được bảo đảm |
| R08 | Vừa | Current adapters không stream/tools, interface override key có default bỏ qua key | Capability + explicit-key adapter tests, stream/cancel extension | Backend; cấm personal route nếu adapter chưa chứng minh dùng đúng key |
| R09 | Vừa | Model defaults không chứng minh account support | Catalog + explicit approved inference tests với dữ liệu tổng hợp | Ops/QA, không chạy trong Phase 0 |
| R10 | Vừa | Evidence/transcript/timestamps có thể thiếu trong content | Availability/provenance DTO, honest missing state | Content owner + QA từng fixture |
| R11 | Cao | Admin analytics có thể gồm dữ liệu chưa công bố | Student-safe projection, no admin endpoint reuse | Reporting/testing owner + QA |
| R12 | Vừa | Adaptive đang dirty/untracked, scope Reading | Freeze baseline/reinspect trước tích hợp; no duplicate algorithm | Project owner nghiệm thu thuật toán trước Phase 5 |
| R13 | Vừa | Custom URLs DNS/egress và model data policy | Allowlist, outbound network restrictions, SSRF tests | Infrastructure/security; chưa runtime verify |
| R14 | Vừa | Duplicate tools/reconnect retries/partial response | Idempotency + atomic status/confirm, no auto repeat POST | Backend/frontend QA Phase 2/6 |
| R15 | Vừa | Conversation retention/backup deletion chưa định nghĩa | Chốt retention, audit data minimization và purge jobs | Project owner/security trước persist production |

Các risk là kết quả khảo sát/thiết kế, không phải thay đổi đã áp dụng. Không risk nào trong hồ sơ này cấp quyền sửa luồng tài chính hoặc triển khai phase tiếp theo.

## 14. Source Evidence Index

Các liên kết sau là nguồn chính để review trực tiếp; SHA-256 và trạng thái dirty/untracked được lưu trong baseline. Symbol mô tả ở các bảng trên xác định phần cần đọc trong tệp.

| Nhóm bằng chứng | Tệp nguồn |
| --- | --- |
| Backend stack | [pom.xml](../../pom.xml) |
| Router/circuit/retries | [AiProviderRouter](../../src/main/java/com/theieltsspells/shared/ai/AiProviderRouter.java) |
| System key precedence/runtime | [AiSettingsService](../../src/main/java/com/theieltsspells/shared/ai/AiSettingsService.java) |
| AEAD/master-key dependency | [AiSecretCipher](../../src/main/java/com/theieltsspells/shared/ai/AiSecretCipher.java) |
| Request/capability contract | [AiGenerationRequest](../../src/main/java/com/theieltsspells/shared/ai/AiGenerationRequest.java), [AiModelClient](../../src/main/java/com/theieltsspells/shared/ai/AiModelClient.java), [AiGenerationResult](../../src/main/java/com/theieltsspells/shared/ai/AiGenerationResult.java) |
| Model defaults | [AiRoutingProperties](../../src/main/java/com/theieltsspells/shared/ai/AiRoutingProperties.java) |
| Error sanitation/Retry-After gap | [AbstractHttpAiModelClient](../../src/main/java/com/theieltsspells/shared/ai/infrastructure/AbstractHttpAiModelClient.java) |
| Text adapter stream=false | [AdditionalAiModelClients](../../src/main/java/com/theieltsspells/shared/ai/infrastructure/AdditionalAiModelClients.java) |
| System administration authorization | [AiSettingsController](../../src/main/java/com/theieltsspells/shared/ai/presentation/AiSettingsController.java) |
| AI schema | [V117](../../src/main/resources/db/migration/V117__ai_system_settings.sql), [V118](../../src/main/resources/db/migration/V118__ai_providers_and_task_controls.sql), [V119](../../src/main/resources/db/migration/V119__ai_operations_and_audit_details.sql), [V120](../../src/main/resources/db/migration/V120__custom_ai_providers.sql) |
| Mentor backend/fallback | [AiMentorApplicationService](../../src/main/java/com/theieltsspells/aimentor/application/AiMentorApplicationService.java), [AiMentorController](../../src/main/java/com/theieltsspells/aimentor/presentation/AiMentorController.java) |
| Main Tutor placeholder | [StudentAITutorPage](../../../the-ielts-spells-frontend/apps/main-web/src/app/student/ai-tutor/page.tsx) |
| Existing AI admin UI | [AiSettingsPage](../../../the-ielts-spells-frontend/apps/management-web/src/pages/AiSettingsPage.tsx) |
| Mobile hints/history/fallback | [AiMentorService](../../../the-ielts-spells-mobile/lib/features/ai_mentor/services/ai_mentor_service.dart), [Mentor screen](../../../the-ielts-spells-mobile/lib/features/ai_mentor/presentation/ai_mentor_screen.dart), [ApiClient](../../../the-ielts-spells-mobile/lib/core/network/api_client.dart) |
| Review ownership/visibility/evidence | [StudentReadingDeliveryService](../../src/main/java/com/theieltsspells/testing/application/StudentReadingDeliveryService.java), [ListeningReviewMetadata](../../src/main/java/com/theieltsspells/testing/application/ListeningReviewMetadata.java), [AdaptiveReadingPractice](../../src/main/java/com/theieltsspells/testing/AdaptiveReadingPractice.java) |
| Speaking released feedback | [StudentSpeakingDeliveryService](../../src/main/java/com/theieltsspells/testing/application/StudentSpeakingDeliveryService.java) |
| Writing workflow | [WritingEvaluationApplicationService](../../src/main/java/com/theieltsspells/writingevaluation/application/WritingEvaluationApplicationService.java) |
| Adaptive Reading scope | [AdaptiveLearningApplicationService](../../src/main/java/com/theieltsspells/adaptivelearning/application/AdaptiveLearningApplicationService.java), [AdaptiveRecommendationEngine](../../src/main/java/com/theieltsspells/adaptivelearning/application/AdaptiveRecommendationEngine.java) |
| Mistake Notebook APIs | [StudentAdaptiveLearningController](../../src/main/java/com/theieltsspells/adaptivelearning/presentation/StudentAdaptiveLearningController.java) |
| Analytics admin boundary | [StudentLearningInsightsController](../../src/main/java/com/theieltsspells/reporting/presentation/admin/StudentLearningInsightsController.java), [StudentLearningInsightsService](../../src/main/java/com/theieltsspells/reporting/application/StudentLearningInsightsService.java) |
| Vocabulary ownership / SRS | [StudentVocabularyApplicationService](../../src/main/java/com/theieltsspells/progress/application/StudentVocabularyApplicationService.java), [VocabularyStudyService](../../src/main/java/com/theieltsspells/progress/application/VocabularyStudyService.java) |
| Manual access limits | [StudentPlanService](../../src/main/java/com/theieltsspells/identity/StudentPlanService.java) |
| Existing design rules | [DESIGN.md](../../../the-ielts-spells-frontend/DESIGN.md) |
| Existing regression test source, not run | [AiProviderRouterTests](../../src/test/java/com/theieltsspells/shared/ai/AiProviderRouterTests.java), [AiSettingsIntegrationTests](../../src/test/java/com/theieltsspells/shared/ai/AiSettingsIntegrationTests.java) |
