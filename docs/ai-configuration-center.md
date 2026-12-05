# AI Configuration Center — báo cáo triển khai P0

Ngày kiểm chứng: 03/12/2026. Sản phẩm hiện tại là The IELTS Spells; giữ nhận diện, sidebar và header của dự án. AI tiếp tục là mục con của **Cấu hình**, không thay thế toàn bộ khu vực cấu hình hệ thống.

## 1. Khảo sát và phạm vi

Backend là Spring Boot modular monolith; Management là React/Vite. Tái sử dụng AiProviderRouter, các adapter HTTP, PostgreSQL/Flyway, apiFetch, JWT authority `admin`, native dialog và Phosphor. Không thêm microservice, SDK, UI library hoặc kho cấu hình song song.

| Nghiệp vụ hiện có | Feature key giữ nguyên | Bằng chứng mã nguồn | Đầu vào có ý nghĩa |
|---|---|---|---|
| Nhập đề | IMPORT | testing/application/AiTestParserService.java | Văn bản, đầu ra JSON; caller này không gửi ảnh |
| AI Tutor | CHAT | aimentor/application/AiMentorApplicationService.java | Văn bản hội thoại, JSON |
| Chấm Writing | WRITING | writingevaluation/infrastructure/WritingAiEvaluator.java | Văn bản, ảnh Task 1 khi có, JSON |
| Chấm Speaking | SPEAKING | testing/application/SpeakingAiEvaluator.java | Audio thực tế và transcript, JSON |
| Từ điển, từ vựng Speaking | DICTIONARY | dictionary/application/DictionaryApplicationService.java; testing/application/SpeakingVocabService.java | Văn bản, JSON |
| Câu hỏi Speaking tiếp nối | SPEAKING_FOLLOW_UP | testing/application/SpeakingAdaptiveFollowUpService.java | Transcript, JSON |

Các đường dẫn Java trong bảng tính từ `src/main/java/com/theieltsspells`. QUIZ có cấu hình kỹ thuật cũ nhưng chưa có caller sản phẩm, được giữ trong contract để tương thích và không quảng bá trên UI. Việc tách CHAT đã có từ P0 trước; lượt này kiểm chứng và giữ các caller độc lập, không tạo feature key khác cho cùng nghiệp vụ.

Các thành phần AI liên quan khác đã được khảo sát: `SpeakingExaminerSpeechService` và `SpeachesSpeechClient` dùng model STT/TTS riêng (Whisper/Kokoro); Dictionary có LibreTranslate. Những dịch vụ này không đi qua AiProviderRouter. P0 này không đưa thêm Speaches/LibreTranslate thành nhà cung cấp mới hoặc thay model của chúng. Model/voice tương ứng vẫn dùng cấu hình máy chủ. Cache TTS hiện có tiếp tục thuộc module Speaking.

Trọng tâm Gemini/NVIDIA. OpenAI/Anthropic/OpenRouter đã được triển khai theo yêu cầu trước của người dùng, được giữ để tránh làm hỏng cấu hình đang có. Lượt này không thêm provider mới; UI luôn có Gemini/NVIDIA và giữ các provider khác nếu đã đăng ký.

## 2. Giao diện và luồng lưu

Route chung `/settings`; route AI `/settings/ai`. Đúng ba tab:

1. **Nhà cung cấp:** hai cột trên desktop, một cột trên mobile; logo hiện có, switch bản nháp, key đã che, cập nhật cuối/người cập nhật, xác thực và inference riêng, quản lý danh sách model. Chưa có dữ liệu không được thay bằng thời gian hoặc tên giả.
2. **Model theo chức năng:** tìm kiếm, lọc provider/trạng thái, model chính/dự phòng có thứ tự, trạng thái cấu hình và drawer. Drawer rộng 600px, full screen trên điện thoại, header/footer cố định, phần nội dung cuộn. Có yêu cầu text/audio/ảnh tùy nghiệp vụ, thêm/xóa/đổi thứ tự tối đa tám tuyến, cảnh báo khả năng không tương thích và chạy thử bản nháp.
3. **Vận hành & lịch sử:** timeout mỗi lần gọi, ngân sách toàn chuỗi, retry, backoff, nhóm lỗi cho phép fallback; audit table có tìm kiếm, thời gian, actor, loại cấu hình, hành động, phân trang và drawer so sánh trước/sau.

Drawer **Áp dụng cấu hình** chỉ thay state bản nháp; không gửi PUT. Chuyển tab giữ bản nháp. **Lưu thay đổi** mới lưu và kích hoạt đồng thời provider flags, catalog, routes, task flags và policy. Nút lưu bị khóa nếu không dirty hoặc có lỗi. Lỗi 409/lỗi mạng giữ nội dung; tải lại/hủy/rời trang có xác nhận. Refresh/đóng tab có beforeunload. Management dùng RouterProvider của React Router hiện có để useBlocker xử lý cả điều hướng trong ứng dụng và back/forward; không đổi URL hoặc cấu trúc route nghiệp vụ.

API key có modal riêng, nhập key mới, hiện/ẩn giá trị đang nhập, link trang lấy key, cảnh báo bảo mật và thông báo rõ **có hiệu lực ngay**. Modal không chứa key đã lưu. Key không đi vào draft thông thường, storage, cookie, log hay audit. Cập nhật key tăng revision, reset kết quả kiểm tra cũ và giữ các bản nháp không bí mật của trang. Xóa key yêu cầu xác nhận ảnh hưởng và không tự quay về key môi trường.

## 3. Contract API

Mọi endpoint dưới `/api/v1/admin/settings/ai` cần `admin`; người dùng khác không có quyền. Không bổ sung role mới.

| Method | Đường dẫn tương đối | Hành vi |
|---|---|---|
| GET | `/` | Active View: revision, providers, routes, taskEnabled, policy, providerDetails, adapter capabilities, feature requirements |
| PUT | `/` | Lưu toàn bộ cấu hình trong một transaction, kiểm tra revision; UI chỉ gửi keyAction KEEP |
| PUT | `/providers/{provider}/credential` | `{revision,keyAction:REPLACE hoặc CLEAR,apiKey?}`; key có hiệu lực ngay, audit không chứa key |
| POST | `/providers/{provider}/authenticate` | GET models thật với key đã lưu, không inference; lưu kết quả và danh mục API đã trả. NVIDIA trả scope PUBLIC_CATALOG, chưa xác minh key |
| POST | `/test` | `{provider,model}`; chạy inference văn bản một model đã chọn, có thể tính phí |
| POST | `/trial` | `{task,configuration}`; chạy chuỗi bản nháp bằng key đã lưu, dữ liệu văn bản/JSON tổng hợp |
| GET | `/history` | PageResponse; page/size/query/from/to/actor/type/action; lọc phía PostgreSQL |
| GET | `/history/actors` | Các actor có audit để lọc |

HTTP 400 cho dữ liệu sai định dạng; 401 chưa xác thực; 403 không có quyền; 409 revision cũ; 422 vi phạm quy tắc; 429 quá tần suất. Kiểm tra xác thực, inference và trial dùng chung giới hạn **5 lần/Admin/phút**, đếm atomically bằng PostgreSQL nên không phụ thuộc một process Java. Có `Retry-After: 60`.

Các trường bổ sung trong View và Update được khai báo tại `shared/ai/AiSettingsService.java`, TypeScript đồng bộ tại `apps/management-web/src/lib/aiSettings.ts`. `AiOperatingPolicy` giới hạn retry 0–3, timeout 1–600 giây nếu override, toàn chuỗi 1–3600 giây. Timeout null tiếp tục dùng timeout riêng của caller. Cấu hình cũ chưa có policy row vẫn kế thừa biến môi trường, không bị đổi đồng loạt về một timeout chung.

## 4. Luồng định tuyến và tính nguyên tử

Router đọc một SQL snapshot gồm revision, credentials, provider flags, ordered routes, task flags và policy. Mỗi request giữ snapshot đó; request tiếp theo đọc cấu hình mới, không cần restart hoặc cache invalidation riêng.

Thứ tự xử lý: kiểm tra task bật → bỏ provider không có key/đang tắt → kiểm tra adapter hỗ trợ media → circuit breaker → gọi model chính → retry cùng model chỉ khi lỗi tạm thời → fallback theo nhóm lỗi được phép và thứ tự đã lưu. INVALID_REQUEST luôn dừng. Lỗi xác thực không thử các model khác cùng provider trong thời gian cooldown. Decoder nghiệp vụ vẫn kiểm tra JSON/kết quả trước khi coi thành công.

Tối đa tám tuyến và bốn lần gọi/tuyến. Backoff mũ có jitter và giới hạn. Deadline monotonic áp dụng toàn chuỗi, bao gồm call, retry và chờ. Mỗi call bị giới hạn bởi min(timeout request, ngân sách còn lại); FutureTask trên virtual thread được hủy khi hết hạn. Không có retry vòng ngoài bổ sung ở adapter.

Khi thay tuyến Speaking, backend từ chối adapter không nhận audio. Tắt provider bị từ chối nếu chức năng đang bật không còn tuyến phù hợp; có thể thêm dự phòng hoặc chủ động tắt chức năng đó trước. Các routes kế thừa giữ nguyên để không thay hành vi hiện có; router vẫn bỏ qua adapter không hỗ trợ media. UI báo vấn đề để Admin sửa thay vì tự thay model.

## 5. Migration, bảo mật và rollout

Giữ nguyên V117 và V118. Thêm **V119__ai_operations_and_audit_details.sql**:

- `ai_operating_policy`: policy động, constraints giới hạn giá trị; không seed row để giữ mặc định môi trường.
- Provider metadata: updated_at/by, key_version, last_auth, last_inference.
- Audit `details`: các diff có cấu trúc, thêm chỉ mục thời gian và actor; bản ghi cũ không được dựng diff giả.
- `ai_admin_probe_limits`: giới hạn kiểm tra theo actor.
- RLS và revoke cho các bảng mới, không cho anon/authenticated truy cập trực tiếp.

Key giữ AES-256-GCM qua AiSecretCipher và master key máy chủ hiện có. Không thêm secret môi trường mới trong lượt này. Result probe chỉ ghi nếu key_version vẫn khớp, tránh request kiểm tra cũ xác nhận key vừa bị thay. Audit chỉ có config không bí mật hoặc sự kiện credentialUpdated; không có API sửa/xóa audit. Adapter không mang HTTP response body hoặc JSON parser cause thô qua lỗi đã phân loại, tránh key do provider phản hồi bị ghi vào stack trace ở tầng trên.

Triển khai backend mới và để Flyway áp dụng V119, sau đó triển khai frontend đồng bộ. Đây là cập nhật schema/mã nguồn một lần; các lần Admin sửa cấu hình sau đó không cần deploy/restart. Không chạy migration lên production trong quá trình kiểm thử. Nếu rollback ứng dụng, giữ schema bổ sung, không xóa dữ liệu/migration; sao lưu master key theo quy trình hiện có.

## 6. File/module thay đổi chính

Backend: `shared/ai/AiOperatingPolicy.java`, `AiSettingsService.java`, `AiProviderRouter.java`, `AiModelClient.java`, `infrastructure/AiSettingsRepository.java`, các adapter HTTP, `presentation/AiSettingsController.java`, migration V119, `AiOperatingPolicyTests`, `AiSettingsIntegrationTests`.

Frontend: `pages/AiSettingsPage.tsx`, `pages/SettingsPage.css`, `lib/aiSettings.ts`, `components/settings/AiSettingsDialogs.tsx` (giữ logo/dialog), `AiConfigurationPanels.tsx`, `AiOperationsPanel.tsx`, `src/main.tsx` (navigation guard), `scripts/qa-ai-settings.mjs`.

## 7. Kiểm chứng và giới hạn

- Focused backend: 30 tests, 0 failures/errors/skips; PostgreSQL Testcontainers + MockMvc + HTTP loopback, không có key thật.
- Kiểm tra provider mới từ lượt trước, mã hóa, conflict/rollback, per-feature routes, auth persistence/key invalidation, dedicated credential, rate limit chia sẻ endpoint, policy validation, draft trial không kích hoạt, audit filters/diff, audio compatibility, bảo vệ khi tắt provider, retry/fallback policy và wall-clock deadline.
- Frontend workspace typecheck/build đã qua. Browser QA có profile riêng và intercept HTTP: ba tab, credentials, draft không gửi PUT khi Apply, save/conflict, provider impact, policy, audit filter/diff, điều hướng chưa lưu, role guard, lỗi API/429; 1366×768, 1024×768, 390×844. Không có fixture trong luồng production.
- Full `mvn verify` lượt cuối: 432 tests, 1 failure + 3 errors, 4 skipped. Bốn lỗi đều thuộc `attendance/application/ZoomSyncIntegrationTests`: webhook không tạo job mong đợi, mock collect không được gọi và truy vấn job không có dòng. Các kiểm thử AI trong full run vẫn qua. Không sửa module Zoom trong tác vụ này. Log: `D:/KLTN/artifacts/ai-center-verify-final.log`.

Chạy riêng `mvn -Dtest=ZoomSyncIntegrationTests test` tái hiện cùng 1 failure + 3 errors, không chạy nhóm AI. Log `D:/KLTN/artifacts/ai-center-zoom-isolation.log`. Không sửa hay bỏ qua test để đánh dấu toàn dự án xanh.

Đã fetch và kiểm tra lại `origin/yami` (b8dcc94): migration mới nhất trên nhánh là V116, không trùng V117/V118/V119. Working tree không có version Flyway trùng nhau.

Giới hạn có chủ đích: danh mục `/models` không đảm bảo quyền inference hoặc capability ảnh/audio cho từng model; UI chỉ khẳng định capability của adapter và hiển thị chưa xác minh cho model. [Danh mục NVIDIA](https://integrate.api.nvidia.com/v1/models) đã được kiểm chứng công khai khi không gửi key: kết quả GET 200 chỉ trả scope PUBLIC_CATALOG và badge **Chưa xác minh key**, không ghi nhận xác thực thành công. Cần chạy inference được cho phép để kiểm tra quyền gọi model. Auth check không được gộp với inference. Trial dùng văn bản/JSON tổng hợp, giới hạn 20 giây/call và 30 giây/chuỗi, chưa thử rubric/audio/ảnh. Chưa thu thập token usage vào DTO của adapter, không dựng số token/chi phí giả. Tham số temperature/max output tokens vẫn do caller nghiệp vụ quản lý; drawer chỉ hiển thị các cấu hình đang được hỗ trợ, không thêm override giả. Chưa thêm chi phí/token dashboard, A/B testing, marketplace, prompt management, STT/TTS configuration hoặc nhóm cấu hình khác.

Ảnh thực tế từ browser QA tại `D:/KLTN/artifacts/ai-configuration-center`: desktop-providers.png, desktop-models.png, desktop-operations.png, desktop-audit.png, desktop-drawer.png, desktop-audit-diff.png; các biến thể tablet-* và mobile-*.

## Nhà cung cấp tùy chỉnh (V120)

Admin có thể thêm nhiều nhà cung cấp bằng tên hiển thị, base URL, API key và 1–100 mã model. Mỗi nhà cung cấp có ID `CUSTOM_<UUID>` sinh tại máy chủ, endpoint và credential riêng. Năm ID dịch vụ cũ giữ nguyên trên wire; `AiProvider` trở thành value object nhận năm ID cũ hoặc ID tùy chỉnh hợp lệ. Map cấu hình/runtime/circuit/route được khóa theo định danh này, không theo tên hiển thị hoặc giao thức.

- `POST /api/v1/admin/settings/ai/providers/custom`: `{revision,name,baseUrl,keyAction:"REPLACE",apiKey,models}`.
- `PUT /api/v1/admin/settings/ai/providers/{provider}/custom`: cùng cấu trúc; `keyAction:"KEEP"` giữ key hiện tại. Chỉ sửa nhà cung cấp tùy chỉnh đã tồn tại.
- Hai endpoint kế thừa quyền Admin, khóa revision và transaction; trả `View` mới sau lưu có hiệu lực ngay. 400 cho DTO không hợp lệ, 409 cho revision/tên trùng, 422 cho quy tắc nghiệp vụ. Tối đa 50 nhà cung cấp tùy chỉnh, tên tối đa 80 ký tự, URL tối đa 500, model không trùng và không xóa model đang được tuyến dùng.
- View có `name`/`custom` trong provider, chứa endpoint/model/metadata và không có key. Lưu chung toàn trang, credential, authenticate, test, trial, tắt/bật, audit và các bộ chọn route chấp nhận ID tùy chỉnh đã lưu.
- Adapter dùng giao thức OpenAI-compatible: GET `/models`, POST `/chat/completions`, Bearer key riêng; chỉ khai báo nhận text. Không tự quảng bá ảnh/audio cho endpoint mới. Các tuyến Speaking cần audio bị từ chối; yêu cầu có ảnh bỏ qua adapter text.
- API key dùng cipher hiện tại; không lưu/ghi lịch sử/trả key thô. Audit ghi tên, URL, model và cờ credentialUpdated. Đổi endpoint hoặc key tăng key_version và xóa kết quả kiểm tra cũ, không để kết quả đang bay xác nhận endpoint/key mới.
- Base URL mặc định phải là HTTPS công khai, không userinfo/query/fragment; kiểm tra DNS/IP khi lưu và trước mỗi lần gọi, chặn localhost/private/link-local/metadata/multicast. HTTP client không theo redirect. Môi trường kiểm thử/mạng riêng do người vận hành tin cậy có thể đặt thuộc tính máy chủ `app.ai.allow-private-custom-endpoints=true`; mặc định false, không có nút bật từ trình duyệt.
- V120 chỉ thêm cột metadata, mở ràng buộc định danh và index tên riêng, không sửa V117–V119 hoặc backfill dữ liệu giả. Phải khởi động backend mới để Flyway áp dụng trước khi dùng frontend mới. Sau khi tạo ID tùy chỉnh, không hạ về binary chỉ hỗ trợ enum cũ; phục hồi bằng bản mới và tắt/đổi các route tùy chỉnh nếu cần.

Mã chính: `AiProvider`, `AiSettingsService`, `AiSettingsRepository`, `AiSettingsController`, `AdditionalAiModelClients`, `CustomAiEndpoint`. Kiểm thử HTTP thật qua loopback + PostgreSQL Testcontainers gồm hai endpoint/credential độc lập, chuyển dự phòng, mã hóa, quyền, conflict, metadata, audit, endpoint/key invalidation; unit check chặn URL nội bộ và redirect không mang credential sang đích khác. Giao diện giữ thông tin trên thẻ gọn và có form thêm/sửa, không giới hạn chỉ chọn năm adapter có sẵn.

Kiểm chứng ngày 03/12/2026: nhóm AI có 35 tests, 0 failures/errors/skips (`D:/KLTN/artifacts/ai-custom-focused-final.log`). PostgreSQL đã chạy đủ V001–V120. Frontend workspace typecheck/build và browser QA trên 1920×1080, 1366×768, 1024×768, 390×844 đã qua; fixture tách biệt, không dùng credential thật hoặc sửa dữ liệu đang dùng. Ảnh tại `D:/KLTN/artifacts/ai-custom`; browser QA kiểm tra cả sửa endpoint không gửi lại key cũ, lỗi 409 giữ input, chuyển tab giữ draft, route chọn provider tùy chỉnh, các luồng credential/probe/trial/audit/role hiện có. Backend đang phục vụ local chưa được restart, V120 chưa áp dụng lên database đang dùng.

`mvn verify` hoàn tất với 436 tests, 1 failure + 3 errors, 4 skipped; toàn bộ bốn lỗi thuộc `ZoomSyncIntegrationTests`, cùng nhóm đã tái hiện trước tác vụ này. Nhóm AI và kiểm tra Modularity qua trong full run. Không sửa/bỏ qua kiểm thử Zoom và không ghi nhận toàn backend xanh. Log: `D:/KLTN/artifacts/ai-custom-verify.log`. Frontend `pnpm typecheck`/`pnpm build` đều exit 0; browser script exit 0. Không commit, push hoặc triển khai lên production trong lượt này.

## 8. Nguồn tham khảo thiết kế/giao thức

[Dify Model Providers](https://docs.dify.ai/en/cloud/use-dify/workspace/model-providers) cho tổ chức provider/credentials; [LiteLLM reliability](https://docs.litellm.ai/docs/router/learn/reliability) cho phân biệt retry/fallback và nhóm lỗi; [Langfuse versions](https://langfuse.com/docs/prompt-management/get-started) cho cách đọc phiên bản, không triển khai quản lý prompt; [Gemini Models API](https://aistudio.google.com/api-reference/models) cho danh mục model. Áp dụng chọn lọc và giữ DESIGN.md của dự án.
