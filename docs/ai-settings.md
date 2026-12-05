# Cấu hình AI (P0)

**Cập nhật AI Configuration Center:** xem [báo cáo triển khai V119](ai-configuration-center.md) cho bản nháp toàn trang, luồng API key riêng, kiểm tra xác thực, timeout/retry động và audit diff. Tài liệu dưới đây mô tả nền tảng V117/V118, được mở rộng bởi V119.

Admin mở Management `/settings` → **Cấu hình AI** (`/settings/ai`). AI là một mục thuộc khu vực Cấu hình chung. `V117__ai_system_settings.sql` tạo cấu hình, tuyến model và lịch sử. `V118__ai_providers_and_task_controls.sql` mở rộng năm nhà cung cấp, danh sách model và trạng thái từng chức năng; RLS chặn truy cập trực tiếp bằng anon/authenticated. Không chỉnh sửa V117 để bổ sung schema mới.

## API

Tất cả yêu cầu cần JWT có authority `admin`:

- `GET /api/v1/admin/settings/ai`: revision, encryptionReady, providers, tasks và taskEnabled. Mỗi provider gồm enabled, registered, keySource, keyConfigured, baseUrl (chỉ đọc), models.
- `PUT /api/v1/admin/settings/ai`: `{revision, providers: {GEMINI: {enabled, registered, models, keyAction, apiKey?}, NVIDIA: {...}, OPENAI: {...}, ANTHROPIC: {...}, OPENROUTER: {...}}, tasks: {IMPORT: [{provider,model}], CHAT: [...], QUIZ: [...], WRITING: [...], SPEAKING: [...], DICTIONARY: [...], SPEAKING_FOLLOW_UP: [...]}, taskEnabled: {IMPORT: true, CHAT: true, QUIZ: true, WRITING: true, SPEAKING: true, DICTIONARY: true, SPEAKING_FOLLOW_UP: true}}`.
- `POST /api/v1/admin/settings/ai/test`: `{provider,model}`. Thử đúng model bằng yêu cầu văn bản ngắn, tối đa 20 giây đọc; có thể tính phí. Không kiểm tra ảnh/âm thanh hay tự đổi model khi lỗi. Trả success/message/latencyMs/checkedAt.
- `GET /api/v1/admin/settings/ai/history?page=0&size=20`: PageResponse, mới nhất trước.

`keyAction` là KEEP, REPLACE hoặc CLEAR. KEEP giữ nguyên nguồn hiện tại; REPLACE lưu key mã hóa AES-256-GCM; CLEAR vô hiệu hóa cả key mặc định từ môi trường cho provider đó. API không trả plaintext/ciphertext. Khi tắt provider, router bỏ qua provider đó. Mỗi chức năng có 1–8 tuyến duy nhất theo thứ tự ưu tiên; có thể dự phòng qua provider khác. NVIDIA adapter hiện chỉ hỗ trợ văn bản nên bị bỏ qua khi đầu vào có ảnh/âm thanh.

Chưa có override thì dùng biến môi trường hiện tại. Các tác vụ mới kế thừa CHAT đến lần cấu hình đầu tiên. Writing/Speaking/từ điển/câu hỏi tiếp nối đã có tuyến riêng. QUIZ giữ nhóm cấu hình sẵn có; không bổ sung tính năng tạo quiz mới.

Nhà cung cấp hỗ trợ: GEMINI, NVIDIA, OPENAI, ANTHROPIC, OPENROUTER. Ba adapter mới chỉ hỗ trợ văn bản; yêu cầu có ảnh/âm thanh được bỏ qua để thử tuyến phù hợp tiếp theo. OpenAI/OpenRouter dùng Chat Completions, Anthropic dùng Messages với header phiên bản 2023-06-01. Endpoint cố định trên máy chủ, không cho thay URL từ UI. Danh sách model do Admin khai báo (tối đa 100 mã, không trùng), không phải kết quả khám phá model từ provider; hỗ trợ hậu tố `:free` của OpenRouter. Model nhập trực tiếp trong cấu hình chức năng được UI thêm vào danh sách của provider.

`registered` xác định các thẻ đã thêm trên UI; runtime bỏ qua provider chưa đăng ký. Provider có key môi trường được nhận diện sẵn. Provider chưa đăng ký không có card giả; dùng Thêm nhà cung cấp. `taskEnabled=false` chặn gọi AI của tác vụ tại router, trước khi gửi yêu cầu ra ngoài. Nếu client cũ không truyền registered/models/taskEnabled thì giữ giá trị đã có (thay key tự đăng ký provider); providers vẫn cần đầy đủ năm enum.

Lưu có khóa hàng và kiểm tra revision; 409 yêu cầu tải lại. Cấu hình và lịch sử commit trong cùng transaction. Lịch sử lưu actor UUID, tên hiện tại, thời gian và thay đổi model/key action (không lưu giá trị key). Sai dữ liệu trả 400/422, thiếu quyền 403, chưa đăng nhập 401. Từ V119, kết quả xác thực/inference gần nhất được lưu tại provider và bị xóa khi thay key; không khẳng định mọi model hoặc media đều hoạt động.

## Triển khai và khôi phục

Chạy backend mới để Flyway áp dụng V117 và V118, sau đó triển khai management web đồng thời (contract providers mở rộng). Cần `APP_ENCRYPTION_KEY` có ít nhất 32 ký tự ngẫu nhiên (hoặc SEPAY_MASTER_KEY hợp lệ để tương thích). Khóa gốc ở máy chủ; giữ ổn định và sao lưu riêng. Thiếu khóa thì vẫn đọc trạng thái và dùng key từ môi trường được, nhưng không thể lưu key mới. Không đổi khóa gốc khi còn ciphertext cũ; cần quy trình giải mã/mã hóa lại có kiểm soát. Các biến OPENAI_API_KEY, ANTHROPIC_API_KEY, OPENROUTER_API_KEY và *_BASE_URL là tùy chọn ở backend; mặc định nhập key qua UI và cấu hình model thủ công. Không tự chọn model mới làm thay đổi tuyến đang chạy.

Không sửa endpoint provider từ UI. Sau khi lưu cấu hình, yêu cầu AI tiếp theo đọc snapshot mới, yêu cầu đang chạy tiếp tục với snapshot của nó. Circuit breaker phân biệt revision nên lỗi trước khi thay key không khóa cấu hình mới.

V117 chỉ thêm bảng, không thay dữ liệu nghiệp vụ cũ. Khi cần quay lại cấu hình trước, nhập lại model và thay key từ kho bí mật; lịch sử không chứa key để phục hồi. Không tự xóa bảng hoặc bỏ migration đã áp dụng.

Kiểm thử: `mvn -Dtest=AiSettingsIntegrationTests,AiProviderRouterTests,WritingAiEvaluatorTests,SpeakingAiEvaluatorTests,SpeakingAdaptiveFollowUpServiceTests test`. Integration dùng PostgreSQL Testcontainers và HTTP provider giả lập trên loopback, không gọi provider thật hay sửa cấu hình production.

Giao thức tham khảo: [OpenAI Chat Completions](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create), [Anthropic Messages](https://platform.claude.com/docs/en/api/messages/create), [OpenRouter Chat Completions](https://openrouter.ai/docs/api/api-reference/chat/create-a-chat-completion). Kiểm thử adapter độc lập: `AdditionalAiModelClientsTests` (HTTP loopback, không cần key thật).
