# Adaptive Learning trong repo chính

Mã nguồn mới đã được ghép từ worktree adaptive/phase3-4a-review vào repo chính, không merge/reset/stash cả working tree và không thay đổi HEAD/index. Các thay đổi Tutor/AI, Zoom, flashcard và những phần khác đang có được giữ lại. Bản sao trước ghép và manifest kiểm tra nằm tại D:/KLTN/backups/adaptive-main-integration-20261217.

## Chạy hai web như bình thường

Từ D:/KLTN/the-ielts-spells-frontend:

```powershell
pnpm dev:main
pnpm dev:management
```

Main Web: http://localhost:3000/student/journey?view=today
Management: http://localhost:5174/adaptive-learning/overview

Ba view Main: Hôm nay, Luyện tập, Tiến bộ. Năm khu vực Management: Tổng quan lớp, Học viên, Mô hình kiến thức, Đề xuất & bằng chứng, Nâng cao. Lộ trình Reading có trên báo cáo test đầu vào, với nút bắt đầu/tiếp tục bài đầu tiên. Các route cũ vẫn chuyển hướng.

## Backend và database

Giữ backend http://localhost:8081 cùng cấu hình từ xa hiện có theo lựa chọn của chủ hệ thống; không sửa .env, Supabase/Auth hoặc đổi sang QA. Không tự restart backend hay chạy Flyway vào database từ xa. Mã nguồn backend tương ứng đã ghép tại D:/KLTN/the-ielts-spells-backend; backend đang chạy có thể vẫn là phiên bản đã nạp trước đó.

Nếu xuất hiện lỗi API mới hoặc thiếu bảng/policy, cần triển khai backend/migration theo quy trình được chủ hệ thống duyệt. V142 AI/Spellie giữ nguyên; projection/fallback Adaptive nằm ở V152 mới. Xem migration-release-proposal.md. Không khôi phục database QA worktree lên database đang dùng.

## Phạm vi giữ nguyên

Không chép QA token, tài khoản giả lập, env, cache build hoặc database sang cấu hình dùng thường. Giữ export hợp đồng AI/Spellie, ContextualTutor trong sổ lỗi sai, ai_official_placement_bindings và các guard tutorProposalId. Không thay code/cấu hình nghiệp vụ tài chính, không chạy giao dịch thử, không push/deploy.

Kết quả kiểm tra và những gì chưa kiểm chứng được ghi trong báo cáo integration-report.md ở thư mục backup. Việc source đã ghép không đồng nghĩa backend từ xa đã được nâng cấp.
