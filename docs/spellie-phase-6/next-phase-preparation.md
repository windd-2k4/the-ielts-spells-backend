# Chuẩn bị Phase 6.5 — chỉ tài liệu

Không triển khai các hạng mục dưới đây trong nhiệm vụ hiện tại. Bật provider thương mại, chạy đánh giá có phí và triển khai production cần phạm vi/ủy quyền riêng.

1. Giải quyết constructor mismatch của helper GoalGapBrowserTests trong phần việc đang sở hữu helper; sau đó chạy whole-checkout verify không source selection. Giữ log lỗi hiện tại để phân biệt lỗi cũ với thay đổi Tool Calling.
2. Chốt snapshot CI theo commit/hash, serialize PostgreSQL/build/browser trên máy hạn chế bộ nhớ. Lưu source manifest theo từng lượt thay vì cộng các lần chạy thành số ca duy nhất giả. Tách functional deadlines khỏi benchmark latency.
3. Đánh giá model thật bằng dataset đã có kỳ vọng: chọn tool hay trả lời thường, arguments đúng scope, xin thông tin khi thiếu, diễn giải thiếu dữ liệu, nguồn/mức chắc chắn và không tự báo thành công. Ghi actual model/version/route/source và usage thật; không biến fake provider thành điểm chất lượng ngôn ngữ tự nhiên.
4. Reviewer chuyên môn xem tính chính xác nội dung, phân biệt target/mastery/band, dẫn chứng, giới hạn của lời giải và tính phù hợp của gợi ý. Báo riêng kết quả con người và assertions phần mềm; không suy hiệu quả học tập từ số test pass.
5. Audit P1 riêng: bookmark tránh overwrite review; vocabulary-review cần định nghĩa resource hay chỉ điều hướng queue; Speaking adapter cần proposal identity và session lifecycle; study-plan cần owner model trước khi gọi save. Không tạo một subsystem lịch học để hợp thức hóa một button.
6. Diễn tập crash/process restart thật ở transaction boundaries, operational reconciliation, retention của action/audit và giới hạn storage JSON sát ngưỡng. Hiện có transaction rollback, retry receipt và mô phỏng expired claim; chưa phải chứng nhận crash recovery production.
7. Chuẩn bị rollback artifact tương thích context/freshness và tutor micro-attempt filters. Không dùng binary cũ chưa hiểu dữ liệu mới, không drop migration hoặc xóa/null history để làm rollback có vẻ thành công.
8. Đo chi phí live source checks với notebook/provenance lớn, đặc biệt aggregate hash và owner projections. Hàng đợi từ đến hạn là snapshot tại `checkedAt`; chưa đo một SLA freshness theo giây. Giữ giới hạn 14,000 bytes và phân biệt lỗi quá budget với nguồn rỗng/mất quyền.

Báo cáo Final và các phần khóa luận chính thức không được cập nhật trong bước chuẩn bị này. Tài liệu học thuật riêng hiện tại chỉ mô tả chức năng đã hiện thực cùng giới hạn bằng chứng.
