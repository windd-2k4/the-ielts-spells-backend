# Spellie AI Tutor & Hybrid AI Access — Phase 0

Ngày khảo sát: 15/12/2026, Asia/Saigon. Hệ thống: **Smart IELTS**. Đơn vị thí điểm: **The IELTS Spells**.

TARGET_PHASE = 0. Đây là khảo sát và thiết kế đề xuất, không phải xác nhận đã triển khai Tutor/BYOK. Không thay mã nghiệp vụ, cấu hình chạy, migration, dữ liệu, tài chính hoặc báo cáo khóa luận. Không tự chuyển Phase 1.

## Hồ sơ bàn giao

- [Khảo sát và thiết kế kỹ thuật](technical-design.md): inventory, data flow, reuse matrix, gaps, kiến trúc, database/API/UI plan, threat model, roadmap, acceptance và risk register.
- [Báo cáo bàn giao A–K](handover.md): thay đổi thực tế, kết quả xác minh, giới hạn và điều kiện Phase sau.
- [Baseline máy đọc được](baseline.json): commit, nhánh, trạng thái worktree và SHA-256 của tệp nguồn tại lúc khảo sát. Không chứa giá trị bí mật.
- [Kết quả kiểm tra hồ sơ](verification.json): kiểm tra liên kết, cấu trúc bàn giao và tính nguyên vẹn nguồn so với baseline.

**Lưu ý baseline:** lần xác minh phát hiện hash của một số tệp backend/frontend đổi trong thời gian khảo sát. Các thao tác ghi của lượt Phase 0 chỉ nằm trong thư mục hồ sơ này. Giữ kết quả FAIL về hash để thể hiện source drift; không tự cập nhật baseline để che chênh lệch, không hoàn nguyên các tệp bên ngoài. Cần đối chiếu lại Adaptive Learning trước tích hợp.

## Cách đọc trạng thái

| Trạng thái | Ý nghĩa |
| --- | --- |
| EXISTS | Tìm thấy đường đi/mã nguồn cụ thể trong checkout; không tự đồng nghĩa đã chạy thành công |
| PARTIALLY_IMPLEMENTED | Có thành phần, còn thiếu yêu cầu sản phẩm hoặc tích hợp |
| MISSING | Không tìm thấy hiện thực trong phạm vi các thư mục đã tìm; cần khảo sát lại khi checkout thay đổi |
| REQUIRES_VERIFICATION | Không thể kết luận từ nguồn, cần runtime, dữ liệu, quyền nhà cung cấp hoặc kiểm tra chuyên môn |

Tất cả trạng thái tính năng trong thiết kế là **static source audit**, trừ khi ghi rõ kết quả thực thi. Baseline bao gồm thay đổi chưa commit của người dùng; không coi commit HEAD là đại diện đầy đủ cho khảo sát.

Đọc lại AGENTS.md và git status trước Phase 1; đặc biệt các tệp Adaptive Learning, placement, contracts đang thay đổi. Đối chiếu hash và điều chỉnh thiết kế khi có thay đổi mới.
