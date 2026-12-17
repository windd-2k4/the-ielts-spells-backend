# Tích hợp các chức năng AI hiện hữu vào cơ chế truy cập AI dùng chung của Smart IELTS

## Bối cảnh và phạm vi

Smart IELTS có nhiều hoạt động sử dụng AI với mục đích khác nhau: hội thoại hỗ trợ học tập, tra từ, đánh giá Writing và Speaking, câu hỏi tiếp nối trong phiên luyện nói, nhập đề và kiểm tra cấu hình nhà cung cấp. Các hoạt động này không có cùng yêu cầu về nguồn khóa, quyền gửi dữ liệu hoặc độ tin cậy của kết quả. Một giao diện luyện Writing có thể phục vụ bài tự học hoặc bài đánh giá chính thức; vì vậy ứng dụng phía người dùng không đủ để quyết định nguồn truy cập AI.

Thiết kế tích hợp dựa trên mô hình nguyên khối mô-đun hiện có. Mỗi phân hệ tiếp tục sở hữu nghiệp vụ, dữ liệu và quy tắc công bố kết quả. Hạ tầng AI chịu trách nhiệm kiểm tra quyền truy cập, chọn credential hợp lệ, kiểm soát hạn mức và ghi nhận thực thi. Tích hợp không bổ sung thuật toán chấm điểm IELTS, mô hình thanh toán hoặc bộ máy điều phối AI thứ hai.

## Khảo sát đường thực thi

Đơn vị khảo sát là vị trí có khả năng thực hiện inference, thay vì số lượng endpoint hay tên lớp có chứa từ AI. Các worker, nhánh retry, bộ giải mã đầu ra và adapter được truy vết về đường gọi thực tế. Khảo sát cũng tách lời gọi LLM khỏi nhận dạng giọng nói, tổng hợp tiếng nói, dịch vụ dịch và khả năng xử lý của thiết bị.

Inventory ghi nhận 13 vị trí LLM phía máy chủ, ba vị trí dịch/giọng nói dùng cấu hình dịch vụ riêng, hai vị trí dịch trong script biên soạn nội dung và 12 vị trí xử lý trên thiết bị hoặc trình duyệt. Trong nhóm LLM, 11 vị trí được nối vào resolver dùng chung, bao gồm hai vị trí đã có từ nền tảng Hybrid Access. Hai API từ điển và dịch công khai còn dùng System theo đường cũ; danh tính khách, consent và quota của chúng cần phạm vi quản trị riêng. Các số liệu này mô tả độ bao phủ source, không phải tỷ lệ lưu lượng production đã được kiểm soát.

Các nguồn nội dung tĩnh, truy vấn dữ liệu đã lưu, cache hit, câu hỏi Quick Speaking được biên soạn sẵn và bộ phân tách đề bằng quy tắc không được tính là inference LLM. Một worker retry tạo thêm một lần inference, nhưng không tạo thêm một vị trí trong inventory.

## Phân loại và xác định nguồn

Backend xác định ngữ cảnh từ chủ sở hữu bài làm, nguồn tạo attempt, assignment và liên kết đánh giá đầu vào. Tác vụ tự luyện có thể sử dụng khóa cá nhân khi chính sách cho phép. Bài được giao, đánh giá đầu vào, tác vụ nhập đề, kiểm tra cấu hình và yêu cầu chấm lại của nhân sự sử dụng System Key. Client không cung cấp một tham số có thể thay đổi nguồn đánh giá chính thức thành tự luyện.

Liên kết đầu vào của Writing và Speaking có một dấu lưu do backend quản lý. Dấu này tồn tại độc lập với liên kết đang hiển thị trong bản ghi đánh giá đầu vào. Cách lưu này ngăn việc xóa liên kết hiển thị làm mất phân loại System-only. Dữ liệu được bổ sung chỉ phục vụ kiểm soát nguồn AI; không thay đổi điểm, mastery hoặc công thức tổng hợp đánh giá.

Bốn chính sách nguồn được giữ lại: System-only, Personal-only, ưu tiên System và ưu tiên Personal. Với các tích hợp mới, nguồn được người dùng chọn trong tập nguồn hợp lệ được giữ cố định cho một lần thực thi. Thất bại ở Personal không tự chuyển sang System. Dự phòng giữa các tuyến System tiếp tục tuân theo cấu hình vận hành và điều kiện dữ liệu của từng tuyến.

## Tái sử dụng hạ tầng và ranh giới mô-đun

`AiCredentialResolver` thực hiện cổng `AiBusinessAccess`, cho phép các phân hệ gọi cơ chế truy cập chung mà không nhập repository nội bộ của phân hệ khác. `AiProviderRouter` tiếp tục là thành phần thực hiện chọn tuyến, timeout, retry và gọi adapter. Dữ liệu cấu hình, khóa mã hóa, chính sách tính năng, quota và circuit theo credential được tái sử dụng.

Các phân hệ nghiệp vụ vẫn xây dựng prompt và giải mã kết quả theo hợp đồng của mình. Writing giữ kiểm tra bốn tiêu chí và bằng chứng trích từ bài viết; Speaking giữ yêu cầu audio và cách xử lý biến thể luyện từng phần. Trạng thái giáo viên chấm, điểm giáo viên và điều kiện công bố kết quả thuộc luồng nghiệp vụ hiện có. Thông tin nguồn thực thi AI được lưu bổ sung để truy vết, không thay thế kết quả nghiệp vụ.

Đối với tác vụ nền, bảng ngữ cảnh lưu owner, attempt, feature và mã yêu cầu nghiệp vụ tại thời điểm xếp hàng. Worker lấy lại ngữ cảnh và credential khi thực thi. Kiểm tra quyền, loại dữ liệu và consent không sử dụng một bản sao cho phép vĩnh viễn từ thời điểm tạo job. Trước khi lưu kết quả, worker kiểm tra lại nguồn dưới transaction và dùng processing token hiện có để bảo vệ quyền ghi. Provider không được gọi trong transaction lưu kết quả.

## Điều kiện dữ liệu và khả năng model

Một nhà cung cấp hỗ trợ văn bản không đồng nghĩa mọi model của nhà cung cấp đó hỗ trợ audio, image hoặc cấu trúc đầu ra cần thiết. Điều kiện thực thi là giao của khả năng adapter, tuyến tác vụ đã cấu hình, danh sách model được duyệt và rà soát chính xác theo model, tác vụ, loại dữ liệu. Các tổ hợp chưa có bằng chứng rà soát không được tự suy là tương thích.

Consent gửi dữ liệu học tập được lưu theo owner, tính năng, nhà cung cấp và loại dữ liệu, với thời hạn tối đa 30 ngày. Consent này gắn với phiên bản credential và phiên bản phê duyệt của nhà cung cấp. Đồng ý dùng khóa cá nhân cho hội thoại thông thường không bao gồm quyền gửi bài luận, transcript, âm thanh hoặc hình ảnh. Thay đổi credential hoặc điều kiện phê duyệt làm cho quyền cũ không còn phù hợp.

Một bộ lọc đầu vào xác định một số dạng thông tin liên hệ và credential rõ ràng trước khi truyền dữ liệu. Bộ lọc từ chối dữ liệu thay vì sửa nội dung bài được đánh giá, nhằm bảo toàn bằng chứng chấm điểm. Phương pháp xác định bằng quy tắc không bảo đảm phát hiện mọi dạng dữ liệu cá nhân; nó bổ sung cho phân quyền, giới hạn ngữ cảnh và quy trình phê duyệt dữ liệu.

STT, TTS, LibreTranslate, ML Kit và giọng nói của trình duyệt có mô hình credential và xử lý dữ liệu riêng. Thiết kế không chuyển các dịch vụ này sang một khóa LLM chung chỉ dựa trên tên nhà cung cấp. Khả năng xử lý trên thiết bị hoặc trình duyệt cũng không được mặc định là xử lý hoàn toàn ngoại tuyến.

## Quota và khả năng truy vết

Một yêu cầu nghiệp vụ có thể tạo nhiều inference do retry hoặc do nhiều bước xử lý. Các tích hợp mới lưu mã yêu cầu nghiệp vụ, số thứ tự inference và chỉ số retry riêng. Mỗi lần thực sự gọi provider có reservation và bản ghi kết quả. Một yêu cầu bị từ chối trước network không được ghi thành một inference đã thực hiện.

Quota được kiểm soát theo tài khoản, tính năng, token và số yêu cầu đồng thời. Pool System bổ sung giới hạn dùng chung giữa các tài khoản và dành một phần dung lượng nội bộ cho bài được giao và đầu vào chính thức. Giới hạn nội bộ không làm tăng quota hay khả năng cung cấp dịch vụ của nhà cung cấp. Các đường legacy chưa được instrument không nằm trong cam kết bảo vệ của pool này.

Token do provider không cung cấp được giữ ở trạng thái không biết. Khi có số liệu đo hợp lệ, reservation được đối chiếu với usage trả về. Khi chưa có số liệu, dự toán được giữ để kiểm soát ngân sách thận trọng. Các thống kê nghiệp vụ và inference được trình bày riêng; không cộng số tác vụ từ nhiều nhóm provider/model như thể đó là số yêu cầu duy nhất.

Lỗi xác thực, hạn mức và circuit được phân lập theo credential. Phản hồi 429 dừng chuỗi gọi và giữ thời gian chờ theo `Retry-After`, thay vì tự đổi khóa hoặc đổi nguồn. Kết quả không đúng hợp đồng không được biến thành câu trả lời, bản dịch hoặc điểm số được tạo sẵn để báo thành công.

## Tích hợp ứng dụng và vận hành

Main Web sử dụng trang AI Connections hiện có cho quản lý khóa, lựa chọn nguồn và đồng ý gửi dữ liệu. Các màn hình đánh giá lấy thông tin nguồn từ phân loại bài làm trên backend. Management Web mở rộng màn hình cấu hình AI hiện có bằng rollout, capability review, thống kê thực thi và pool System. Mobile Companion đọc cùng cấu hình tài khoản và hiển thị provenance cùng hạn mức nội bộ; Mobile không lưu khóa provider dạng rõ hoặc tự gọi provider bằng khóa cá nhân.

Rollout được kiểm soát theo tính năng và mặc định tắt đối với các đường tích hợp mới. Tạm dừng một tích hợp không xóa lịch sử, usage, credential hoặc receipt. Một lựa chọn Personal bị chặn không tự đổi thành nguồn có khả năng phát sinh chi phí khác. Migrations được bổ sung theo chiều tiến; khôi phục vận hành sử dụng cờ kiểm soát và cơ chế retry/review hiện có thay vì xóa dữ liệu hoặc sửa lại migration đã áp dụng.

## Giới hạn của minh chứng

Kiểm thử tích hợp sử dụng Spring, PostgreSQL và owner services thật với transport provider cục bộ. Dữ liệu kiểm thử và xác thực của môi trường này là tổng hợp. Kết quả phù hợp để đánh giá phân quyền, hợp đồng, lưu trữ, quota và điều kiện chuyển trạng thái; không đại diện cho chất lượng chấm IELTS của model thương mại hoặc hiệu quả học tập của học viên.

Thống kê source coverage không thay thế số đo lưu lượng vận hành. Kiểm thử trên máy development cũng không chứng minh SLA, tính sẵn sàng của provider, khôi phục production hoặc xử lý đúng một lần trong mọi tình huống phân tán. Các lệnh, log và phạm vi kiểm chứng được lưu riêng trong báo cáo bàn giao để có thể đối chiếu với source.
