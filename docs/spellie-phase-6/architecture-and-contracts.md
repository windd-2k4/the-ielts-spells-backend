# Learning Tool Calling: registry, contracts và vận hành

Phạm vi: development/test. Xem kết quả thực chạy trong `verification.json` và `handover.md`; mô tả thiết kế không thay thế bằng chứng kiểm thử.

## Phân chia trách nhiệm

```mermaid
flowchart LR
  UI[Tutor Workspace] --> CE[Conversation Engine]
  CE --> HR[Hybrid resolver: policy, consent, quota, credential pin]
  HR --> P[Native provider transport]
  P --> R[Closed LearningToolRegistry]
  R --> A[LearningToolActionService]
  A --> Q[Owner read facades]
  A --> DB[(AI proposals, audit, receipts)]
  UI -->|Explicit confirm: ID + revision + UUID| A
  A -->|Validated transaction| O[Progress / Testing owner operations]
```

LLM chỉ chọn tên công cụ và đề xuất arguments. Backend lấy owner từ JWT, schema từ registry, dữ liệu từ owner facade. Không có endpoint execute-by-name, SQL/shell/file/URL tool, generic agent framework hoặc router thay thế. JSON trong Markdown không được dispatch. Kết quả đọc được đưa vào một lượt suy luận độc lập dưới dạng dữ liệu user không tin cậy; không giả lập protocol function-response continuation. Narrative chọn công cụ bị bỏ khi có native call; thông báo tạo preview và receipt do Backend sinh.

## Registry inventory và owner mapping

Tất cả 16 công cụ có schema version 1, authority `student`, scope `JWT_SUBJECT_ONLY`, context `AUTHORIZED_SELF_LEARNING`. Các nguồn chỉ xuất hiện sau release/ownership/active-exam gates; đầu vào không có owner/role/mastery/priority/URL/SQL. Input là object đóng, cấm field lạ và null, tối đa 8,192 UTF-8 bytes, integer 1..40, UUID và chuỗi có giới hạn. Dấu `?` là optional. Schema máy đọc được tại GET `/tutor/tools`; schema input trong `LearningToolRegistry`, typed action output tại `LearningAction` / `tutor-tools.ts`.

| Công cụ | Input | Output thực tế / giới hạn | Owner service / nguồn | Confirmation |
| --- | --- | --- | --- | --- |
| get_learning_profile | `{}` | Tổng hợp 30 ngày, counts, skills/types, goals, limitations | `LearningContextService` → `TutorLearningAnalysis` | Không; chỉ đọc |
| get_recent_attempts | `{}` | References các bài đã hoàn thành, được xem kết quả trong 30 ngày | Cùng analysis facade, không lấy bài đang thi | Không |
| get_pending_assignments | `{}` | Counts available/submitted; không phải danh sách lịch học mới | Cùng analysis facade | Không |
| get_study_goal | `{}` | Overall/Reading hiện tại + link, phân biệt target với achieved | `TutorLearningAnalysis.goals` | Không |
| get_mistake_summary | `{}` | Tối đa 2 attempt × 3 câu sai Reading đã release | `TutorLearningSources.mistakeOptions/items` + context gates | Không |
| get_question_evidence | `attemptId, questionKey` | Câu Reading/Listening sở hữu, đáp án/giải thích đã công bố, evidence có thật | `TutorLearningSources.questionReference/resolve` | Không |
| get_due_flashcards | `topicId?` | Due/new counts và tối đa 5 thẻ; không tự review | `TutorVocabularyActions` → `VocabularyStudyService.study` | Không |
| search_vocabulary | `query?, topicId?` | Tối đa 5 thẻ riêng của học viên | `TutorVocabularyActions.search` | Không |
| get_adaptive_profile | `{}` | Reading components + evidence/status/model version, recommendation đã lưu; summary có giới hạn | `TutorAdaptiveSource` qua context resolver | Không |
| get_adaptive_recommendations | `{}` | Recommendation hiện tại và lý do hệ thống đã lưu; có thể rỗng | Cùng facade; không gọi refresh/accept/start | Không |
| get_knowledge_component | `componentCode` | KC Reading đang active, evidence và quan hệ phạm vi hiện có | Cùng facade; không suy luận graph mới | Không |
| search_practice_questions | `questionType?, versionId?` | Tối đa 5 nhóm Reading normalized đã publish, không trả answer key | `TutorPracticeActions.search` | Không |
| save_vocabulary | `word, meaning, example?, partOfSpeech?, note?, topicId?` | Preview word/meaning/example/collection + existing content; receipt card UUID/link thật | `TutorVocabularyActions` → `StudentVocabularyApplicationService.addCardIfAbsent` | Bắt buộc |
| create_flashcard | Cùng schema vocabulary | Mặt trước word, mặt sau meaning/example; cùng notebook và hàng đợi new card | Cùng operation; không ghi memory/rating FSRS | Bắt buộc |
| create_practice_session | `count?, versionId?, groupKey?, questionType?, recommendationId?, componentCode?` | Requested/actual whole-group count, phút gợi ý; receipt attempt UUID/link thật | `TutorPracticeActions` → `StudentReadingDeliveryService.startTutorPractice` → pipeline micro practice sẵn có | Bắt buộc |
| create_mistake_review | `attemptId, questionKey, count?` | Nhóm chứa câu sai đã release của chính học viên; attempt mới, không đổi attempt gốc | Cùng Testing owner operation + mistake gate | Bắt buộc |

Tất cả read được logging riêng trong AI, không ghi nghiệp vụ. Timeout read 5s, output 6,000 bytes; write prepare/confirm 10s, output 8,192 bytes. Nếu quá lớn trả lỗi có chủ đích, không cắt âm thầm để giả đủ dữ liệu. Read có source fingerprint; không chỉ tin card trên trình duyệt.

P0 practice chỉ Reading, nhóm 1..40 câu nguyên vẹn. Nếu yêu cầu 20 câu nhưng nhóm thật 2 câu, preview hiển thị cả hai số; không phát sinh câu hỏi. `count` không được dùng để cắt passage/group. Selection do Backend chuẩn bị, không nhận danh sách câu tùy ý từ LLM. Một scope lựa chọn: bank filter, recommendation chính thức hoặc KC; không ghép recommendation với một version khác.

### P1 chưa bật

| Tên | Khảo sát / lý do chưa expose |
| --- | --- |
| bookmark_question | `TestAttemptQuestionReviewService.save` chỉ dành cho câu sai/bỏ trống và UPSERT cả reason/note/needs_retry/vocabulary. Không dùng nó làm bookmark chung vì có thể ghi đè nhận xét người học. Chưa bổ sung adapter bookmark/merge có contract riêng; không thêm nút giả. |
| start_vocabulary_review | SRS đã có `study()` chỉ đọc và `review()` nhận human rating. Không có durable review-session resource riêng để tạo; đọc queue bằng get_due_flashcards và mở Sổ từ. Không gọi review thay người học. |
| start_speaking_practice | Có `StudentSpeakingDeliveryService.startOrResumeSelfPractice`; không khẳng định thiếu service. Chưa bổ sung proposal identity và kiểm thử resume/restart/aborted examiner session cho tool adapter này. Hoãn P1, giữ giao diện Speaking hiện có; không hiện nút giả. |
| save_study_plan | Chưa xác định owner durable study-plan model/service phù hợp. Không tạo subsystem lịch học hoặc lưu một đoạn chat như kế hoạch đã được đăng ký. |

## Native capability matrix

Registry có allowlist capability riêng, không thay đổi model hiện có hoặc tự bật provider. Còn phải được approval/route/access policy hiện tại cho phép. Danh sách trả UI chứa source/provider/model thực tế và `nativeTools`; model chưa xác nhận vẫn chat thường.

| Provider | Native parser / payload | Capability mặc định | Kiểm chứng |
| --- | --- | --- | --- |
| OpenAI | Chat Completions `tools`, ghép `delta.tool_calls` | gpt-4.1, gpt-4.1-mini, gpt-4o, gpt-4o-mini | Protocol fake local; không inference thương mại |
| NVIDIA | Protocol OpenAI-compatible | nvidia/nemotron-3.5-lightning-30b-a3b | Protocol fake local + tài liệu capability; không gọi endpoint thật |
| Gemini | functionDeclarations `parametersJsonSchema`, whole functionCall.args | gemini-2.5-flash, gemini-2.5-pro | Protocol fake local; partial arguments không hỗ trợ bị từ chối |
| Anthropic | tool_use + input_json_delta | Chỉ operator allowlist cụ thể | Protocol fake local, đối chiếu [streaming protocol](https://platform.claude.com/docs/en/build-with-claude/streaming); chưa mặc định bật model thương mại |
| OpenRouter | OpenAI-compatible parser | Chỉ operator allowlist cụ thể | Chưa kiểm chứng model/route thật; không tự suy capability |
| Custom / model khác | Không dispatch | Disabled | Ordinary chat giữ nguyên |

Native arguments chỉ dispatch sau terminal event hợp lệ, JSON object hoàn chỉnh, không duplicate/trailing keys, depth/byte/call limits. Tài liệu chính thức đối chiếu ngày 16/12/2026: [OpenAI function calling](https://developers.openai.com/api/docs/guides/function-calling), [NVIDIA model capability](https://build.nvidia.com/nvidia/nemotron-3.5-lightning-30b-a3b), [Gemini FunctionDeclaration](https://aistudio.google.com/api-reference/caching#FunctionDeclaration). Đây là đối chiếu tài liệu/protocol, không chứng minh chất lượng lựa chọn công cụ của model.

## Sequence, lifecycle và transaction

```mermaid
sequenceDiagram
  actor Student
  participant UI
  participant Engine
  participant Hybrid
  participant Provider
  participant Actions
  participant Owner
  Student->>UI: Bật tools, consent, gửi yêu cầu
  UI->>Engine: Send(toolsEnabled=true)
  Engine->>Hybrid: Policy + reserve inference + pin credential
  Hybrid->>Provider: Native declarations + bounded context
  Provider-->>Engine: Complete native call
  Engine->>Actions: Validate registry/schema/owner/source
  alt Read
    Actions->>Owner: Authorized bounded query
    Actions-->>Engine: Source-checked result
    Engine->>Hybrid: Next bounded inference, same pin
  else Write proposal
    Actions->>Owner: Prepare only
    Actions-->>UI: AWAITING_CONFIRMATION + revision + expiry
    Student->>UI: Xem / sửa / hủy / xác nhận
    UI->>Actions: Confirm(actionId, revision, requestId)
    Actions->>Actions: TX1 lock, revalidate, persist claim/token
    Actions->>Owner: TX2 revalidate + domain write
    Actions->>Actions: Same TX2 commit SUCCEEDED receipt/audit
    Actions-->>UI: Actual resource ID; no extra inference
  end
```

```mermaid
stateDiagram-v2
  [*] --> AWAITING_CONFIRMATION: Write preview
  AWAITING_CONFIRMATION --> CANCELLED: Cancel / supersede / stop
  AWAITING_CONFIRMATION --> EXPIRED: 10 minutes
  AWAITING_CONFIRMATION --> EXECUTING: Explicit current revision + UUID
  EXECUTING --> SUCCEEDED: Owner write + receipt committed together
  EXECUTING --> FAILED: Owner TX rollback, separate failure record
  EXECUTING --> REQUIRES_RECONCILIATION: Lease expired, outcome unknown
```

Read bắt đầu và kết thúc ở SUCCEEDED sau query/logging, không qua confirm. Chỉnh sửa tạo proposal UUID mới, đánh dấu proposal cũ CANCELLED; không đổi arguments bên dưới một xác nhận cũ. Confirmation request UUID duy nhất theo owner; canonical arguments và call key chống proposal trùng trong generation. Row lock serialize confirm; receipt SUCCEEDED được trả lại cho retry/refresh, không ghi lần hai. Vocabulary INSERT ON CONFLICT DO NOTHING giữ nguyên thẻ đã có; bất đồng với preview gây rollback. Practice có unique owner/proposal metadata và root-test lock; không dùng proposal UUID làm Adaptive FK.

Claim lease 30s; transaction ghi tối đa 10s. Process chết sau claim chưa chứng minh kết quả: chuyển REQUIRES_RECONCILIATION khi đọc trạng thái, không tự retry. Process chết sau commit nhưng mất HTTP response: receipt và business resource cùng tồn tại để tải lại. Đây là bảo đảm transaction trong cùng PostgreSQL và chống trùng trong các operation cụ thể, không tuyên bố exactly-once toàn hệ thống hoặc tự bù cho hệ thống ngoài.

SSE replay/history/refresh không dispatch. Regenerate luôn tools=false, kiểm tra nguồn đọc cũ trước khi dùng lại; không tự tạo proposal mới hoặc tái thực hiện write cũ. Stop hủy proposal đang chờ; không xóa tài nguyên đã commit. Xóa hội thoại không xóa notebook/attempt đã tạo; AI action/audit receipt còn thuộc owner với liên kết chat nullable. Action data chưa có retention job riêng; không coi xóa chat là xóa mọi dữ liệu nghiệp vụ hoặc audit.

## Source freshness, budget và quota

Nguồn bổ sung được pin bằng reference + SHA-256 meaningful source revision; tối đa 8 nguồn và 14,000 bytes serialized. CURRENT cho phép tiếp tục khi các điều kiện khác đạt. STALE là thay đổi nội dung/số liệu hợp lệ: ẩn narrative/read result cũ, yêu cầu preview mới. DENIED là mất ownership/release/publication/enrollment/active-exam permission: không cho repreview từ nguồn bị cấm. DENIED thắng STALE trong multi-source. Receipt ghi đã commit vẫn mở resource của chính owner, không phục hồi answer key nguồn bị thu hồi.

Mỗi delta kiểm tra source access/revision; Adaptive dùng scalar revision/provenance hiện có, vocabulary dùng scalar hash, không dựng lại notebook DTO hoặc graph mỗi delta. Hash vocabulary vẫn đọc các hàng notebook/memory theo owner; chưa có benchmark p95 hoặc cam kết chi phí O(1). Với các context khác, gate/digest cũ vẫn có chi phí projection. Nguồn truy vấn phải được giữ bounded; quá budget trả lỗi minh bạch.

Tối đa 3 inference, 6 native calls, 2 write proposals ban đầu, 8 action rows sau edit, 200 actions/owner/24h. Tổng deadline lấy từ timeout Tutor hiện có, không vượt vòng đời request; mỗi vòng dùng thời gian còn lại. Mỗi inference reserve/reconcile qua Hybrid usage service, usage nullable được giữ null, không đổi thành 0. Tool definitions được tính vào input byte estimate. Giới hạn request min(18,000, policy context limit) bytes; cumulative conservative input-byte + output reservation 40,000. Đây là ước lượng bảo thủ, không phải tokenizer chính xác. Read, preview, confirm, cancel, edit không gọi inference; confirm không reserve thêm token.

Actual source/provider/model/credential ID+version được pin giữa các vòng; thay đổi credential/policy/approval gây dừng. Không đổi sang nguồn cá nhân nếu chưa consent, không fallback thương mại khi vượt quota. Không ghi secret trong action/audit, không expose credential metadata riêng cho model.

## HTTP contract

Prefix `/api/v1/student/ai`, JWT và authority student. Chỉ quyền self-update được dùng cho các mutation. Error envelope dùng chung, không trả stack trace/provider secret.

| Method/path | Request | Response |
| --- | --- | --- |
| GET `/tutor/tools?conversationId=...` | Optional owned conversation | Registry definitions, actual model capabilities, own collections |
| GET `/generations/{id}/tool-actions` | Owned generation | Actions được kiểm tra quyền/freshness |
| GET `/tool-actions/{id}` | Owned action | Current state; expiry/unknown lease được reconcile |
| POST `/tool-actions/{id}/confirm` | `{requestId: UUID, revision: integer}` | 200 receipt/current action; 202 nếu EXECUTING |
| POST `/tool-actions/{id}/cancel` | `{revision: integer}` | CANCELLED action |
| POST `/tool-actions/{id}/revise` | `{revision: integer, arguments: object}` | Proposal mới; confirmation cũ mất hiệu lực |
| POST `/conversations/{id}/messages` (cũ) | Thêm `toolsEnabled` default false; learning consent version/provider khi true | Generation có optional `toolsEnabled` |

403 cho role/policy/consent không đủ; 404 cho nguồn/action không thuộc quyền; 409 stale revision/expired/state/credential; 422 tool/schema/output-budget; 429 tool loop/quota; provider 401/429/timeout được mapping qua Hybrid hiện có. Không tin `canConfirm` do client gửi; confirm tự kiểm tra toàn bộ lại.

Action DTO: `id,generationId,tool,schemaVersion,classification,status,revision,expiresAt,preview,arguments,result,resourceKind,resourceId,errorCode,freshness,canConfirm,confirmedAt,finishedAt`. Payload content có thể ẩn khi nguồn STALE/DENIED. Frontend validate wire và dẫn tới resource bằng route cố định, không dùng URL do LLM viết.

## Database và rollback

V142 chỉ thêm generation tool flags/consent, AI action/audit/inference tables và unique index tutor proposal của Testing. V143 bổ sung direct generation-delete FK để liên kết generation được gỡ đúng cả khi conversation FK bị nulled trước; giữ nguyên V142 đã applied. Không sửa migration applied hoặc cấu trúc tài chính. RLS bật và revoke direct anon/authenticated; Backend dùng service access đã có. Không có transaction live tài chính trong kiểm thử.

Rollback an toàn giữ migration/tables/receipts và authorization, tắt `AI_TUTOR_TOOLS_ENABLED` để ngừng proposal/confirm mới. Frontend cũ bỏ qua field additive, ordinary chat mặc định false. **Không đổi thẳng sang binary cũ chưa tương thích**: binary cũ không hiểu adaptive context mới và có thể coi tutor micro-attempt `adaptive_recommendation_id=null` là full practice/placement. Rollback artifact phải giữ context/freshness và các bộ lọc `metadata.tutorProposalId` trong delivery/catalog/placement. Không sửa FK thành ID giả, không xóa/null digest/action/reference, không auto-expire bài làm của người học để né tương thích. Chưa diễn tập production hoặc kill-process crash với binary thật.

Environment mới: `AI_TUTOR_TOOLS_ENABLED=true` (master switch; từng Send vẫn opt-in false), `AI_TUTOR_DISABLED_TOOLS` (comma-separated IDs), `AI_TUTOR_NATIVE_TOOL_MODELS` (comma-separated `PROVIDER:model`, chỉ operator đã review). Test dùng qa-model + fake local provider, không thay route/model/approval vận hành. Những cấu hình này không kích hoạt gói thanh toán hoặc provider thương mại.
