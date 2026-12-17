# Hợp đồng và vận hành Phase 1

## Phạm vi thực thi

Endpoint kiểm tra kết nối dùng nội dung tổng hợp cố định, feature `CONNECTION_TEST` do backend chọn, policy PERSONAL_ONLY và subject JWT. Đây là luồng AI thực tế của Phase 1: UI → Spring API → PostgreSQL/resolver → router cũ với credential scope → adapter → provider → usage/metadata. Trong QA, provider là HTTP server giả lập trên loopback; không phải kết quả model thương mại.

Tutor/mistake preferences được lưu cho tích hợp Phase 2/3 và UI thông báo chưa có tác dụng trên luồng học hiện tại. Các caller AI hiện hữu không chuyển sang BYOK. Official context không thể được client đổi thành tự học: không có endpoint nhận feature/owner/role/source để thực thi; internal feature enum là tham số server, không phải body thực thi. Các enum official luôn resolve SYSTEM. Trước khi migrate bài tập/placement ở tương lai phải lấy origin từ application API của module sở hữu, không gọi resolver bằng cờ client.

Resolver hiện tích hợp text CHAT cho connection check và nền tảng Tutor. Các nhóm Writing/Speaking/Examiner/dictionary giữ đường gọi hiện tại; chưa cấp BYOK cho media, custom endpoint hoặc các nhóm này. Không khẳng định token thống kê mới bao phủ tất cả các call site cũ.

## API hiện thực

Tất cả đường dẫn có prefix `/api/v1`, JSON, UUID và ISO-8601. Student cần authority `student`; subject là owner. Admin access cần authority `admin`. Không API nào trả ciphertext/clear key. Sai owner trả 404, role không đúng 403, validation 400, revision hoặc request ID trùng 409. Response errors giữ `ApiError` và được làm sạch riêng cho các controller mới. Không trả raw exception/provider body.

| Method | Path | Contract |
| --- | --- | --- |
| GET | `/student/ai/connections` | `StudentAccess`: config readiness/consent version, approved provider metadata, policies, own masked connections/preferences |
| PUT | `/student/ai/connections/{provider}` | `{apiKey,revision}` write-only; provider là builtin đã duyệt; create revision=0, success revision=1; replace phải khớp revision |
| PATCH | `/student/ai/connections/{id}` | `{enabled,revision}`; disable thu hồi preference liên quan; enable trở về UNTESTED |
| DELETE | `/student/ai/connections/{id}` | 204; xóa ciphertext và preference liên quan, không gọi provider |
| POST | `/student/ai/connections/{id}/rotate-encryption` | Mã hóa lại bằng active key ID của server; owner-only; không đổi API key tại provider |
| POST | `/student/ai/connections/{id}/test` | `{clientRequestId,model,consentVersion}`; synthetic inference, source PERSONAL, approved model; trả actual provider/model/source, checkedAt và nullable usage |
| GET/PUT | `/student/ai/preferences` | PUT `{feature,source,provider?,consentVersion?}`; official/test preference không sửa được; PERSONAL cần đúng consent version và connection enabled; SYSTEM thu hồi consent |
| GET | `/student/ai/usage` | Requests/token reservation/concurrency trong ngày UTC và group usage gần nhất; không provider balance |
| GET/PUT | `/admin/settings/ai/access` | Configuration + provider approvals + feature policies; PUT quota/kill switch có revision |
| PUT | `/admin/settings/ai/access/providers/{provider}` | `{enabled,minimumAge,models,termsUrl,dataPolicy,revision}`; enable cần HTTPS terms, data policy và model allowlist; audit actor/time |
| PUT | `/admin/settings/ai/access/policies/{feature}` | `{policy,enabled,dailyRequests,maxInputChars,maxOutputTokens,revision}`; chỉ Tutor/mistake có thể mở policy; official/nhóm chưa migrate khóa SYSTEM_ONLY; connection test khóa PERSONAL_ONLY |
| GET | `/admin/settings/ai/access/usage?days=7` | Group feature/provider/model/source, attempts, nullable token counts và unknownUsageAttempts; days 1–90 |
| GET | `/admin/settings/ai/access/personal-connection-statistics` | Aggregate provider/state/count/timestamps, không credential values |
| GET | `/admin/settings/ai/access/audit` | 100 metadata events gần nhất; không request/secret payload |

API admin AI cũ, Main/Mobile chat cũ và các evaluation contracts giữ nguyên. `AiGenerationResult` mở rộng usage nội bộ, vẫn có constructor ba tham số. `AiModelClient` mặc định từ chối explicit credentials; adapter phải opt in để tránh silently dùng System Key khi truyền Personal Key.

## Credentials và encryption rotation

Các biến môi trường server mới; không thêm vào `.env.example` đang có thay đổi của người dùng:

| Biến | Giá trị/ý nghĩa |
| --- | --- |
| `AI_PERSONAL_ACTIVE_KEY_ID` | ID active key, 1–64 ký tự chữ/số/underscore/hyphen |
| `AI_PERSONAL_ENCRYPTION_KEYS` | JSON map `{keyId: base64Encoded32ByteKey}` từ secret manager; không lưu map trong DB/Git/client |
| `AI_PERSONAL_REQUIRE_HTTPS` | Mặc định true; chỉ đặt false cho development/QA loopback. Profile prod/production luôn bắt buộc HTTPS |

Không dùng APP_ENCRYPTION_KEY hoặc khóa tài chính làm fallback cho BYOK. Cipher AES-256-GCM, random nonce 12 byte, AAD bind owner/connection/provider. Ciphertext và encryption key ID lưu riêng với master key. Không cache decrypted personal credentials; plaintext tồn tại trong String ngắn hạn khi gọi adapter, không có bảo đảm zeroization JVM memory. Request DTO và stored-credential record có toString redacted.

Rotation: cấp key ID mới vào secret manager, giữ key cũ, đổi active ID, restart theo quy trình vận hành; owner gọi rotate-encryption cho các connection cần đổi. Mỗi thao tác khóa owner và cập nhật ciphertext/key ID/version cùng transaction. Kiểm tra metadata và inference ở QA trước khi bỏ key cũ. Chưa có bulk rotation scheduler; không bỏ key cũ khi còn ciphertext tham chiếu. Backup có thể còn key ID/ciphertext cũ, cần retention/restore policy của vận hành.

HTTPS filter chỉ áp dụng student AI paths mới; không thay global proxy/security configuration. Reverse proxy production phải chuyển secure scheme qua cơ chế trusted forwarding của server; filter không tự tin header X-Forwarded-Proto do client gửi. Success và lỗi có Cache-Control no-store.

## Quota và fallback

Quota theo ngày UTC, per account/per feature, request concurrency, input chars và output tokens. Reservation dùng owner row `FOR UPDATE` trong transaction REQUIRES_NEW, có unique(owner,feature,clientRequestId); duplicate luôn 409 và không inference lần hai. Reservation hết 2 phút được đánh dấu EXPIRED khi có lần reserve tiếp theo, giải phóng concurrency; request đã dispatch có deadline tối đa 60 giây trong resolver.

Token reservation bảo thủ = (UTF-8 input bytes + maxOutputTokens) × 36, bao phủ tối đa một personal route và tám System routes, mỗi route tối đa bốn attempts. Reservation giữ đến hết ngày kể cả failed/unknown provider usage; không mô tả là actual token hay provider balance và không tự hoàn quota khi chưa biết provider có xử lý hay không. Actual usage từng attempt nullable và tách riêng, không biến unknown thành 0. Theo dõi retry latency/outcome/source/provider/model, không prompt hay provider body.

`officialReservedRequests`/`officialReservedTokens` giữ phần allowance còn lại cho official features của Hybrid Access. Self-study không tiêu thụ phần dành này; đây là phân bổ nội bộ, không bảo đảm provider quota và không áp dụng ngược vào caller cũ chưa migrate. Existing plan/weekly evaluation limits và tài chính không đổi.

Policy bốn nguồn: SYSTEM_ONLY/PERSONAL_ONLY không đổi source; preferred chỉ cho Personal candidate sau explicit Personal preference và consent đúng version/provider. Default preference SYSTEM. Disable/delete/replace connection thu hồi preference liên quan. Fallback cũng phải tôn trọng operating policy hiện có; forbidden access không được tiếp tục để tìm nguồn vượt policy. Scoped router circuit keys gồm credential opaque ID/version, không clear key; không dùng Personal failure để mở System hoặc người khác circuit. Retry có giới hạn và Retry-After nằm trong deadline; nếu chờ vượt deadline thì kết thúc lỗi, không gọi liên tục.

Provider 429 kết thúc yêu cầu, không chuyển source/model/credential để né giới hạn. Khi adapter nhận Retry-After hợp lệ, API lỗi bảo toàn giá trị đã giới hạn trong khoảng 0–3600 giây; các lỗi quota nội bộ không có thời gian chính xác dùng gợi ý thử lại 60 giây. Actual token fields là số liệu adapter đọc từ provider response, không phải tính phí hay đối soát hóa đơn tại provider.

## Migration, rollback và dữ liệu

V137 thêm 9 bảng backend-only: configuration, provider approvals, feature policies, personal connections, preferences, owner locks, usage requests/attempts, access audit. Có FK, owner/provider uniqueness, revision, policy constraints, request-id uniqueness và indexes theo truy vấn. RLS bật, revoke anon/authenticated theo convention hiện tại. Không sửa migration trước đó hay tạo bảng tài chính.

Rollback: tắt kill switch, giữ code cũ SYSTEM_ONLY và giữ bảng mới để bảo toàn dữ liệu; không drop/repair Flyway. Xóa connection thu hồi key khỏi app, không thu hồi key ở nhà cung cấp hoặc xóa tức thời khỏi backup. Việc retention/purge usage/audit lâu dài cần chính sách vận hành trước production; Phase 1 chưa thêm scheduled purge job.

## Gates trước bật production

Giao diện quản trị lưu sự rà soát của con người, không tự chứng nhận hợp đồng. Tất cả provider defaults off; không bật chỉ vì test/catalog thành công. Xác minh đúng agreement/account/tier/model/region, điều kiện tuổi và xử lý dữ liệu theo hồ sơ Phase 0. Điều kiện tuổi hiện dựa DOB trong student profile và active profile, không phải dịch vụ xác minh tuổi/định danh độc lập. Không mở BYOK khi tổ chức chưa xác định được điều kiện phù hợp cho học viên.

Eligibility có một truy vấn liên module read-only có chủ đích: chỉ đọc DOB từ student_profiles và active flag từ profiles để không gửi hồ sơ cá nhân đầy đủ qua tầng AI. Không import repository identity, không sao chép lifecycle/plan calculations. Đây là ngoại lệ truy vấn dữ liệu được ghi rõ trong thiết kế hiện thực; có thể chuyển sang public identity eligibility facade khi hợp đồng đó được thống nhất ở một nhiệm vụ sau.

Global feature kill switch/provider approval có hiệu lực cho request mới; disable/delete không cam kết hủy provider request đã bắt đầu. Cần secret manager/HTTPS/proxy, monitoring DB usage/audit, retention/backup/rotation rehearsal và phê duyệt vận hành. Không có deploy, live financial transaction hay inference bằng key thật trong lượt triển khai này.
