# Spellie Learning Tool Calling

Phạm vi development/test theo tài liệu yêu cầu Phase 6. Không tự nghiệm thu thay người dùng, không bật provider thương mại, không triển khai production hoặc chuyển Phase 6.5/7. Không cập nhật báo cáo Final.

- [Bàn giao A–K](handover.md): trạng thái chức năng, kiểm thử thực chạy và các giới hạn.
- [Kiến trúc, registry inventory, capability matrix, owner mapping, sequence và API](architecture-and-contracts.md).
- [Khảo sát và thiết kế trước triển khai](technical-design.md).
- [Tài liệu kỹ thuật phục vụ khóa luận](learning-tool-calling-technical-report.md).
- [Baseline trước sửa](baseline.json), [đối chiếu bảo toàn source](source-preservation.json).
- [Bộ dữ liệu đánh giá có kỳ vọng, tách khỏi kết quả model thật](quality-evaluation-dataset.json).

Main có công tắc công cụ theo từng message; ordinary chat mặc định giữ tools=false. Bốn công cụ ghi P0 chỉ tạo preview trước. Backend kiểm tra xác nhận, nguồn và transaction trước khi gọi owner service. Tài nguyên được mở tại Sổ từ/hàng đợi thẻ hoặc Reading delivery hiện có.

GoalGapBrowserTests ngoài phạm vi vẫn có constructor mismatch. Lượt verify toàn source được giữ log lỗi, không dùng testExcludes để báo xanh. Kiểm chứng chọn source có danh sách dương và phạm vi riêng; không đại diện cho whole-checkout verify. Provider native trong QA là fake local; chưa có số đo chất lượng chọn công cụ của model thương mại.

Rollback về binary cũ chưa có context/freshness và tutor micro-practice filters không an toàn. Giữ migration và receipt, dùng artifact tương thích hoặc sửa tiến tiếp; không xóa dữ liệu để né kiểm tra.
