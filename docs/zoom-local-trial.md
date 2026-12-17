# Chạy thử Zoom trên máy này

Môi trường thử riêng đã được dựng ngày 17/12/2026. Không cần AWS để thực hiện buổi thử.

## Truy cập

- Quản trị: http://127.0.0.1:5186/settings/zoom
- Backend: http://127.0.0.1:8096/actuator/health
- Tài khoản thử và mật khẩu: `D:\KLTN\.qa\zoom-local-20261217\LOCAL_LOGIN.txt`.
- Lớp thử: **Zoom - Local Trial**, mã **ZOOM-LOCAL-TRIAL**. Có ba học viên mẫu: `ZOOM001`, `ZOOM002`, `ZOOM003`.
- URL webhook hiện tại nằm trong `D:\KLTN\.qa\zoom-local-20261217\tunnel.json`.

Đăng nhập bằng tài khoản local ở file trên, sau đó mở lại link cấu hình Zoom. Tài khoản này chỉ hoạt động trên môi trường thử này. Những màn hình ngoài khóa học/điểm danh/cấu hình Zoom không thuộc phạm vi buổi thử.

Database `zoom_local` chạy trong container `ielts-zoom-local-20261217`, cổng loopback `55446`, volume riêng `ielts-zoom-local-20261217-data`. Flyway đã áp dụng V151; harness nonfinancial hiện có loại module và các migration tài chính. Kiểm tra thực tế xác nhận không có bảng tài chính. Chỉ hai worker Zoom được chạy; các scheduler nghiệp vụ khác được tắt. Khóa mã hóa Zoom local được giữ qua các lần khởi động lại.

## Kết nối tài khoản Zoom

1. Mở [Zoom App Marketplace](https://marketplace.zoom.us/), vào **Developers → Created apps → Build an app** và tạo **Server-to-Server OAuth app** riêng cho local, ví dụ **The IELTS Spells Local Test**. Dùng tài khoản có quyền quản lý app. App riêng giúp buổi thử không chuyển webhook của app đang dùng trên máy chủ sang local. [Hướng dẫn chính thức](https://developers.zoom.us/docs/internal-apps/create/).
2. Trong **App credentials**, lấy **Account ID**, **Client ID**, **Client Secret**. Trong **Feature**, lấy **Secret Token** dùng ký webhook.
3. Trên trang cấu hình Zoom local, bật tích hợp và nhập ba giá trị trên, **Webhook Secret Token**, cùng email hoặc ID tài khoản Zoom sẽ chủ trì. Chọn **Sự kiện vào/ra · không cần ghi hình**, rồi **Lưu kết nối**. Nhập trực tiếp trên giao diện; không gửi các secret vào chat.
4. Trở lại app Zoom, bật **Event Subscriptions**, thêm subscription với **Event notification endpoint URL** là `webhookUrl` trong file `tunnel.json`. Bấm **Validate**. Cần lưu cấu hình local trước bước này để backend có đúng secret xác minh yêu cầu.
5. Chọn bốn event: `meeting.started`, `meeting.ended`, `meeting.participant_joined`, `meeting.participant_left`. [Tài liệu webhook](https://developers.zoom.us/docs/api/meetings/events/).
6. Thêm các granular scope dưới đây trong **Scopes**, hoàn tất thông tin bắt buộc và **Activate** app:

   ```text
   user:read:user:admin
   meeting:write:meeting:admin
   meeting:read:meeting:admin
   meeting:read:participant:admin
   ```

7. Quay lại local và bấm **Kiểm tra kết nối đã lưu**. Kết quả thành công xác nhận OAuth và tài khoản chủ trì; buổi họp thật bên dưới mới kiểm tra đầy đủ tạo phòng, webhook và điểm danh. Chế độ này không cần bật Cloud Recording hoặc lưu chat.

Nếu Validate thất bại, kiểm tra backend và tunnel còn chạy, tích hợp local đã bật và **Secret Token** đúng với app test. Trước khi lưu app, webhook local trả 503 là bình thường; sau khi có cấu hình, yêu cầu không có chữ ký hợp lệ bị từ chối. Mở URL webhook bằng trình duyệt có thể trả 404 vì relay chỉ nhận POST đúng đường dẫn này.

## Thử một buổi thật

1. Mở **Khóa học → Zoom - Local Trial → Thời khóa biểu**, sửa buổi 1 thành thời gian gần hiện tại, kéo dài 5–10 phút. Lưu lịch trước khi tạo phòng.
2. Môi trường thử đã đặt ngưỡng chuyên cần **75%**, cho muộn **2 phút**, cho về sớm **2 phút**. Đây là giá trị phục vụ buổi thử, không phải cấu hình áp dụng cho lớp đang vận hành. Có thể sửa ở **Điểm danh → Đồng bộ & đối chiếu Zoom → Quy tắc của khóa**.
3. Trong buổi học, bấm **Tạo phòng cho buổi học**, rồi **Bắt đầu lớp**. Zoom desktop mở với quyền chủ trì của tài khoản đã cấu hình.
4. Dùng điện thoại hoặc trình duyệt khác tham gia bằng **link Zoom của phòng vừa tạo**. Đặt tên người tham gia là **ZOOM001** để thử khớp theo mã học viên. Host nên giữ tên giáo viên riêng.
5. Để người tham gia ở trong phòng đủ thời lượng theo lịch, rồi host chọn **End meeting for all**. Giữ các chương trình local và tunnel đang chạy.
6. Chờ khoảng **60–90 giây**, mở **Điểm danh → Đồng bộ & đối chiếu Zoom**. Kiểm tra job, thời lượng và bản nháp của ZOOM001. Không có chat vẫn xử lý điểm danh. Những học viên mẫu chưa xác định được sẽ giữ trạng thái Chưa đánh dấu; không tự suy ra vắng chỉ vì thiếu tên.
7. Để thử đối chiếu thủ công, có thể cho một người khác vào bằng tên **Minh An iPhone**. Giao diện sẽ giữ tên chưa khớp để bạn chọn **Trần Minh An · ZOOM002**, kiểm tra trạng thái rồi nhập nháp. Giáo viên kiểm tra và khóa bảng bằng luồng hiện có.

Nếu cửa sổ Zoom không mở, cho phép popup trên địa chỉ local rồi bấm Bắt đầu lớp lần nữa. Nếu Zoom báo thiếu quyền, bổ sung scope tương ứng trên app test và kiểm tra lại sau khi lưu/activate. Nếu không có job sau khi kết thúc, kiểm tra event subscriptions, tài khoản host thuộc đúng account/app và URL tunnel hiện tại.

## Bật lại hoặc dừng

Chạy bằng PowerShell:

```powershell
& 'D:\KLTN\the-ielts-spells-backend\scripts\zoom-local\Start-ZoomLocal.ps1'
& 'D:\KLTN\the-ielts-spells-backend\scripts\zoom-local\Start-ZoomTunnel.ps1'
```

Backend thường cần khoảng một phút để sẵn sàng. Chỉ bắt đầu buổi thử khi health trả UP và `backend-ready.json` được cập nhật trong thư mục runtime. Ngrok hiện đã có sẵn trên máy; launcher dùng cấu hình ngrok đã cài và không in token. Nếu URL tunnel đổi sau khi mở lại, cập nhật URL trong app Zoom và Validate lại.

Chỉ cổng relay `8097` được đưa qua tunnel. Relay chuyển tiếp đúng **POST `/api/v1/webhooks/zoom`**; quản trị, đăng nhập, health và các API khác không được chuyển tiếp. Frontend, backend và database đều chỉ lắng nghe trên `127.0.0.1`.

```powershell
& 'D:\KLTN\the-ielts-spells-backend\scripts\zoom-local\Stop-ZoomLocal.ps1'
```

Lệnh dừng kiểm tra PID/thời điểm tạo và chỉ dừng các tiến trình của lần thử này, cùng container có nhãn riêng. Database volume, cấu hình Zoom và khóa mã hóa được giữ lại. Không xóa thư mục `.qa/zoom-local-20261217` nếu còn muốn dùng lại cấu hình đã lưu.

Kiểm tra nhanh:

```powershell
python 'D:\KLTN\the-ielts-spells-backend\scripts\zoom-local\verify_local.py'
```

Đã kiểm tra HTTP thực, JWT sai chữ ký bị từ chối, đăng nhập từ trình duyệt thực, cấu hình Zoom, lớp/ba học viên mẫu, V151 và chặn các đường dẫn ngoài webhook qua tunnel. Chưa có buổi Zoom thật cho đến khi bạn kết nối app và bắt đầu họp. Ảnh kiểm tra và báo cáo nằm trong thư mục runtime; các file cấu hình/khóa/mật khẩu ở đó chỉ dành cho máy này.
