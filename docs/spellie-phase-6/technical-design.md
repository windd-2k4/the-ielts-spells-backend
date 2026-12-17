# Learning Tool Calling — khảo sát và thiết kế

Phạm vi development/test theo tài liệu Phase 6. Baseline mới gồm cả source chưa commit; không sửa tài chính, không dùng khóa thương mại, không triển khai production hoặc Phase 6.5/7. Các trạng thái kiểm chứng cuối sẽ nằm trong bàn giao và verification, không suy từ thiết kế này.

## Kết quả khảo sát và contract dự kiến

Conversation Engine/Hybrid resolver hiện hỗ trợ text SSE, consent/provider approval, reservation và usage nullable; transport chưa nhận native function calls. Mở rộng typed chat request/stream callbacks và orchestration trong generation worker, không tạo router/engine khác. Tool mode là opt-in, model phải có capability rõ ràng; ordinary chat và callers legacy giữ contract cũ.

Progress dùng `student_vocabulary` làm cả sổ từ và thẻ mới của SRS. `addCard` hiện UPSERT và có thể sửa từ trùng, nên không dùng trực tiếp cho thao tác AI không yêu cầu ghi đè. Bổ sung owner operation insert-if-absent, reuse normalization/topic validation/row mapper. Tạo flashcard là tạo thẻ có nghĩa để vào hàng đợi từ mới; không gọi review/rating hoặc ghi memory FSRS.

Testing có normalized group practice, persisted selections, timing và grading/event pipeline. `adaptive_recommendation_id` là FK thực, không được dùng proposal UUID giả. Mở rộng owner operation cho micro-practice do Tutor tạo với metadata proposal riêng; reuse nhóm câu/selection/duration/pipeline, không tạo ngân hàng câu hoặc thuật toán Adaptive mới. Mistake review tạo một lượt luyện nhóm chứa câu sai được phép xem; không sửa attempt gốc hoặc tự đánh dấu thành thạo. Phạm vi P0 practice là Reading.

P1 chỉ được bật sau khi xác nhận có owner operation phù hợp. Chưa có bằng chứng về durable study-plan model; không tạo lịch trung tâm hoặc placeholder save-plan. Các tool không có nghiệp vụ sẽ được ghi UNSUPPORTED/PARTIALLY_SUPPORTED và không có nút thực thi giả.

## Luồng và các ràng buộc

Registry version 1 chứa tên/schema/authority/context/scope/read-write/confirmation/timeout/input-output/idempotency/enabled/capability. JSON arguments đóng, giới hạn kích thước, không URL/SQL/owner/credential do model điều khiển. Native function metadata mới được dispatch; text/Markdown JSON không thực thi. Tool results là untrusted data, không ghép vào system instruction.

Tối đa 3 inference, 6 tool calls, 2 write proposals và 60 giây cho một generation; không retry tự trị. Mỗi inference dùng resolver/reservation/reconciliation có sẵn, pin source/provider/model/credential version giữa các vòng. Read output và definitions được tính vào budget; giữ cap context 14 KB, request budget hiện có. Internal read/confirm không tính là provider call; confirm không gọi LLM thêm.

Read tools reuse Context/Reporting/Adaptive/Progress/Testing facades, nguồn bounded và có provenance. Các nguồn dùng thêm trong tool loop phải được reauthorize khi stream/history/replay/regenerate; không lấy history để vượt nguồn DENIED. Adaptive dùng scalar revision, không dựng graph mỗi delta. CURRENT/STALE/DENIED giữ ý nghĩa cũ.

Write call chỉ tạo proposal: owner/conversation/generation/tool/schema/canonical arguments/source revisions/preview/expiry. Preview hiển thị dữ liệu sẽ lưu, source AI hay dữ liệu có sẵn, số câu thực tế và giới hạn nhóm. Chỉnh sửa tạo proposal mới, vô hiệu xác nhận cũ. Confirmation lấy JWT subject và kiểm tra lại policy/nguồn/resource/canonical digest; không nhận xác nhận từ LLM.

Claim xác nhận được persist để trạng thái EXECUTING có thể khôi phục. Owner write và SUCCEEDED/result receipt cùng transaction, row lock/token và confirmation key chống lặp. Lỗi rollback dữ liệu owner rồi ghi FAILED riêng, không nuốt rollback-only. Claim quá hạn khi không chứng minh commit sẽ chuyển REQUIRES_RECONCILIATION, không tự chạy lại. Không tuyên bố exactly-once toàn hệ thống.

SSE replay/history chỉ đọc trạng thái; regenerate không dispatch write tools của phản hồi cũ. Stop streaming không rollback tài nguyên đã commit. Xóa hội thoại không xóa từ/thẻ/bài luyện; normalized action/audit records giữ liên kết nullable khi nguồn chat bị xóa.

## Kiểm chứng

PostgreSQL Testcontainers phi tài chính, provider native SSE giả lập có ghi rõ, owner services thật; assertions dữ liệu trước/sau write, double/concurrent confirmation, rollback/lost response/restart, source change, expiry/cancel/edit, quota/consent/approval, injection và ordinary chat regression. Không tăng deadline hoặc bỏ assertion để che lỗi. Chạy từng JVM/build/browser theo thứ tự để giảm tranh chấp RAM đã gặp ở Phase 5.

GoalGapBrowserTests là source ngoài phạm vi đang có constructor mismatch; giữ bằng chứng và không dùng exclusion để tuyên bố toàn bộ test compilation thành công. Nếu không thể chạy toàn bộ checkout, ghi rõ command/scope/failure; không sửa thay đổi đồng thời của người dùng.

Rollback giữ bảng/receipt và compatibility cho references/action metadata mới; không null digest/xóa lịch sử để né authorization. Chưa có production rollback rehearsal hoặc commercial/human model evaluation.
