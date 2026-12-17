# Zoom: kết nối tập trung và điểm danh theo buổi

Đã có môi trường chạy thử riêng trên máy này: xem [hướng dẫn local, kết nối Zoom và tunnel](zoom-local-trial.md).

## Luồng sử dụng

1. Admin mở **Cấu hình → Kết nối Zoom** (`/settings/zoom`), nhập thông tin Server-to-Server OAuth và tài khoản chủ trì của trung tâm. Các giáo viên không phải nhập lại thông tin kết nối cho từng buổi.
2. Trong lịch học, mở một buổi đã lưu và bấm **Tạo phòng cho buổi học**. Phần **Điểm danh** cũng có cùng thao tác. Hệ thống lưu Meeting ID và join URL vào buổi học; yêu cầu lặp trả lại phòng đã gắn.
3. Giáo viên bấm **Bắt đầu lớp** để mở Zoom với liên kết chủ trì mới. Học viên tiếp tục dùng join URL của buổi học. Không nhúng Meeting SDK vào website trong phiên bản này.
4. Sau buổi học, hệ thống điền nháp các dòng khớp duy nhất. Giáo viên mở **Đồng bộ & đối chiếu Zoom** để chọn các tên chưa khớp. Tên gần giống chỉ là gợi ý, không tự gán.
5. Giáo viên kiểm tra và chốt theo luồng khóa bảng hiện có. Những học viên không xác định được hoặc thiếu bằng chứng tiếp tục ở trạng thái Chưa đánh dấu.

## Thiết lập một lần

- Áp dụng migration **V151** qua quy trình Flyway thông thường. Migration chỉ thêm dữ liệu Zoom; giữ nguyên khi rollback ứng dụng để không mất bằng chứng hoặc trạng thái yêu cầu tạo phòng.
- Đặt **ZOOM_SETTINGS_KEY** trên backend: chuỗi ngẫu nhiên tối thiểu 32 ký tự. Lưu bản sao khóa trong hệ thống quản lý bí mật; đổi hoặc mất khóa sẽ làm cấu hình đã mã hóa không đọc được. Khóa này độc lập với các tích hợp khác.
- Thông tin lưu từ giao diện được mã hóa AES-GCM trong `zoom_connection_settings`; secret trống khi cập nhật giữ giá trị hiện tại. API không trả lại secret. Không lưu token OAuth hoặc host start URL trong database.
- Nếu chưa lưu cấu hình trên giao diện, các biến backend hiện có `ZOOM_ENABLED`, `ZOOM_MODE`, `ZOOM_ACCOUNT_ID`, `ZOOM_CLIENT_ID`, `ZOOM_CLIENT_SECRET`, `ZOOM_WEBHOOK_SECRET` vẫn có hiệu lực. Bổ sung **ZOOM_HOST_ID** (email hoặc ID chủ trì). Bản lưu trong database được ưu tiên khi có.
- Tạo và kích hoạt Server-to-Server OAuth app trên tài khoản Zoom của trung tâm. Tài khoản chủ trì phải thuộc tài khoản được ứng dụng quản lý. Phiên bản này dùng một host tập trung; chưa có OAuth riêng cho các tài khoản giáo viên độc lập. Khả năng tổ chức lớp đồng thời và quyền báo cáo phụ thuộc tài khoản/gói Zoom thực tế.

Quyền cần kiểm tra trên ứng dụng Zoom:

| Chức năng | Granular scope |
| --- | --- |
| Kiểm tra tài khoản chủ trì | `user:read:user:admin` |
| Tạo phòng | `meeting:write:meeting:admin` |
| Đọc phòng / liên kết chủ trì | `meeting:read:meeting:admin` |
| Sự kiện người tham gia | `meeting:read:participant:admin` |
| Báo cáo người tham gia sau buổi (CLOUD) | `meeting:read:list_past_participants:admin` |
| Chat Cloud tùy chọn | `cloud_recording:read:list_recording_files:admin`, `cloud_recording:read:recording:admin` |

Event Subscriptions trỏ tới `https://<backend-domain>/api/v1/webhooks/zoom` và giữ nguyên raw body cùng các header chữ ký. Bật `meeting.started`, `meeting.ended`, `meeting.participant_joined`, `meeting.participant_left`; nếu sử dụng chat Cloud, thêm `recording.completed`.

Nút **Kiểm tra kết nối đã lưu** chỉ xác minh OAuth và đọc host, không xác nhận đủ quyền tạo phòng, đăng ký webhook hay dữ liệu buổi học. Cần thực hiện một buổi thử thực tế trước khi dùng rộng rãi.

Tài liệu chính thức: [Server-to-Server OAuth](https://developers.zoom.us/docs/internal-apps/create/), [Meeting APIs](https://developers.zoom.us/docs/api/meetings/), [Meeting events](https://developers.zoom.us/docs/api/meetings/events/), [lưu chat](https://support.zoom.com/hc/en/article?id=zm_kb&sysparm_article=KB0067312).

## Điểm danh độc lập với chat

- **BASIC**: ghép các sự kiện JOIN/LEAVE thành khoảng tham gia. Job chuyển READY sau `meeting.ended`; worker chờ ít nhất 60 giây để nhận các sự kiện đến muộn rồi điền nháp. Thiếu sự kiện hoặc thời lượng không rõ thì giữ để giáo viên kiểm tra, không suy đoán. Companion Python chỉ còn dùng cho chat tùy chọn.
- **CLOUD**: `meeting.ended` đã tạo job, không cần chờ `recording.completed`. Thiếu/không tải được chat không chặn báo cáo thời lượng. Báo cáo người tham gia chưa sẵn sàng vẫn được thử lại theo lịch hiện có. Sự kiện bản ghi đến sau có thể bổ sung bằng chứng; bản ghi gửi lặp không tạo thêm lượt bổ sung.
- Dữ liệu đến sau không ghi đè điểm danh đã sửa, các dòng đã nhập hoặc bảng đã khóa. Số tương tác mới được hiển thị trong bằng chứng để giáo viên kiểm tra/cập nhật; không tự cộng vào các dòng đã điền trước đó. Không có chat không đồng nghĩa 0 tương tác thực tế.
- API báo cáo có nhiều khách cùng tên nhưng không có email được giữ thành các dòng cần đối chiếu, không gộp thành một người. Các tên gần giống/không dấu chỉ được gợi ý trên giao diện. Không suy ra danh tính hoặc vắng mặt chỉ từ việc thiếu tên.
- Bản nhập tự động dùng dấu vết riêng, vì vậy giáo viên vẫn đối chiếu và nhập được các tên còn lại từ cùng bộ bằng chứng. Việc nhập thủ công tiếp tục kiểm tra fingerprint, chống lặp và bảo vệ dữ liệu đã có.

## Chống tạo trùng và khôi phục

Yêu cầu tạo phòng được ghi bền vững vào `zoom_session_rooms` trước khi gọi Zoom. Nếu timeout hoặc mất kết nối, trạng thái `NEEDS_REVIEW` giữ lại và hệ thống không tự POST tạo thêm phòng. Nếu mất kết nối trước khi lưu kết quả, trạng thái có thể còn `CREATING`; xử lý tương tự.

Quản trị kiểm tra danh sách phòng trên Zoom, tìm phòng có chủ đề/thời gian tương ứng rồi gắn Meeting ID và join URL vào đúng buổi học bằng luồng phòng có sẵn. Không xóa yêu cầu và thử tạo lại khi chưa xác định kết quả phía Zoom. Host start URL được lấy mới mỗi lần mở, chỉ trả cho nhân sự có quyền trên khóa và có `Cache-Control: no-store`.

## API

| Method | Đường dẫn tương đối `/api/v1` | Quyền / kết quả |
| --- | --- | --- |
| GET | `/admin/settings/zoom` | Admin; cấu hình công khai và cờ secret đã có |
| PUT | `/admin/settings/zoom` | Admin; `{enabled,mode,accountId,clientId,clientSecret,webhookSecret,hostId}`; mã hóa secret |
| POST | `/admin/settings/zoom/check` | Admin; 204 khi OAuth/host đọc được |
| POST | `/admin/courses/{courseId}/attendance/sessions/{sessionId}/zoom/room` | `attendance.mark` theo khóa; `{meetingId,joinUrl}` |
| POST | `/admin/courses/{courseId}/attendance/sessions/{sessionId}/zoom/start` | `attendance.mark` theo khóa; `{startUrl}`; không cache |

Status Zoom hiện có bổ sung `joinUrl`, `canCreateRoom`. Các endpoint link/preview/confirm/rules/nhập file cũ tiếp tục được sử dụng. CSV là đủ cho tự điền file; chat TXT tùy chọn. Không đổi enum wire values. Lỗi xác thực/phân quyền là 401/403; trạng thái xung đột là 409; thiếu cấu hình hoặc lỗi nghiệp vụ nhà cung cấp là 422 theo error envelope hiện có.

## Kiểm tra và giới hạn xác minh

Backend có test PostgreSQL qua `NonFinancialIntegrationApplication`: mã hóa cấu hình, Admin/forbidden, tạo một phòng khi yêu cầu lặp, timeout không tạo lại, điểm danh không chat, chat đến sau và bảo vệ điểm danh đã có. Zoom HTTP trong test được giả lập, không tạo phòng thật. Frontend có `playwright.zoom.config.ts` và `e2e/zoom-workflow.spec.ts`: lưu cấu hình không gửi lại secret, tạo phòng, gợi ý/đối chiếu tên, xác nhận nháp và ảnh 1366×768 / 390×844. Test trình duyệt dùng API fixtures, không thay thế kiểm thử Zoom thật.

Build/test backend chạy với Java 21 và đầu ra riêng `target-zoom-verification` để không ảnh hưởng IDE. Bộ test toàn repository hiện có lỗi biên dịch ở `Phase7QaServerTests.CONSENT_VERSION`; cấu hình xác minh tạm thời loại riêng file đó, không sửa test AI. `ModularityTests` ở lượt xác minh tách biệt cũng báo vòng phụ thuộc, có cả các lớp test trong đồ thị. Chưa xác nhận toàn bộ backend xanh; không sửa các module ngoài phạm vi Zoom để vượt kiểm tra này.

Kết quả kiểm tra ngày 17/12/2026:

| Kiểm tra | Kết quả |
| --- | --- |
| AttendanceImportIntegrationTests | 6 qua |
| ZoomBasicSyncIntegrationTests | 10 qua, gồm không chờ chat và không để job chờ đối chiếu chặn hàng đợi |
| ZoomFileParserTests | 3 qua |
| ZoomSyncIntegrationTests | 7 qua, gồm meeting.ended và nhập các tên còn lại sau tự điền |
| ZoomWorkflowIntegrationTests | 3 qua trên PostgreSQL, giả lập Zoom |
| ZoomApiClientTests | 5 qua |
| Frontend workspace `pnpm typecheck`, `pnpm build` | Qua |
| Playwright Zoom | 2 kịch bản desktop/mobile qua; API fixtures |

Lệnh backend đã chạy với POM xác minh tạm thời (chỉ đổi đầu ra và loại file AI lỗi biên dịch nêu trên): `mvn -f .zoom-verification-pom.xml -Dtest=ZoomWorkflowIntegrationTests,ZoomApiClientTests,ZoomBasicSyncIntegrationTests,ZoomSyncIntegrationTests,AttendanceImportIntegrationTests,ZoomFileParserTests verify`. Sau khi bổ sung bảo vệ hàng đợi và kiểm thử tên còn lại, chạy tiếp `mvn -f .zoom-verification-pom.xml -Dtest=ZoomBasicSyncIntegrationTests,ZoomSyncIntegrationTests,ZoomApiClientTests verify`.
