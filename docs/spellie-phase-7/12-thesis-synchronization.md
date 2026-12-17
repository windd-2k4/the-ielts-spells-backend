# Đồng bộ nội dung khóa luận — bản bổ sung Markdown

Tài liệu này cung cấp nội dung để tác giả và giảng viên duyệt, không sửa trực tiếp tệp Word Final. Số liệu phần mềm cuối lấy từ `03-verification.json` và hash trong `02-release-baseline.json`; không dùng kết quả Phase 6.5 làm kết quả rc6.

## Chương 1 — Bài toán và phạm vi

Smart IELTS bổ sung Spellie để hỗ trợ giải thích lỗi, phân tích dữ liệu học tập và giải thích gợi ý do hệ thống thích nghi đã có tạo ra. Vấn đề kỹ thuật là giới hạn dữ liệu theo người học, kiểm soát nguồn credential và duy trì trạng thái khi inference/stream bị gián đoạn. Phạm vi thực nghiệm là môi trường Windows/PostgreSQL cục bộ với provider HTTP có kiểm soát. Kết quả không chứng minh tăng band IELTS hay hiệu quả giáo dục dài hạn.

## Chương 2 — Cơ sở và lựa chọn giải pháp

Kiến trúc sử dụng Spring modular monolith, PostgreSQL/Flyway, SSE, React/Next.js, Management Vite và Flutter. Hybrid AI Access tách System credential và Personal credential theo policy, capability, consent và quota. Context được xây từ owner facade và nguồn đã công bố; nội dung LLM không là nguồn xác thực quyền hay điểm số. Evidence reference/offset có thể kiểm tra bằng phần mềm; tính thuyết phục của lập luận cần đánh giá chuyên môn.

Không mô tả Knowledge Graph hoặc mastery như thuật toán do LLM tự cập nhật. Cơ chế mastery/recommendation/SRS hiện hữu vẫn quyết định dữ liệu học tập; Spellie chỉ đọc/giải thích và đề xuất action trong allowlist. So sánh lựa chọn: chat tự do đơn giản nhưng thiếu provenance; gọi LLM trực tiếp từ client khó kiểm soát secret/policy; resolver backend với durable state tăng chi phí triển khai nhưng cho phép kiểm tra authorization, idempotency và recovery.

### LLM và hội thoại có trạng thái

Mô hình ngôn ngữ lớn (LLM) tạo chuỗi token dựa trên đầu vào và các token đã sinh. Đầu ra có thể trôi chảy nhưng vẫn thiếu căn cứ hoặc sai nội dung. Trong hệ thống học tập, câu trả lời của mô hình vì vậy được xem là phần diễn giải, còn điểm số, publication và quyền truy cập do các module nghiệp vụ quyết định. Conversational AI bổ sung lịch sử nhiều lượt và trạng thái tương tác; mỗi lần regenerate là một generation mới để phân biệt với việc phát lại dữ liệu cũ.

Context Management chọn history và dữ liệu học tập cần thiết trong giới hạn đầu vào. Phần triển khai chỉ dùng các lượt hợp lệ, giữ ranh giới nguồn học tập và kiểm tra lại quyền khi stream/replay. Dữ liệu passage, transcript, bài làm hay tên khái niệm có thể chứa chỉ dẫn độc hại; chúng được đóng gói như dữ liệu không tin cậy thay vì nâng thành system instruction.

### Streaming và bằng chứng

Server-Sent Events (SSE) là luồng sự kiện một chiều từ server tới client trên kết nối HTTP. Các thao tác gửi câu hỏi và hủy vẫn đi qua request điều khiển riêng. Hệ thống gắn sequence cho sự kiện đã lưu để client kết nối lại từ vị trí đã nhận, tránh gọi inference chỉ để phục hồi giao diện. Mất kết nối giao diện và dừng tiến trình server là hai loại gián đoạn khác nhau, được kiểm tra riêng.

Evidence Grounding liên kết câu trả lời với nguồn được phép xem, phiên bản và vị trí trích dẫn. Kiểm tra reference tồn tại, offset hay timestamp hợp lệ giúp loại tham chiếu sai cấu trúc; các kiểm tra đó chưa chứng minh đoạn trích hỗ trợ lập luận hoặc đáp án đúng về chuyên môn IELTS. Phần đánh giá chuyên gia được tách khỏi kiểm thử phần mềm.

### Tool Calling, BYOK và học tập thích nghi

Tool Calling cho phép provider gửi tên công cụ và tham số theo cấu trúc mà adapter hỗ trợ. Hệ thống kiểm tra registry, schema, quyền và giới hạn vòng gọi trước khi thực thi. Read Tool truy xuất thông tin qua module sở hữu dữ liệu; Write Tool tạo preview và yêu cầu học viên xác nhận. Một đoạn JSON trong văn bản trả lời không được xem là lời gọi native và không tự gây thao tác ghi.

Bring Your Own Key (BYOK) là sử dụng credential cá nhân cho những tính năng mà policy cho phép. Credential được gửi qua API backend, lưu mã hóa và chỉ trả metadata che khóa cho client; việc dùng key riêng vẫn cần provider/model approval, consent và quota. Source thực tế của inference được ghi nhận độc lập với preference hiển thị. Các tác vụ đánh giá chính thức giữ nguồn System theo binding nghiệp vụ phía server.

Adaptive Learning sử dụng dữ liệu học tập để xác định trạng thái năng lực và gợi ý hoạt động. Trong phạm vi triển khai này, mastery, Knowledge Components, recommendation priority và SRS thuộc các cơ chế hiện hữu. AI đọc số liệu và lý do đã lưu để diễn giải; phản hồi ngôn ngữ không tự cập nhật thuật toán, điểm năng lực hay lịch ôn. Việc cải thiện kết quả học tập cần một nghiên cứu riêng với dữ liệu người học và phương pháp đánh giá phù hợp.

## Chương 3 — Phân tích và thiết kế

Use case: quản lý kết nối AI riêng; hội thoại có streaming; hỏi về câu sai được phép xem; phân tích học tập; giải thích mastery/recommendation; xem trước và xác nhận công cụ học tập. Actor học viên chỉ dùng dữ liệu của mình. Quản trị viên cấu hình access nhưng không xem key rõ của học viên. Official/assigned/placement và import không được chuyển sang Personal bằng gợi ý từ client.

```mermaid
flowchart LR
  UI[Main / Management / Mobile] --> API[JWT + application owner API]
  API --> C[Conversation + authorized context]
  C --> R[Hybrid resolver: source, consent, capability, quota]
  R --> P[Approved provider adapter]
  P --> C
  C --> T[Allowlisted tool dispatcher]
  T --> V[Action preview]
  V --> U[Owner confirmation]
  U --> O[Existing learning owner service]
  O --> DB[(PostgreSQL + durable receipt)]
  C --> DB
```

Mô tả ERD theo entities/migrations thật ở rc6: conversation/message/generation/events/context snapshots; encrypted personal connections, preferences/consents/usage reservations; tool actions và receipt liên kết tài nguyên học tập. Không vẽ thêm bảng thanh toán hoặc quy trình kích hoạt gói. Các quan hệ chi tiết đối chiếu migration và RTM, không suy ra từ sơ đồ khái niệm này.

### Luồng xử lý và các điểm kiểm soát

Hoạt động hội thoại bắt đầu từ yêu cầu đã xác thực. Hệ thống lưu định danh yêu cầu để nhận biết lần gửi lại, kiểm tra quyền đối với nguồn học tập và giới hạn ngữ cảnh trước khi gọi AI. Nội dung bài đọc, transcript và bài làm được đặt trong khối dữ liệu không tin cậy; các nội dung này không được quyết định vai trò, nguồn khóa hay quyền thực thi.

```mermaid
flowchart TD
  A[Học viên gửi câu hỏi và lựa chọn nguồn] --> B{Owner và request hợp lệ?}
  B -->|Không| X[Từ chối, không inference]
  B -->|Có| C{Request ID đã tồn tại?}
  C -->|Có| D[Trả generation hiện hữu]
  C -->|Chưa| E[Lưu message, generation và context reference]
  E --> F{Nguồn học tập còn được phép xem?}
  F -->|Không| X
  F -->|Có| G[Giới hạn history và dữ liệu ngữ cảnh]
  G --> H{Policy, model, consent và quota hợp lệ?}
  H -->|Không| I[Lưu trạng thái lỗi an toàn]
  H -->|Có| J[Giữ reservation và gọi provider đã chọn]
  J --> K[Lưu delta, event và usage]
  K --> L{Có đề xuất công cụ ghi?}
  L -->|Không| M[Hoàn tất phản hồi]
  L -->|Có| N[Lưu preview chờ xác nhận]
  N --> O{Học viên xác nhận?}
  O -->|Hủy hoặc hết hạn| P[Không ghi tài nguyên học tập]
  O -->|Có| Q[Kiểm tra lại revision, credential và nguồn]
  Q --> R[Ghi tài nguyên và receipt cùng transaction]
```

Sơ đồ thể hiện các nhánh nghiệp vụ chính. Read Tools có thể được xử lý trong inference loop theo registry và giới hạn của runner; không cần biến mọi lời trả lời thành một proposal. Preview không phải kết quả thực thi và việc xác nhận không gọi thêm inference.

### Trình tự hội thoại và phát lại sự kiện

```mermaid
sequenceDiagram
  actor Student as Học viên
  participant UI as Main Web
  participant Gen as Conversation services
  participant DB as PostgreSQL
  participant Ctx as Context owner facades
  participant Hybrid as Credential resolver / usage
  participant Provider as Approved provider
  Student->>UI: Gửi câu hỏi, source/model
  UI->>Gen: POST với clientRequestId
  Gen->>DB: Kiểm tra owner, request identity; lưu generation
  Gen-->>UI: Generation ID
  UI->>Gen: Mở SSE của generation
  Gen->>Ctx: Resolve và kiểm tra context được phép
  Ctx-->>Gen: Evidence / source snapshot
  Gen->>Hybrid: streamTutor với explicit selection
  Hybrid->>Hybrid: Kiểm tra policy, provider/model, consent
  Hybrid->>DB: Reserve quota dưới owner lock
  Hybrid->>Provider: Inference bằng credential đã chọn
  loop Từng chunk
    Provider-->>Hybrid: Delta / usage
    Hybrid-->>Gen: Callback
    Gen->>Ctx: Recheck nguồn đang sử dụng
    Gen->>DB: Lưu content và event sequence
    Gen-->>UI: Event đã lưu
  end
  Hybrid->>DB: Reconcile usage / trạng thái reservation
  Gen->>DB: Lưu trạng thái terminal
  Student->>UI: Mở lại hoặc kết nối lại
  UI->>Gen: Đọc events sau sequence đã nhận
  Gen->>Ctx: Recheck quyền đọc/replay
  Gen->>DB: Đọc events đã lưu
  Gen-->>UI: Replay được phép, không inference mới
```

Trình tự được giản lược theo trách nhiệm, không biểu diễn callback như một transaction duy nhất kéo dài qua network. History/replay không khởi tạo generation mới. Regenerate tạo generation riêng có liên kết parent; UI không tự thay nguồn đã chọn khi danh sách khả dụng thay đổi.

### Xác nhận công cụ và tính lặp an toàn

```mermaid
sequenceDiagram
  actor Student as Học viên
  participant API as LearningToolActionService
  participant DB as PostgreSQL
  participant Owner as Learning owner service
  Student->>API: Confirm(actionId, revision, requestId)
  API->>DB: Transaction 1: lock action thuộc owner
  alt Đã SUCCEEDED hoặc đang EXECUTING
    API-->>Student: Trạng thái / receipt hiện hữu
  else Proposal đang chờ và hợp lệ
    API->>API: Kiểm tra expiry, nguồn và credential
    API->>DB: Claim EXECUTING, execution token và lease
    API->>DB: Transaction 2: lock và kiểm tra token
    API->>Owner: Prepare lại và so resource revision
    API->>Owner: Thực thi tài nguyên với proposal identity
    Owner->>DB: Ghi tài nguyên học tập
    API->>DB: Ghi SUCCEEDED, resource ID và receipt
    API-->>Student: Kết quả đã lưu
  end
```

Transaction ghi tài nguyên và receipt được giữ cùng ranh giới thực thi; unique constraints bổ sung bảo vệ cho request xác nhận và proposal. Lỗi trước commit không được chuyển thành success giả. Lease hết hạn hoặc trạng thái chưa biết không được tự động thực thi lại một write có thể đã xảy ra.

### Vòng đời generation

```mermaid
stateDiagram-v2
  [*] --> PENDING
  PENDING --> STREAMING: resolver bắt đầu inference
  PENDING --> FAILED: gate hoặc provider lỗi
  PENDING --> CANCELLED: yêu cầu hủy
  PENDING --> INTERRUPTED: recovery phát hiện stale
  STREAMING --> COMPLETED: hoàn tất hợp lệ
  STREAMING --> FAILED: provider hoặc quyền nguồn lỗi
  STREAMING --> CANCELLED: yêu cầu hủy
  STREAMING --> INTERRUPTED: tiến trình bị gián đoạn và stale
```

Partial content và event sequence được giữ khi trạng thái kết thúc không phải COMPLETED. Phục hồi trạng thái không đồng nghĩa tiếp tục inference đang dang dở. Stale reservation được reconcile/expire; không dùng thay đổi timestamp để giả lập phép thử process restart.

### ERD rút gọn của dữ liệu AI

```mermaid
erDiagram
  student_profiles ||--o{ ai_conversations : owner_id
  student_profiles ||--o{ ai_personal_connections : owner_id
  student_profiles ||--o{ ai_usage_requests : owner_id
  student_profiles ||--o{ ai_tool_actions : owner_id
  ai_conversations ||--o{ ai_messages : conversation_id
  ai_conversations ||--o{ ai_generations : conversation_id
  ai_messages ||--o| ai_generations : assistant_message_id
  ai_messages ||--o{ ai_generations : user_message_id
  ai_generations ||--o{ ai_generation_events : generation_id
  ai_generations ||--o| ai_generation_contexts : generation_id
  ai_usage_requests |o--o{ ai_generations : usage_request_id
  ai_usage_requests ||--o{ ai_usage_attempts : request_id
  ai_generations |o--o{ ai_tool_actions : generation_id
  ai_tool_actions ||--o{ ai_tool_action_audit : action_id
  ai_conversations {
    uuid id PK
    uuid owner_id FK
    bigint revision
    jsonb context_reference
  }
  ai_messages {
    uuid id PK
    uuid conversation_id FK
    bigint position
    text role
    text content
  }
  ai_generations {
    uuid id PK, FK
    uuid user_message_id FK
    uuid client_request_id
    uuid usage_request_id FK
    text status
    text source
    text provider
    text model
  }
  ai_generation_events {
    uuid generation_id PK, FK
    bigint sequence PK
    text type
    jsonb payload
  }
  ai_generation_contexts {
    uuid generation_id PK, FK
    varchar source_digest
    jsonb reference
    jsonb blocks
  }
  ai_personal_connections {
    uuid id PK
    uuid owner_id FK
    text ciphertext
    text encryption_key_id
    bigint credential_version
  }
  ai_usage_requests {
    uuid id PK
    uuid owner_id FK
    uuid client_request_id
    text feature FK
    text source
    text status
    bigint reserved_tokens
  }
  ai_usage_attempts {
    bigint id PK
    uuid request_id FK
    text provider
    text model
    text outcome
  }
  ai_tool_actions {
    uuid id PK
    uuid generation_id FK
    uuid confirmation_request_id
    bigint revision
    text status
    uuid resource_id
    jsonb result
  }
  ai_tool_action_audit {
    bigint id PK
    uuid action_id FK
    text event
  }
```

Đây là phần ERD tập trung vào hội thoại, provenance, usage và action, không phải toàn bộ lược đồ. `assistant_message_id` là tên vai trò quan hệ: khóa vật lý là `ai_generations.id` tham chiếu `ai_messages.id`. Link generation/action có thể được đặt null khi xóa nguồn, trong khi receipt được giữ theo quy tắc hiện có; các FK ghép owner/conversation và constraint bổ sung không biểu diễn hết ở sơ đồ. `resource_id` là định danh receipt của tài nguyên do owner module quản lý, không vẽ thành FK giả tới mọi loại tài nguyên. Không có thực thể tài chính trong phần bổ sung này.

Các nguồn đối chiếu thiết kế: migrations V137–V143; `ConversationService`, `ConversationGenerationService`, `AiCredentialResolver`, `AiUsageService` và `LearningToolActionService`. Hash source và các migration trong release baseline cho phép đối chiếu sơ đồ với phiên bản kiểm thử.

### Cơ chế quota và giới hạn ngữ cảnh

Quota được kiểm tra ở backend. Hệ thống dùng owner lock và durable reservation để tránh nhiều request song song cùng tiêu quá giới hạn; usage attempt lưu provider/model/source thực tế. Token reservation là dự toán admission, không phải chi phí hóa đơn hay lượng token cuối do provider báo. Khi kết thúc, hệ thống reconcile theo metadata có sẵn và ghi rõ trường hợp thiếu metadata. Official assessment lấy nguồn System theo origin/binding phía server.

History window chỉ lấy các lượt hợp lệ và giới hạn ngân sách đầu vào. Ngữ cảnh học tập phải đi qua owner facade, được kiểm tra publication/ownership/version và không trộn câu hỏi của nguồn khác. Dữ liệu thiếu hoặc bị thu hồi dẫn tới trạng thái thiếu dữ liệu/từ chối; hệ thống không điền số liệu học tập giả. Mastery, recommendation priority và FSRS vẫn do các cơ chế học tập hiện hữu quyết định.

## Chương 4 — Hiện thực và thực nghiệm

Backend giữ generation và chuỗi event để replay; request ID/idempotent confirmation hạn chế inference hoặc write trùng. Native tool call là cấu trúc adapter có schema, không dispatch đoạn JSON/Markdown thông thường. Write chỉ thực thi sau preview và owner confirmation; transaction lưu tài nguyên và success receipt cùng nhau. Regenerate không tự xác nhận action cũ.

Thiết kế thử nghiệm tách: whole-source Maven; integration với Spring/PostgreSQL thật và provider cục bộ; browser thao tác UI thật; Flutter unit/widget và build ứng dụng; performance loopback; kill/restart JVM thật. Auth shell và provider có thể là fixture, phải ghi rõ trong từng bằng chứng. Bộ dữ liệu chất lượng có 63 tình huống từ Phase 3–6 và hai ví dụ ngữ pháp gốc; chưa chạy commercial, chưa chấm chuyên gia. Không gộp số lượng test method với số lượng đánh giá phản hồi AI.

Các bảng kết quả cần chép từ hồ sơ cuối: detected/executed/passed/failed/error/skipped; typecheck/build/APK; browser workflows A–H; p50/p95/p99, RPS, số JDBC execute, heap/pool; recovery INTERRUPTED/EXPIRED và duplicate=0. Gắn ảnh thật từ `11-final-ui-evidence`, không dùng mockup làm minh chứng chạy hệ thống.

## Chương 5 — Đánh giá và giới hạn

Đóng góp kỹ thuật là phối hợp policy/context/provenance, durable streaming, confirmation và kiểm thử lỗi trên các owner service đã có. Hạn chế gồm chưa đánh giá chất lượng IELTS độc lập, chưa xác minh commercial capability trên từng provider/model, public dictionary còn hai execution sites ngoài Hybrid (mặc định bị tắt), thử tải ngắn với dữ liệu nhỏ, chưa chứng minh hiệu năng production hay failover. Các nội dung chưa chạy giữ trạng thái NOT_RUN/BLOCKED tương ứng. Không viết “độ chính xác cao”, “đảm bảo an toàn tuyệt đối” hoặc tỷ lệ cải thiện học tập khi chưa có dữ liệu.

## Đối chiếu ADVISOR / REPORT

Nguồn đối chiếu hiện có là `outputs/smart-ielts-rubric-20261215/delivery/Smart_IELTS_Rubric_Alignment.md`, một bản tổng hợp thứ cấp. Chưa có đầy đủ mô tả mức điểm của rubric REPORT gốc, vì vậy không tự chấm điểm hay tuyên bố đáp ứng toàn bộ rubric chính thức.

| ADVISOR | Trọng số được ghi trong bản đối chiếu | Vị trí nội dung/minh chứng |
|---|---:|---|
| LO01: nền tảng, công thức | 5 | Chương 2; thuật toán hiện hữu, không thay scoring/mastery/FSRS |
| LO02: yêu cầu | 10 | Chương 1,3; RTM, workflows A–H |
| LO03: so sánh giải pháp | 10 | Chương 2; tradeoff resolver/durable state |
| LO04: phân tích, use case | 10 | Chương 3; owner/official/confirmation rules |
| LO05: kiến trúc, dữ liệu | 10 | Chương 3; migrations và sơ đồ trên |
| LO06: hiện thực | 20 | Chương 4; caller inventory, source digest, UI/build |
| LO07: giải thích lựa chọn | 5 | Chương 2,5; giới hạn và tradeoff |
| LO08: kiểm thử | 10 | Chương 4; `03`–`09` và artifacts gốc |
| LO09: hình thức báo cáo | 10 | Tác giả rà Word, trích nguồn, mục lục; chưa nghiệm thu từ Markdown |
| LO10: đóng góp cá nhân | 5 | Tác giả tự xác nhận theo lịch sử commit/công việc; không suy diễn từ code AI |
| LO11: tính khả thi nghiệp vụ | 5 | Chi phí inference/triển khai là giả định; không đo doanh thu hoặc thay tài chính thật |

REPORT LO01–LO08 trong bản thứ cấp lần lượt ánh xạ ADVISOR LO02,03,04,05,06,08,09 và bảo vệ; trọng số 10,10,10,10,20,10,10,20. Cần giảng viên đối chiếu rubric gốc trước khi xác nhận. Dùng `13-defense-demo-script.md` cho phần trình bày, không thay kết quả thực nghiệm bằng lời quảng bá.

## Số liệu phiên xác minh cuối

Candidate `rc6`, digest `556a8f44194c2a1ecf384a2989c693336ff762cc7bc13c19be27a5aefb28630a`. Các nhóm chạy bằng các lệnh riêng; không phải một lượt chạy thống nhất hoặc một nghiên cứu chất lượng mô hình.

| Nhóm | Detected / thực thi | Kết quả |
|---|---:|---|
| Backend full verify | 1456 / 979 | {"PASSED": 979, "SKIPPED": 477} |
| management-web unit | 22 / 22 | passed 22, failed 0 |
| main-web unit | 47 / 47 | passed 47, failed 0 |
| Flutter | 131 / 131 | {"PASSED": 131}; administrative events excluded |
| Browser final selected | 26 / 26 | {"PASSED": 26} |
| Commercial / expert IELTS | 0 / 0 | NOT_RUN, quality/evidence/tool-choice rates null |

Phát hiện rc5: thao tác chọn Personal đã có POST source SYSTEM. Bản sửa rc6 giữ explicit source/model qua options refresh/revocation, có 6 unit regression và assertion browser trực tiếp payload. Các lỗi setup/fixture và kết quả rc5 được giữ riêng trong 03; không tính vào denominator final selected.

Recovery và load được thực thi trên backend rc5, đối chiếu từng input byte-identical backend rc6. Không gán thành một lượt process-kill/load mới trên full stack rc6. p95 controlled ~27.6s tại 10 VU là giới hạn local. Không có capacity/SLA hoặc hiệu quả tăng band được chứng minh.

## Ánh xạ hình minh họa và số liệu vào Chương 4

| Vị trí đề nghị | Ảnh / bảng thực nghiệm | Nguồn |
|---|---|---|
| 4.1 Workspace và composer | [tutor-1366-light.png](11-final-ui-evidence/tools__artifacts__phase7-tools-Phase-7-real--e0456-nt-keyboard-and-dark-review__tutor-1366-light.png) | Phiên browser rc6; hash trong index.json |
| 4.1 Responsive và dark theme | [tutor-390-dark.png](11-final-ui-evidence/tools__artifacts__phase7-tools-Phase-7-real--e0456-nt-keyboard-and-dark-review__tutor-390-dark.png) | Phiên browser rc6; hash trong index.json |
| 4.2 Mobile actual source | [mobile-mentor-personal-source.png](11-final-ui-evidence/migration__artifacts__phase7-migration-Phase-7-F-c13e2-e-quota-and-rollout-failure__mobile-mentor-personal-source.png) | Phiên browser rc6; hash trong index.json |
| 4.2 Mobile xử lý lỗi quota | [mobile-mentor-quota-error.png](11-final-ui-evidence/migration__artifacts__phase7-migration-Phase-7-F-c13e2-e-quota-and-rollout-failure__mobile-mentor-quota-error.png) | Phiên browser rc6; hash trong index.json |
| 4.3 Quản trị usage | [management-inference-statistics.png](11-final-ui-evidence/migration__artifacts__phase7-migration-Managemen-eff08-k-preserves-Personal-choice__management-inference-statistics.png) | Phiên browser rc6; hash trong index.json |
| 4.4 Kiểm thử phần mềm | 03-verification.json và bảng số liệu ở trên | Whole Maven, unit/widget và browser là các nhóm riêng |
| 4.5 Hiệu năng | 06-performance-evaluation.md | Đo local cùng backend bytes, giới hạn mẫu được nêu rõ |
| 4.6 Phục hồi | 09-recovery-and-rollback.md | Actual child JVM kill/restart, database còn sống |

Trong Chương 5, hướng đánh giá tiếp theo tập trung vào phản hồi commercial model được cấp phép, chấm chuyên gia IELTS, thử thiết bị thật và tải staging có dữ liệu đại diện. Đây là các điều kiện đánh giá/vận hành chưa hoàn thành, không phải kết quả đạt được hoặc quyết định mở rộng chức năng.
