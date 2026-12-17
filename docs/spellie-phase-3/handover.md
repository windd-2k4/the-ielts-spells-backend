# Bàn giao Phase 3 — Context-aware Tutor & Mistake Explanation

15/12/2026, Asia/Saigon. Development/test theo yêu cầu Phase 3 và bàn giao Phase 2. Chưa triển khai production, dùng khóa thương mại hoặc chuyển sang Phase 4. Người quản lý dự án quyết định nghiệm thu.

## A. Executive Summary

Đã mở rộng Conversation Engine hiện hữu để Tutor đọc ngữ cảnh Reading/Listening, bài Writing, phiên Speaking, câu sai và từ vựng thuộc quyền học viên. Có context selector, sidebar tại trang nguồn, pin ngữ cảnh cho từng generation, dữ liệu nguồn/AI phân biệt, evidence validation, learning-data consent và phê duyệt provider riêng. Không viết lại AI Engine, grading/evaluation hoặc Adaptive algorithms.

## B. Existing Components Reused and Audit

Tái sử dụng Phase 1 credential resolver/policy/consent/quota/router, Phase 2 conversation lifecycle/stream/cancel/retry/regenerate/history/replay; JWT, JDBC/Flyway/PostgreSQL và error envelope. Testing module cung cấp student Reading/Listening/Writing/Speaking delivery; Progress module cung cấp vocabulary notebook. Không dùng API quản trị để lấy feedback cho học viên.

[Thiết kế và mapping thực tế](technical-design.md) ghi dữ liệu đã tồn tại, publication/enrollment/attempt/version gates, thiếu transcript/timestamp/evidence, phạm vi Writing/Speaking theo attempt và các giới hạn. Context facades là public application API của module sở hữu; AI không trực tiếp đọc bảng Testing/Progress. Mistake Notebook dùng attempt/question có thật và giải thích nguồn, không sửa phân loại lỗi hoặc mastery.

## C. Changes and Source Preservation

Backend: `shared/application/TutorLearningContext`, `testing/TutorLearningSources`, `progress/TutorVocabularySource`, `aimentor/application/conversation/LearningContextService`; mở rộng conversation DTO/service/repository/controller và resolver hiện hữu. Chỉ mở visibility của bộ trích văn bản `ReadingEvidenceOffsets.passageText` để tái sử dụng canonical UTF-16 hiện có; không đổi thuật toán repair/materializer hoặc sửa evidence trong database. Admin provider approval có learning-data flag mặc định off. Reading/Listening/câu sai được server gán MISTAKE_EXPLANATION; các ngữ cảnh Tutor còn lại dùng TUTOR, mỗi feature có policy/preference/consent/quota riêng. Không nhận feature thực thi từ client.

Frontend: shared context contracts, `TutorContextPanel`, `ContextualTutor`, mở rộng Workspace/hook/API/Markdown. Launch action được bổ sung tại Reading Result/Explanation, Listening review dùng cùng component, Writing Result, Speaking Result, Mistake Notebook và Flashcards. Management AI settings có review riêng việc gửi dữ liệu học tập.

Baseline status/hash được chụp trước sửa, gồm các thay đổi chưa commit của người dùng. [source-preservation.json](source-preservation.json) liệt kê tệp cũ trong phạm vi và drift ngoài phạm vi; không reset/overwrite/reformat Adaptive/Reading/Reporting/StudentPortal hiện hữu. Sửa CSS Writing giới hạn ở scrollbar của trang Writing vì webpack QA không chấp nhận global selectors trong CSS module; không sửa global theme hoặc tài chính.

## D. Database Changes and Recovery

V139 thêm `ai_conversations.context_reference` và `ai_generation_contexts` (generation FK, reference, source digest, learning-consent version/provider, validated blocks). Không lưu trùng toàn bộ passage/transcript/essay vào context table. Source digest chuẩn hóa map key để ổn định; source đổi thì phản hồi cũ bị ẩn thay vì giả định còn tái hiện được.

V140 thêm `ai_access_provider_approvals.learning_context_enabled`, mặc định false. Migration V139 đã được thử trên PostgreSQL disposable khi bổ sung gate này nên dùng forward migration, không sửa migration đã áp dụng. V137/V138 và schema tài chính giữ nguyên. Chỉ chạy database Testcontainers phi tài chính; không database vận hành.

Rollback: tắt TUTOR/MISTAKE_EXPLANATION hoặc global switch, revert code theo quy trình vận hành và giữ bảng additive. Không drop/repair migration. Xóa conversation cascade references/blocks; retention/backup deletion tiếp tục là gate trước rollout.

## E. API Contracts and Architecture

[Technical design](technical-design.md) có architecture diagram, context resolution sequence, evidence validation flow, exam-integrity flow và bảng API. API mới dưới `/api/v1/student/ai`: GET context options; POST items/resolve; PUT conversation context. Send/regenerate nhận learning-consent version/provider riêng. History/generation trả active/pinned context và validated blocks. GET options có conversationId tùy chọn để server lấy đúng feature; owner được kiểm tra trước đọc.

Context switch bị chặn khi đang streaming. Regenerate dùng source của generation cũ, kiểm tra lại quyền và digest. Context cũ bị xóa, unpublish, mất ghi danh hoặc có attempt đang diễn ra từ cùng test thì history được redaction, SSE replay bị chặn, không gọi provider. Hội thoại GENERAL không tự lấy nguồn và không mang lượt chat của context khác vào prompt.

## F. UI/UX and Screenshots

Sidebar dùng chung Workspace/Conversation Engine, history và SSE; không có lịch sử riêng theo kỹ năng. Có mascot chính thức, gợi ý theo loại context, context chip/selector, curated explanation không gọi AI, consent riêng theo provider, actual source/model, streaming/Stop/retry/regenerate, source cards và mở trong Workspace. Desktop có thể resize và đọc trang nguồn; mobile hoặc khi mở từ modal Notebook dùng native dialog đúng top layer, focus trap/Escape/focus return và scroll locking. Source link đóng sidebar để đọc/highlight nguồn; mở lại giữ conversation ID và đối chiếu lại câu đang chọn. Khi đang streaming, đổi context vẫn bị chặn.

Markdown HTML/script/images không thực thi; contextual AI links không được tạo navigation tự do. Evidence links do backend tạo đến trang nguồn, không dùng href do LLM đề xuất. Curated answer comparison/explanation, existing feedback, validated source quote và AI text có nhãn riêng. Thiếu timestamp/transcript/evidence được ghi rõ; không STT/alignment hoặc chấm lại Speaking/Writing. Bài Writing có hình chỉ gửi văn bản/mô tả có sẵn, không gửi ảnh.

Ảnh QA được liệt kê tại [verification.json](verification.json), gồm Reading, Listening, Writing, Speaking, Mistake Notebook, Workspace, mobile và dark mode. Đây là dữ liệu tổng hợp development/test; provider loopback trả text đã định trước. Audio QA là WAV im lặng tự tạo, ghi rõ trong fixture, không được trình bày như audio thi thương mại hoặc kết quả STT.

- [Reading sidebar](screenshots/reading-sidebar-desktop.png), [Workspace khôi phục ngữ cảnh](screenshots/context-workspace-desktop.png).
- [Listening transcript và thiếu timestamp](screenshots/listening-sidebar.png).
- [Writing feedback](screenshots/writing-sidebar.png), [Speaking feedback](screenshots/speaking-sidebar.png).
- [Mistake Notebook](screenshots/mistake-notebook-sidebar.png).
- [Mobile](screenshots/context-sidebar-mobile.png), [mobile dark](screenshots/context-sidebar-mobile-dark.png).
- [Quota state](screenshots/context-quota-state.png).

## G. Verification Results

Số ca, suite names, exit codes, logs, screenshot dimensions/hashes và nguồn kiểm thử nằm trong [verification.json](verification.json). Kết quả cuối chỉ được cập nhật từ Surefire/Playwright thực thi; không cộng lặp các lượt sửa trung gian.

| Kiểm tra cuối | Kết quả |
| --- | --- |
| Maven verify — context + Hybrid Access + Conversation + AI legacy/crypto/adapters/settings/Modulith | **118 ca khác nhau đạt**, 0 failure/error/skipped; 115 ca hồi quy và các lượt verify tập trung 21/22 ca sau sửa canonical offsets / history cũ / shared options (các ca lặp không cộng hai lần) |
| pnpm typecheck — Main/Management | Đạt, exit 0 |
| pnpm build — Main/Management | Đạt, exit 0 |
| Browser Phase 2 ordinary chat regression | **3/3 đạt**, 0 failed/skipped/flaky |
| Browser Phase 3 contextual flows | **4/4 đạt**, 0 failed/skipped/flaky |
| git diff --check backend/frontend/mobile | Đạt, exit 0 cả ba repo |

Maven dùng JDK 21, POM verification trỏ source/test/resources hiện tại với output riêng `D:/KLTN/.qa/spellie-phase3-build/target`; không clean target IDE. Frontend Next output QA/build riêng. PostgreSQL 16 Testcontainers và Spring HTTP thật; chỉ portal/auth shell và media QA được fixture hóa, Tutor/review/context API và SSE không bị mock/buffer.

Backend tests kiểm tra owner/role/course/question/version, publication/in-progress/mock restrictions, source revoke/delete/change, active khác version cùng test, source pinning/switch/regenerate, explicit data consent/provider approval, feature policy, evidence/offset/timestamp validity, budget/prompt injection/invalid structured references, feedback publication và quota/cancel/401/429 regression.

Các vấn đề trung gian đã được xử lý hoặc ghi rõ trong log: Docker Engine chưa khởi động; fixture sửa immutable test version; transaction rollback khi bắt lỗi source revoked; fixture dùng teacher status không tồn tại; nút launcher bị vùng review che; CSS module Writing có selector global không hợp lệ với webpack; selector test trùng option ẩn; fixture source policy SYSTEM_PREFERRED khiến lựa chọn Personal vẫn dùng System đúng policy; sidebar nằm dưới native Notebook dialog. Đã sửa fixture theo hợp đồng thay vì đổi behavior để làm xanh test. Ca hỏi tiếp chờ đủ số assistant messages rồi mới kiểm tra completion, tránh đọc nhầm phản hồi trước và đổi context khi lượt mới còn chạy. Mapping Speaking được kiểm tra bằng feedback cấp phiên `__ATTEMPT__`, không chỉ transcript; evidence được kiểm tra thêm với nhiều đoạn văn và canonical UTF-16. Watcher kết thúc bằng completion flag, tránh interrupt JDBC đang chạy.

## H. Security Review

Mỗi resource lấy owner từ JWT và đối chiếu module API. Header gate chạy trước answer key/solution/transcript fetch. Client mode/publication/role/answer không mở quyền. Reauthorize khi load, execute, stream delta, replay và regenerate; fingerprint chống hiển thị source cũ như nguồn hiện hành. Các lượt user/assistant cũ cùng reference cũng bị loại khỏi prompt nếu source digest hoặc quyền không còn hợp lệ, không chỉ redaction trên UI. Source text là untrusted user data, không ghép vào system instruction; không tool calls hoặc endpoint execution từ LLM.

Learning-data consent không được suy từ ordinary chat/Personal Key consent. Admin learning-data approval mặc định off và kiểm tra lại khi invoke; không phí/key thương mại. Credentials chỉ đi qua resolver/adapter, không trong context, DTO, SSE, notebook hay localStorage. Không lấy email/profile/finance projection cho context. User-authored free text vẫn có thể chứa thông tin riêng; consent và chính sách dữ liệu vẫn cần được vận hành rà soát.

Evidence phải có source thật và quote/offset khớp; timestamp phải có metadata/duration hợp lệ. Optional LLM references được giới hạn và kiểm tra sau stream; sai thì bỏ, giữ text với limitation, không gọi thêm LLM sửa format. Không thay đáp án/điểm/feedback chính thức, error classifications, mastery, review schedule hoặc tự lưu từ.

## I. Acceptance Evidence

- [x] Có triển khai context model/resolver/authorization và UI dùng chung Conversation Engine.
- [x] Có PostgreSQL/fake-provider và browser tests để kiểm chứng các luồng trong phạm vi dữ liệu hiện có.
- [x] Có backend-owned evidence, publication/exam guards và consent/provider gates riêng.
- [x] Có dataset đánh giá nhỏ, nguồn microtexts tự tạo, phân biệt software/protocol/model/human evaluation.
- [ ] Kết luận nghiệm thu Phase 3 của người quản lý — chưa tự đánh dấu.
- [ ] Commercial model và human-reviewed IELTS evaluation — chưa chạy.
- [ ] Production rollout — không thuộc quyền/phạm vi nhiệm vụ.

## J. Remaining Issues and Limits

Không đánh đồng fake protocol tests với chất lượng IELTS. [quality-evaluation-dataset.json](quality-evaluation-dataset.json) có TFNG/MCQ/headings, Listening distractor/spelling/paraphrase, Writing/Speaking feedback, missing/contradictory evidence, restrictions/cross-user/injection. Các ca chuyên môn chưa chạy model thương mại hoặc được chuyên gia IELTS review; actual model behavior để null, không bịa điểm chất lượng.

Writing/Speaking context dùng student attempt APIs hiện có; chưa bao phủ standalone course-writing submission/evaluation không có attempt contract tương ứng. Không lấy audio/ảnh cho LLM, không tạo transcript/timestamp/IPA có nhãn nguồn nếu không có dữ liệu. Prompt injection được giới hạn bằng quyền/schema/provenance; không tuyên bố model miễn nhiễm mọi injection/hallucination hoặc ngăn gian lận bằng AI ngoài hệ thống.

Listening QA xác nhận transcript/evidence và trạng thái thiếu timestamp; chưa nghiệm thu playback của audio nguồn. Ảnh có thể hiện audio chưa tải được trong fixture; WAV tổng hợp đăng ký trong browser test không chứng minh URL/permission của file audio thực hoặc khả năng STT/alignment.

Nguồn quá dài bị từ chối thay vì cắt evidence hoặc gọi summary LLM; chưa có paragraph-range selector cho essay lớn. Discovery giới hạn tài nguyên gần đây; không có shared cache. Reauthorization đọc DB thường xuyên, chưa benchmark tải production. Worker vẫn in-process, không distributed queue hoặc provider resume; retention purge/backup/bulk key rotation và full manual accessibility audit chưa triển khai. Mobile Mentor/caller legacy không chuyển hàng loạt sang BYOK.

## K. Phase 4 Preparation

Typed read-only source APIs, schema-versioned references, validated blocks và feature-scoped usage là các điểm mở rộng có thật. Muốn thêm Personal Learning Analysis cần thiết kế riêng projection, quyền, dữ liệu/sample/time/source và chuyên môn đánh giá; không lấy dữ liệu quản trị hoặc tự tạo chart/mastery metrics. Chưa triển khai Phase 4, learning analytics/adaptive recommendation integration, tools, AI writes hoặc production.
