# Phase 6.5 — Existing AI Migration & Unified Hybrid AI Access

## A. Kết quả và phạm vi

Đã tích hợp các caller tự học có chủ sở hữu vào `AiCredentialResolver` và `AiProviderRouter` hiện có. Phạm vi mã nguồn là **11/13 điểm thực thi LLM phía server**, gồm 2 điểm đã tích hợp trước và 9 điểm bổ sung. Đây không phải tỷ lệ traffic production hoặc kết luận nghiệm thu. Các rollout mới mặc định tắt; không kích hoạt provider thương mại, chạy migration trên cơ sở dữ liệu vận hành hoặc triển khai production.

Hai điểm L10–L11 (từ điển/dịch công khai) giữ đường System cũ và được ghi nhận là khoảng trống quota/đồng ý dữ liệu cho khách. Không tạo tài khoản học viên giả để che khoảng trống này. Các dịch vụ STT/TTS, script xuất bản và browser/device speech được kiểm kê riêng.

## B. Thành phần tái sử dụng

Giữ resolver, router, adapter, task route, cấu hình AI, khóa mã hóa theo chủ sở hữu, chính sách nguồn, hạn mức và luồng Tutor hiện có. Không tạo inference engine thứ hai. Nghiệp vụ tiếp tục sở hữu prompt, bộ giải mã kết quả, rubric, hàng đợi, quyền xem và thao tác công bố.

Chi tiết: [Caller inventory](caller-inventory.md), [hợp đồng triển khai](implementation-contract.md).

## C. Thay đổi và bảo toàn nguồn

Bổ sung shared application port, lifecycle ghi nhận từng inference, provenance, consent theo loại dữ liệu/provider/model, rollout theo feature và pool System tùy chọn. Tích hợp Mentor, từ vựng riêng, Writing/Speaking, Examiner, Quick Speaking, import và admin probe/trial. Các chỉnh sửa fixture phục vụ biên dịch/hồi quy giữ lại assertion nghiệp vụ.

[Baseline](baseline.json) được chụp khi worktree đã có thay đổi. [Source preservation](source-preservation.json) so sánh SHA-256, phân biệt đường dẫn thuộc Phase 6.5 với thay đổi bên ngoài. Các sửa Flashcard/SRS, CourseProgress và stylesheet đồng thời của người dùng được giữ nguyên. Không quy toàn bộ Git diff cho Phase này. Không sửa luồng tài chính, hóa đơn, thanh toán, SePay hoặc báo cáo Final.

Hash xác nhận các tệp không đổi; với tệp được chỉnh sửa tiếp, hash chỉ xác định thay đổi cấp tệp và không tự chứng minh việc giữ từng hunk có sẵn. Việc rà soát nội dung trước khi sửa và các kiểm tra hồi quy bổ sung cho giới hạn đó.

Đối chiếu cuối không có tệp baseline bị mất; 88 tệp khớp nhóm đường dẫn billing/SePay/invoice/payment giữ nguyên hash, các bàn giao Phase 0–6 giữ nguyên. Các tệp `src/main/resources/db/seed/*nov1*.sql` và README seed được thay đổi/bổ sung đồng thời ngoài Phase 6.5, được ghi riêng và không được nhiệm vụ này thực thi. Artefact phản ánh trạng thái nguồn tại lần build được ghi nhận; không mặc định bao gồm mọi cập nhật bên ngoài phát sinh sau build.

## D. Cơ sở dữ liệu và tương thích

Thêm migration tiến V144–V150; giữ nguyên các migration cũ. Các bảng mới quản lý rollout, capability review, consent, nhóm business request, ngữ cảnh job đánh giá, provenance và pool System. Binding AI chính thức được lưu độc lập để gỡ liên kết hiển thị placement không làm bài thi chuyển sang Personal. Không backfill điểm hoặc đổi công thức chấm.

Migration được kiểm tra trên PostgreSQL dùng một lần của Testcontainers. Phục hồi bằng tắt rollout/capability và kiểm tra job còn chờ; không drop bảng, xóa usage/consent hoặc downgrade schema đã có dữ liệu. Chi tiết [database/API/rollback](architecture-and-api.md).

## E. Hợp đồng backend và phân quyền

JWT xác định chủ sở hữu; backend đọc origin/assignment/placement của attempt. Client không được chọn nguồn thực thi bằng mode hoặc owner tự gửi. Đánh giá chính thức, import và vận hành chỉ dùng System. Job chạy nền kiểm tra lại quyền, ngữ cảnh và phiên bản khóa trước mỗi lần gọi, đồng thời xác minh lại trước khi lưu.

Personal được ghim cho lần thực thi; lỗi 401/429/decoder không tự chuyển sang System. Mỗi retry thực tế có reservation và metadata riêng. Consent chat không cấp quyền essay/transcript/audio/image. Model/task/data chưa được review bị chặn trước network. Usage không rõ giữ null; không giả định bằng 0. Xem [ma trận bảo mật và coverage](coverage-and-security.md).

## F. Main Web, Management và Mobile

Main mở rộng AI Connections và hiển thị source/model/quota bên cạnh các hoạt động đã tích hợp. Consent dữ liệu tách biệt với chọn nguồn. Thông báo bài thi chính thức lấy phân loại từ endpoint của attempt có chủ sở hữu.

Management mở rộng panel AI hiện có: rollout, review capability, thống kê inference/lỗi/retry/unknown và cấu hình/phân bổ pool System. Không có Personal cho nghiệp vụ quản trị.

Mobile dùng cùng API tài khoản, hiển thị nguồn/model/hạn mức và provenance; liên kết tới Main không mang token trong URL. Không gọi provider hoặc lưu Personal Key trên thiết bị. Shell Flutter dành riêng cho kiểm thử không thuộc entry point ứng dụng thông thường.

## G. Kiểm chứng

Kết quả và câu lệnh cuối cùng được ghi trong [verification.json](verification.json), kèm log và [ảnh thực tế](screenshots/README.md). Provider kiểm thử là HTTP cục bộ, phục vụ xác minh phần mềm; không dùng để kết luận chất lượng IELTS hoặc SLA thương mại. Các lần chạy lỗi trước khi sửa fixture vẫn được lưu để truy vết.

Lượt `verify` toàn nguồn đã biên dịch 788 tệp sản xuất và 145 tệp kiểm thử, ghi nhận 1.351 test: 966 thực thi, 385 bỏ qua, 7 assertion lỗi trong fixture Learning Tools. Fixture này áp transport native và timeout 20 giây cho cả các test streaming kế thừa vốn yêu cầu transport thường và timeout 2 giây. Sau khi tách transport/budget theo test, chạy lại đầy đủ Learning Tools và streaming gốc đạt **104/104**, đồng thời đóng gói JAR thành công. Giữ nguyên assertion; các sửa Phase 6.5 ở backend sau lượt toàn nguồn chỉ nằm trong hai fixture kiểm thử. Thay đổi tài nguyên seed bên ngoài được phân biệt trong hồ sơ nguồn. Không tuyên bố một lượt toàn bộ suite xanh sau sửa fixture: lượt xác nhận sau sửa chọn hai lớp liên quan và vẫn biên dịch toàn bộ nguồn/test.

Lớp migration mới đạt 57/57; Hybrid Access cũ đạt 17/17 trong lượt toàn nguồn. Flutter analyze không có issue và toàn bộ Flutter unit/widget tests đạt 131/131, gồm ca provider chưa có metadata khi rollout tắt. Các lớp QA browser tương tác và smoke test thương mại mặc định bỏ qua trong lượt backend thông thường; QA giao diện của Phase 6.5 được chạy riêng với dữ liệu dùng một lần.

| Kiểm tra giao diện | Kết quả cuối | Bằng chứng |
|---|---|---|
| Typecheck workspace | Qua; chạy tuần tự, heap 1 GB | [Log](logs/frontend-typecheck-current.log) |
| Main production build | Qua | [Log](logs/main-build-current.log) |
| Management production build, gồm CSS bảng AI riêng | Qua | [Log](logs/management-build-ui-final.log) |
| Flutter analyze và unit/widget tests | 0 issue; 131/131 qua | [Analyze](logs/flutter-analyze-ui-final.log), [tests](logs/flutter-tests-ui-final.log) |
| Android APK debug, entry point ứng dụng thông thường | Build qua; cấu hình Android theo dõi không đổi | [Log](logs/flutter-apk-build.log), [hash/cấu hình](android-build-verification.json) |
| Browser Main / Management / Flutter | 4/4 qua, dữ liệu dùng chung qua Spring/PostgreSQL thật trong QA | [Log](logs/browser-playwright.log), [kết quả JSON](browser-results.json) |

Ảnh được xem lại sau chạy test; đã sửa nhãn provider rỗng ở Flutter và độ rộng bảng thống kê/nhãn rollout trong panel AI. Các thay đổi CSS được giới hạn trong component AI. Kết nối/auth shell của web dùng fixture; nội dung và thao tác AI dùng API thật của backend QA, không giả kết quả business ở frontend.

## H. Bảo mật và ranh giới

Không trả khóa giải mã cho client; provenance và thống kê không chứa nội dung bài làm hoặc khóa. Consent hết hạn, đổi khóa, thu hồi review hoặc đổi quyền sẽ chặn lần gọi tiếp theo. Input guard từ chối mẫu liên hệ/bí mật rõ ràng, không bảo đảm phát hiện toàn bộ PII và không viết lại bằng chứng chấm điểm.

Không dùng khóa học viên để cấp quota chung. Không thêm tool Tutor, P1 action, thuật toán Adaptive/FSRS, công thức điểm hay luồng tài chính. Không chạy giao dịch tài chính thật trong kiểm thử.

## I. Danh mục xem xét nghiệm thu

Inventory, feature policy, capability matrix, official boundary, quota/usage, API/DB, rollback và source preservation có trong các tài liệu liên kết. Cần đối chiếu kết quả toàn nguồn và giới hạn kiểm thử trong `verification.json`. Quyết định nghiệm thu thuộc người quản lý; tài liệu này không tự đánh dấu chấp thuận.

## J. Giới hạn còn lại

- L10–L11 cần thiết kế quota/đồng ý dữ liệu công khai trước khi được gọi là governed.
- STT/TTS, offline publishing và dịch vụ browser/device không nằm trong coverage quota LLM.
- Chưa xác minh chất lượng model thương mại, điều khoản lưu trữ/vùng dữ liệu, triển khai thật, tải/SLA, phục hồi khi kill/restart production hoặc thiết bị vật lý.
- Build Android giữ nguyên dependency hiện có; log còn cảnh báo phiên bản AGP/Kotlin và SDK XML của bộ công cụ. APK debug build qua, chưa cài/chạy trên thiết bị vật lý.
- Các flag/capability mới chưa được bật trong môi trường vận hành. Không suy diễn dữ liệu kiểm thử thành thống kê production.

## K. Chuẩn bị QA cuối

Đã tách [mô tả kỹ thuật học thuật](technical-report-academic.md) khỏi nhật ký bàn giao và báo cáo Final. Hồ sơ này cung cấp phạm vi, bằng chứng và các điểm cần kiểm tra cho giai đoạn QA cuối. Không tự chuyển Phase 7, mở rộng sản phẩm hoặc triển khai production.
