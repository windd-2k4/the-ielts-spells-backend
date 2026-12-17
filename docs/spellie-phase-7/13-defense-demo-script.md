# Kịch bản bảo vệ — môi trường QA

## Chuẩn bị

Chỉ dùng rc6 và artifact/hash khớp `02-release-baseline.json`; database disposable hoặc bản demo đã được phép, học viên tổng hợp và provider cục bộ. Thông báo ngay: provider dùng để kiểm thử phần mềm, không đánh giá chất lượng IELTS thương mại. Không nhập key thật, không thực hiện thanh toán, không demo production. Kiểm tra trước các workflow có trạng thái PASSED trong `04-functional-e2e-tests.md`; phần chưa chạy trình bày bằng giới hạn, không biểu diễn là đã kiểm chứng.

## Trình tự 12–15 phút

1. (1 phút) Giới thiệu bài toán và ba mức readiness. Trình bày sơ đồ owner API → resolver → provider; policy ở backend.
2. (2 phút) Mở Settings với học viên tổng hợp, hiển thị masked connection và consent/source/model. Gửi request; xem actual source/usage. Tắt key và chứng minh request tiếp theo bị chặn, không fallback sang nguồn khác.
3. (2 phút) Tạo conversation, stream, hỏi tiếp, stop rồi refresh; mở lịch sử/replay. Chỉ ra partial/status khác COMPLETED. Regenerate là generation mới.
4. (2 phút) Mở kết quả Reading đã công bố, Ask Spellie câu sai, xem reference và điều hướng nguồn. Nêu nguồn bị ẩn/đang thi sẽ bị từ chối; fixture trả lời không chứng minh lập luận chuyên môn.
5. (2 phút) Mở phân tích và KC/recommendation, đối chiếu số liệu nguồn. Giải thích “thiếu dữ liệu” khác “năng lực thấp”. AI không tự đổi mastery/priority.
6. (3 phút) Đề xuất lưu từ: preview → chỉnh sửa → hủy (không write) → preview mới → xác nhận. Mở Notebook/Flashcard, refresh/retry receipt; tạo Reading practice và submit câu trả lời của người dùng. Chỉ ra duplicate confirmation không tạo hai tài nguyên.
7. (1 phút) Management: policy/rollout/usage metadata và official System-only; không hiển thị key hoặc nội dung riêng của học viên. Nếu chưa có UI tương ứng đã kiểm chứng, dùng integration evidence thay cho tuyên bố demo UI.
8. (2 phút) Mở báo cáo Maven, performance và actual JVM recovery. Tách executed với skipped, software correctness với AI quality. Kết thúc bằng giới hạn và các gate production chưa đạt.

## Câu hỏi phản biện

| Câu hỏi | Câu trả lời có thể kiểm chứng |
|---|---|
| Vì sao không đưa key lên client? | Backend mã hóa lưu trữ và dùng owner-bound resolver; response metadata không trả clear key. Xem security tests. |
| Có thể lách official bằng mode từ client? | Server-owned origin/binding quyết định; integration kiểm tra forged mode và bỏ display link. |
| Có chắc AI giải thích đúng? | Chưa có đánh giá commercial/chuyên gia; dataset/rubric chuẩn bị sẵn, không có quality rate. |
| AI có tự ghi điểm hoặc đổi mastery? | Không; tool allowlist và owner confirmation, thuật toán/điểm hiện hữu giữ quyền quyết định. |
| Mạng đứt sau confirm có tạo trùng? | Durable receipt/idempotency và transaction owner được kiểm tra; recovery actual child-JVM giữ một tài nguyên. Unknown write kill tại commit chưa chạy. |
| Chịu được bao nhiêu người dùng thật? | Chỉ có tải loopback ngắn 1/10/25 VU với dữ liệu nhỏ, không suy ra capacity production. |
| 11/13 nghĩa là gì? | 11 execution sites tích hợp Hybrid; hai public legacy mặc định tắt, không được cộng thành “100% quota”. |

## Phương án dự phòng

Nếu dịch vụ demo không khởi động, trình bày ảnh/log của đúng hash với nhãn “minh chứng phiên chạy đã lưu”. Không đổi sang mock business API để báo thành công, không dùng key thương mại để cứu demo và không sửa timestamp/migrations trong lúc trình bày. Người quản lý dự án quyết định nghiệm thu; hồ sơ này không tự cấp quyền deploy.
