# Zoom trên management local cổng 5174

Management `http://localhost:5174` dùng backend `http://localhost:8081/api/v1` và database Supabase đã có của backend. Đây là môi trường khác với bộ thử riêng cổng 5186/database `zoom_local`.

Đã tái sử dụng app **The IELTS Spells Local Test**, chế độ BASIC. Bản cấu hình mã hóa được chuyển vào `zoom_connection_settings` khi bảng chưa có cấu hình; khóa giải mã Zoom được lưu trong `.env.local` bị Git bỏ qua. Không tạo lại app, không đổi Client Secret, không đổi cấu hình tài chính. Giữ an toàn `ZOOM_SETTINGS_KEY`; không tự thay khóa khi database vẫn chứa bản cấu hình cũ.

## Bật lại sau khi khởi động máy

1. Chạy backend bằng cấu hình IDE hiện có, tại thư mục repository, cổng 8081. `.env.local` được Spring import; không cần nhập lại Zoom mỗi lần.
2. Chạy management cổng 5174 như thông thường.
3. Chạy tunnel riêng cho backend này:

```powershell
& 'D:\KLTN\the-ielts-spells-backend\scripts\zoom-local\Start-ZoomMainLocalWebhook.ps1'
```

Script chỉ bật relay loopback 8097 và ngrok, không bật bộ auth/database thử cũ. Chỉ POST đúng `/api/v1/webhooks/zoom` được chuyển tới backend 8081; quản trị, đăng nhập và các API khác không đi qua relay. URL hiện hành ở `.qa/zoom-main-local-5174/tunnel.json` bên ngoài repository backend. Nếu URL thay đổi, sửa Event notification endpoint URL của app test và Validate lại. Không chạy đồng thời tunnel của bộ thử 5186 vì cả hai dùng relay 8097.

Mở `/settings/zoom` và kiểm tra kết nối. Nút này chỉ xác nhận OAuth/host. Tạo phòng và một buổi thật mới kiểm tra đủ sự kiện và điểm danh. Dữ liệu điểm danh phát sinh trong môi trường này nằm trong database Supabase của backend hiện tại, không nằm trong `zoom_local`. Không dùng các lớp thật để thử tùy tiện.
