# Thiết kế hiện thực Phase 2

Ngày 15/12/2026, Asia/Saigon. Hệ thống Smart IELTS; The IELTS Spells là đơn vị thí điểm.

## Khảo sát lại và phạm vi

Đã đọc yêu cầu Master/Phase 2, instructions workspace/backend/frontend, DESIGN.md và bàn giao Phase 0/1, source-preservation Phase 1. AI Engine có router và synchronous adapters; Phase 1 có resolver, policy, consent, approvals, reservation và usage. Chưa có conversation persistence/schema; Mobile Mentor giữ `_messages` trong screen và gửi history client. Vì vậy bổ sung conversation engine trong `aimentor`, mở rộng interface/transport của adapters cũ; không tạo engine gọi provider trực tiếp thứ hai. Mobile giữ contract cũ.

Baseline commit/hash/status của cả ba repo nằm trong baseline.json, có cả source chưa commit. Các thay đổi Adaptive/Reporting/StudentPortal/Reading nằm ngoài phạm vi. Không reset, sửa V001–V137, sửa tài chính, đổi key thật hoặc chạy schema vận hành. Maven kiểm tra dùng output riêng `.qa/spellie-phase2-build/target`, giữ suffix test-classes cho Modulith/ArchUnit.

## Conversation lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING: persist user + assistant generation
    PENDING --> STREAMING: atomic worker claim
    STREAMING --> COMPLETED: provider terminal + usage settlement
    PENDING --> CANCELLED: user Stop
    STREAMING --> CANCELLED: user Stop / close transport
    STREAMING --> FAILED: failure before content
    STREAMING --> INTERRUPTED: failure after content
    PENDING --> INTERRUPTED: stale worker recovery
    STREAMING --> INTERRUPTED: stale worker recovery
    COMPLETED --> [*]
    CANCELLED --> [*]
    FAILED --> [*]
    INTERRUPTED --> [*]
```

User message là nội dung được backend tiếp nhận, lưu độc lập assistant status. Assistant message có generation, status cuối terminal không đảo về COMPLETED. Regenerate/retry tạo assistant/generation mới, liên kết parent và user message cũ; không ghi đè lịch sử. Một active generation/conversation được enforced bằng partial unique index và conversation lock. Unique(owner,clientRequestId) và normalized request digest chống double POST; cùng ID/body trả generation cũ, ID/body khác 409. Atomic claim ngăn duplicate worker/inference. Xóa/lưu trữ khi active bị từ chối 409; Stop trước khi xóa.

## Streaming sequence

```mermaid
sequenceDiagram
    participant UI as Main Web
    participant API as Conversation API
    participant DB as PostgreSQL
    participant H as Hybrid Resolver
    participant R as Existing AI Router/Adapter
    participant P as Provider
    UI->>API: POST message(clientRequestId,text,selection)
    API->>DB: owner check, lock, persist user/generation
    API-->>UI: 202 generationId
    API->>H: server Feature.TUTOR, bounded ordinary context
    H->>DB: policy, consent, approval, age, fresh credential metadata
    H->>DB: atomic quota reservation
    H->>R: one pinned credential/model + cancellation token
    R->>P: HTTP streaming request
    UI->>API: authenticated GET SSE after sequence
    loop Real provider events
        P-->>R: content delta / usage
        R->>DB: persist delta + monotonic event transaction
        DB-->>UI: started / delta / usage via SSE
    end
    P-->>R: explicit terminal marker
    H->>DB: usage attempt, reservation settle
    API->>DB: COMPLETED + terminal event
    DB-->>UI: completed
```

Không mô phỏng typing từ một response đồng bộ. Provider HTTP connection thực nhận SSE. Built-in adapters opt in streaming; custom provider không có streaming option. OpenAI-compatible/NVIDIA dùng stream=true/chat completions; Anthropic message_*; Gemini streamGenerateContent?alt=sse. Schema parser kiểm tra event/frame/text limits, HTTP status, content type, finish reason và terminal marker. EOF trước terminal là lỗi, không success. Không retry/fallback sang credential/model khác sau khi stream được chọn, tránh replay và đổi source giữa phản hồi. Retry của người dùng là generation mới có quota mới.

Nguồn tham khảo protocol đã đọc, không phải bằng chứng live account: [OpenAI Chat reference](https://developers.openai.com/api/reference/resources/chat), [Gemini generate-content](https://aistudio.google.com/api-reference/generate-content), [Anthropic streaming](https://platform.claude.com/docs/en/build-with-claude/streaming). Không xác nhận mọi model/region/tier hỗ trợ chỉ từ protocol. Model phải có trong allowlist reviewed và System CHAT routes hoặc Personal consent/connection. UI chọn source/model là preference; backend xác định effective policy và actual metadata.

SSE của app đọc event đã persist theo sequence; replay chỉ đọc PostgreSQL, không gọi provider. Client fetch có Authorization, không token trong query string. Disconnect client không có nghĩa provider dừng; giữ content và yêu cầu GET trạng thái/reconnect, không tự POST. Provider không hỗ trợ resume được ghi rõ: resume event app khác tiếp tục inference provider. Giới hạn concurrent event subscriptions mỗi account/instance; authenticated owner check mỗi vòng poll.

## Cancellation flow

```mermaid
flowchart TD
    S[Student Stop] --> O[JWT owner check + generation row lock]
    O --> C[Persist CANCELLED + terminal event]
    C --> L[Cancel local token if worker on this instance]
    C --> W[Worker watcher observes DB terminal status]
    L --> T[Disconnect HTTP provider transport]
    W --> T
    T --> U[Record measured or unknown usage + settle request]
    C --> G[Reject all late delta/completion writes]
```

Cancellation là cooperative/local HTTP disconnect. Không tuyên bố provider hoàn phí hoặc chưa xử lý prompt. Cross-instance worker watcher kiểm tra status DB để đóng transport; deadline cũng đóng kết nối. Terminal state và owner predicates enforced ở database/application boundary, không chỉ UI. Nếu process chết, generation quá 90 giây được chuyển INTERRUPTED khi đọc/history/send; linked reserved request hết hạn và giải phóng concurrency, giữ token reservation bảo thủ. Không tự resume inference sau restart.

## Quota reconciliation

```mermaid
flowchart LR
    A[Resolve trusted TUTOR context] --> B[Owner lock + duplicate usage check]
    B --> C[Reserve UTF-8 input bytes + max output tokens]
    C --> D[One stream, one pinned credential, no automatic retries]
    D --> E{Provider metadata available?}
    E -->|yes| F[Persist measured tokens per attempt]
    E -->|no/partial| G[Persist nullable tokens, unknown usage]
    F --> H[Settle request success/failure/cancel, release concurrency]
    G --> H
    H --> I[Retain conservative daily token reservation]
```

Phase 1 call paths giữ cơ chế synchronous reservation hiện tại. Tutor dùng một streaming attempt, không nhân 36 lần như chuỗi sync retries. Input UTF-8 bytes là upper-bound bảo thủ, không là token estimate chính xác. Default output Tutor tối đa 1024 token và không vượt feature max. Actual provider usage fields nullable; không ghi unknown thành 0 hoặc hiển thị provider balance. Cancel/timeout giữ daily reservation; status FAILED/CANCELLED/INTERRUPTED không giả định phí bằng 0. Request count chỉ một lần cho request ID, regeneration là request mới. Official reserved allowance và financial flows không thay đổi.

## Ngữ cảnh hội thoại

System instruction riêng với typed `user`/`assistant` turns. Không nhận role/system prompt/owner/feature từ body thực thi. Context lấy message của owned conversation, kết thúc ở user message đang trả lời (regenerate không kéo nội dung tương lai). Tối đa 15 turns, budget chars/UTF-8 bytes, chỉ assistant COMPLETED; phần cũ bị bỏ có cờ contextTruncated. Không gọi LLM tóm tắt hoặc gửi toàn bộ lịch sử. Không retrieve dữ liệu bài thi, điểm, analytics hay tools; system prompt nói rõ giới hạn. Đây là kiểm soát đặc quyền/backend, không tuyên bố prompt ngăn mọi hallucination/injection.

## Database

V138 additive: ai_conversations(owner/title/archive/revision/timestamps), ai_messages(role/content/order/feedback), ai_generations(idempotency/hash/parent/status/source/model/usage/context flags), ai_generation_events(sequence/type/JSON payload). FK cascade xóa content/events của hội thoại; usage metadata vẫn theo retention Phase 1. Index owner/archive/updated, ordered message history, unique active generation và owner request ID. RLS/revoke anon/authenticated theo pattern hiện có. Không thay V137 hoặc legacy AI routes. Query search title scoped owner, escape wildcard; pagination server; message history 60/lượt, có load older.

Không auto-delete nội dung production hoặc backup. Explicit delete của owner xóa hội thoại/messages/events; usage/audit metadata không chứa prompt. Rollback tắt feature TUTOR hoặc global switch, quay code cũ và giữ bảng mới; không drop/repair migration. Retention tự động/bulk purge cần kế hoạch vận hành trước rollout; chưa triển khai production trong task.

## API contracts

Prefix `/api/v1/student/ai`, authority student + JWT subject. API errors dùng ApiError qua handler sanitized của Phase 1; 401 session, 403 permission, 404 ownership/resource, 409 revision/active/idempotency conflict, 400 validation, 429 quota. Async generation errors xuất hiện trong generation/errorCode và terminal SSE, POST 202 không đồng nghĩa model success.

| Method/path | Request/response |
| --- | --- |
| GET `/tutor/options` | effective enabled/limits/policy và allowed source/provider/model options; không secret |
| GET `/conversations?query=&archived=false&page=0&size=30` | PageResponse, sort updated desc + ID |
| POST `/conversations` | `{title?}` → 201 Conversation |
| PATCH `/conversations/{id}` | `{title,archived,revision}` → updated Conversation |
| DELETE `/conversations/{id}` | owner, no active generation → 204 |
| GET `/conversations/{id}?before={position}` | Conversation + up to 60 messages with generation metadata + earlierMessagesAvailable |
| POST `/conversations/{id}/messages` | `{clientRequestId,text,selection?:{source,provider,model}}` → 202 Generation |
| GET `/generations/{id}` | current owned Generation, stale recovery if necessary |
| GET `/generations/{id}/events?after=0` | authenticated SSE, event id=sequence, names started/delta/usage/completed/cancelled/failed/interrupted |
| POST `/generations/{id}/cancel` | idempotent terminal/current Generation |
| POST `/generations/{id}/regenerate` | `{clientRequestId,selection?}` → 202 new Generation linked to old user message/parent |
| PUT `/messages/{id}/feedback` | `{value:HELPFUL|NOT_HELPFUL|null}` for completed owned assistant → 204 |

Không response chứa API key, ciphertext, internal system instruction hoặc request_hash. Conversation text do chính owner gửi/AI trả được phép đọc lại; prompt nội bộ không nằm trong messages/events. SSE header no-store qua transport filter Phase 1; gateway/proxy cần tắt buffering cho path SSE trước deploy.

## UI/UX và bảo mật rendering

Workspace tại route AI Tutor cũ: sidebar lịch sử theo thời gian, search/archive/new/collapse, compact header actual source/model, welcome Spellie official asset + ordinary IELTS topics, chronological messages/Markdown/actions, composer text limit/Enter/Shift+Enter/source/model/Stop, quota nội bộ. Controlled auto-scroll: chỉ follow khi người học đang gần đáy; có Jump to latest. Mobile drawer keyboard focus/Escape, responsive/light/dark/reduced motion. Không thay navigation toàn app; bỏ badge đang phát triển riêng Tutor.

`react-markdown` + `remark-gfm` được thêm có chủ đích để render headings/lists/code/tables; không `rehype-raw`, skipHtml, URL scheme allowlist http/https/mailto, ảnh Markdown không render. Không tự viết HTML parser hoặc dangerouslySetInnerHTML. Không attachment button. Feedback API là dữ liệu thật, copy dùng clipboard, unavailable source cho link Connections. Những feature tương lai không có card/nút giả.

## Live provider smoke (không chạy mặc định)

`LiveTutorProviderSmokeTests` mang tag live-provider và chỉ bật khi environment `TUTOR_LIVE_SMOKE_AUTHORIZED=I_ACCEPT_PROVIDER_COST`; cần `TUTOR_LIVE_PROVIDER`, `TUTOR_LIVE_MODEL`, `TUTOR_LIVE_API_KEY` trong process environment/secret manager, không command line/Git. Hai ca generation/usage và cooperative cancellation có thể phát sinh phí. Chỉ chạy sau ủy quyền rõ, đúng approved account/model và môi trường test: `mvn -Dtest=LiveTutorProviderSmokeTests test` với output tách riêng. Không chạy trong verify của task. Authentication/model compatibility được kiểm chứng bằng inference/stream thực trong smoke, không suy từ catalog; missing usage ghi unknown. Hủy local không chứng minh provider billing cancellation.

## Giới hạn cần công bố

Chưa xác minh provider thương mại, quyền production hoặc chất lượng chuyên môn IELTS. Không có multi-instance distributed worker queue; claim/cancel được bảo vệ DB, process chết có stale recovery thay resume inference. SSE subscription limit per-instance, global request concurrency vẫn DB. Không context tài nguyên học tập, tool calling hay mobile migration. No automatic summaries, attachments hoặc unsafe/raw HTML. Các số kiểm thử và ảnh chỉ được ghi sau khi thực thi ở handover/verification.
