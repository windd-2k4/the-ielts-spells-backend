# Spellie AI Tutor — Phase 2

Người dùng cho phép chuyển Phase 2 trong development/test ngày 15/12/2026. Không có quyền triển khai production, bật approvals hoặc dùng key thương mại. Giữ mặc định OFF của migration V137.

Tài liệu: [thiết kế và hợp đồng](technical-design.md), [bàn giao A–K](handover.md), [baseline trước sửa](baseline.json), [kết quả kiểm thử](verification.json), [so sánh nguồn](source-preservation.json). Lượt cuối đạt 97/97 backend tests, 3/3 browser scenarios, typecheck và build; ảnh desktop/mobile/dark nằm trong bàn giao. Provider thương mại chưa được kiểm chứng.

Phạm vi: ordinary multi-turn chat, persistence, streaming/cancel/recovery/regenerate và Hybrid Access. Không gồm context bài thi, evidence, learning analytics, Adaptive integration, tool calling, attachments hoặc chuyển Mobile Mentor sang engine mới.
