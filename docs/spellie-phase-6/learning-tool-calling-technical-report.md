# Cơ chế gọi công cụ học tập và xác nhận hành động trong Spellie AI Tutor

## Kiến trúc và phạm vi trách nhiệm

Spellie AI Tutor được tổ chức như một thành phần hỗ trợ học tập trong kiến trúc modular monolith của Smart IELTS. Thành phần hội thoại quản lý nội dung trao đổi, vòng đời phản hồi và kết nối với mô hình ngôn ngữ. Các phân hệ Progress, Testing, Reporting và Adaptive Learning tiếp tục sở hữu dữ liệu cùng quy tắc nghiệp vụ của mình. Cách tổ chức này cho phép trợ lý sử dụng các chức năng học tập hiện có mà không trở thành một hệ thống quản lý học tập độc lập.

Cơ chế gọi công cụ cho phép mô hình trả về tên hàm và các tham số có cấu trúc thông qua giao thức native của nhà cung cấp. Một lời gọi do mô hình sinh ra được xem là một yêu cầu cần kiểm tra, không phải một lệnh có quyền thực thi trực tiếp. Backend quyết định công cụ có được phép dùng hay không, kiểm tra người học và nguồn dữ liệu, sau đó chuyển yêu cầu tới dịch vụ sở hữu nghiệp vụ. Mô hình không được truy cập cơ sở dữ liệu, hệ thống tệp, shell hoặc các địa chỉ mạng tùy ý.

Danh mục công cụ là một tập đóng được định nghĩa trên máy chủ. Mỗi mục có tên, mô tả, schema đầu vào và đầu ra, phạm vi quyền, giới hạn thời gian, giới hạn kích thước và chính sách xác nhận. Dữ liệu đầu vào không có trường thay đổi danh tính người dùng. Danh tính được lấy từ JWT đã xác thực; vai trò hoặc mã chủ sở hữu do mô hình tự đưa vào bị từ chối. Nội dung JSON nằm trong câu trả lời văn bản không được xem là lời gọi công cụ.

## Truy xuất dữ liệu học tập

Các công cụ chỉ đọc truy xuất thống kê học tập, mục tiêu đã lưu, bài làm đã công bố kết quả, lỗi sai, từ vựng, hàng đợi ôn tập và hồ sơ năng lực Reading. Chúng sử dụng các facade và context resolver của phân hệ nguồn. Hoạt động chỉ đọc không tạo phiên luyện, không cập nhật mức thành thạo, không ghi điểm và không thay lịch ôn. Việc lưu vết một lời gọi vào các bảng AI được tách về ý nghĩa khỏi cập nhật dữ liệu học tập.

Quyền xem nguồn không chỉ phụ thuộc vào việc mã tài nguyên tồn tại. Một câu hỏi trong bài làm chỉ được cung cấp khi bài làm thuộc người học, đã kết thúc, được công bố kết quả và không vi phạm điều kiện bài thi đang diễn ra. Với tài nguyên gắn khóa học, quyền truy cập còn phụ thuộc vào trạng thái tham gia hiện tại. Các kiểm tra này được thực hiện trước khi lấy đáp án, lời giải hoặc transcript.

Kết quả truy xuất có giới hạn rõ ràng. Ví dụ, tìm từ vựng trả tối đa năm thẻ và tìm bài luyện trả tối đa năm nhóm câu đã xuất bản. Hồ sơ năng lực được cung cấp dưới dạng tóm tắt; thông tin chi tiết của một thành phần kiến thức có thể được lấy bằng công cụ riêng. Hệ thống không sinh số liệu thay thế khi nguồn không có dữ liệu và không coi kết quả trong phạm vi giới hạn là thống kê đầy đủ của toàn bộ quá trình học.

## Chuẩn bị và xác nhận hành động

Các thao tác ghi được chia thành hai bước: chuẩn bị đề xuất và thực thi sau xác nhận. Khi người học yêu cầu lưu từ hoặc tạo bài luyện, lời gọi của mô hình trước hết chỉ tạo một bản xem trước. Bản xem trước chứa nội dung sẽ lưu, tài nguyên nguồn, số lượng thực tế và những giới hạn cần biết. Chưa có thay đổi nghiệp vụ ở bước này.

Người học có thể hủy đề xuất, điều chỉnh nội dung hoặc xác nhận thực hiện. Khi điều chỉnh, hệ thống tạo một đề xuất mới và vô hiệu hóa đề xuất cũ. Vì vậy, một xác nhận đã được tạo cho nội dung trước đó không thể được áp dụng âm thầm cho nội dung mới. Đề xuất cũng có thời điểm hết hạn để tránh thực thi từ một bản xem trước quá cũ.

Yêu cầu xác nhận gửi mã đề xuất, revision và mã yêu cầu duy nhất tới Backend. Backend kiểm tra lại quyền sở hữu, trạng thái hội thoại, nguồn dữ liệu, cấu hình AI và dữ liệu đích. Cờ cho phép xác nhận trên giao diện chỉ hỗ trợ trải nghiệm sử dụng; nó không thay thế các kiểm tra trên máy chủ. Mô hình không có công cụ xác nhận và không thể tự thực hiện bước này.

## Giao dịch và chống thực thi trùng

Vòng đời đề xuất gồm các trạng thái chờ xác nhận, đang thực hiện, thành công, thất bại, đã hủy, hết hạn và cần đối chiếu kết quả. Khi nhận xác nhận hợp lệ, hệ thống khóa hàng đề xuất và lưu một execution token trong giao dịch ngắn. Sau đó, một giao dịch khác kiểm tra token, thực hiện thao tác tại dịch vụ sở hữu và lưu receipt thành công trong cùng lần commit với dữ liệu nghiệp vụ.

Việc lưu dữ liệu nghiệp vụ cùng receipt trong một giao dịch PostgreSQL giúp tránh tình huống dữ liệu đã được lưu nhưng hệ thống lại không có bằng chứng hoàn tất tương ứng. Nếu thao tác nghiệp vụ gặp lỗi trước commit, giao dịch được rollback và trạng thái thất bại được ghi riêng. Khi phản hồi HTTP bị mất sau commit, trình duyệt có thể tải lại receipt mà không cần gọi lại mô hình hoặc tạo tài nguyên lần thứ hai.

Các lớp chống trùng gồm mã xác nhận duy nhất theo người học, call key theo lượt hội thoại, canonical arguments và khóa hàng khi xác nhận. Thao tác lưu từ dùng INSERT với điều kiện không ghi đè từ đã tồn tại. Thao tác tạo bài luyện có liên kết proposal riêng và unique index theo người học. Những ràng buộc này bổ sung cho nhau, thay vì chỉ dựa vào việc vô hiệu hóa nút trên giao diện.

Nếu tiến trình bị gián đoạn sau khi đã ghi nhận trạng thái đang thực hiện nhưng chưa có bằng chứng hoàn tất, hệ thống không tự chạy lại thao tác. Sau thời hạn lease, đề xuất chuyển sang trạng thái cần đối chiếu. Đây là cách xử lý thận trọng đối với kết quả chưa xác định. Thiết kế không khẳng định bảo đảm exactly-once cho mọi hệ thống phân tán hoặc các tích hợp bên ngoài.

## Các nghiệp vụ học tập đã hiện thực

Lưu từ và tạo flashcard sử dụng cùng mô hình sổ từ của Progress. Mặt trước của flashcard là từ vựng, mặt sau gồm nghĩa và ví dụ nếu có. Nội dung mới do mô hình đề xuất được phân biệt với dữ liệu đã lưu. Khi từ đã có trong bộ từ, hệ thống giữ nguyên nội dung hiện tại thay vì tự ghi đè. Thẻ có nghĩa được đưa vào hàng đợi từ mới theo cơ chế SRS hiện có.

Trợ lý không tự chấm mức nhớ Again, Hard, Good hoặc Easy. Các thông số ổn định, độ khó và lịch ôn tiếp tục do cơ chế FSRS hiện có quản lý trên cơ sở phản hồi thực của người học. Việc tạo một thẻ mới không được xem là một lượt ôn hoặc bằng chứng đã ghi nhớ từ đó.

Tạo bài luyện hiện áp dụng cho Reading và sử dụng các nhóm câu chuẩn hóa đã xuất bản. Backend giữ nguyên nhóm câu cùng passage, không phát sinh câu hỏi mới. Nếu số câu người học yêu cầu khác với số câu của nhóm khả dụng, bản xem trước hiển thị cả số yêu cầu và số thực tế. Thời lượng chỉ là gợi ý theo kế hoạch nguồn; người học được biết trước khi xác nhận.

Ôn lỗi sai tạo một lượt luyện mới chứa nhóm câu có câu trả lời sai được phép xem của chính người học. Bài làm cũ không bị sửa và lỗi sai không tự được đánh dấu đã khắc phục. Sau khi người học thực sự làm bài, các cơ chế chấm điểm và sự kiện học tập hiện có mới xử lý kết quả theo quy tắc của phân hệ Testing và Adaptive Learning.

## Tích hợp Adaptive Learning và kiểm tra nguồn

Hồ sơ Adaptive cung cấp mastery, số lượng bằng chứng, trạng thái đánh giá và phiên bản mô hình đã được lưu. Trợ lý có thể đọc recommendation cùng lý do chính thức, nhưng không tính lại độ ưu tiên hoặc tạo recommendation mới chỉ để phục vụ một câu trả lời. Lý do chính thức của hệ thống được phân biệt với lời diễn giải của mô hình ngôn ngữ.

Khi một bài luyện được tạo từ recommendation, Backend lấy kế hoạch đã được kiểm tra từ dịch vụ Adaptive. Khi tạo bài luyện trực tiếp từ ngân hàng đề, proposal được lưu bằng metadata riêng; mã proposal không được giả làm khóa ngoại của recommendation. Cách phân biệt này bảo toàn nguồn gốc của các quyết định thích ứng và tránh gán một thao tác của trợ lý thành một quyết định đã được thuật toán Adaptive đưa ra.

Nguồn dữ liệu được gắn reference và fingerprint tại thời điểm sử dụng. Trạng thái CURRENT cho biết nguồn vẫn hợp lệ và chưa thay đổi theo phạm vi đã ghi nhận. STALE biểu thị một thay đổi nội dung hoặc số liệu trong nguồn vẫn thuộc quyền người học; nội dung cũ được ẩn và cần chuẩn bị lại. DENIED biểu thị nguồn không còn được phép xem, chẳng hạn đề bị thu hồi công bố hoặc xuất hiện bài thi đang diễn ra. Khi có nhiều nguồn, mất quyền truy cập được ưu tiên xử lý trước thay đổi dữ liệu thông thường.

Việc tải lại lịch sử hoặc phát lại SSE không thực hiện lời gọi công cụ. Tạo lại phản hồi cũng không tự tái thực hiện thao tác ghi trước đó. Dữ liệu từ vựng và bài luyện đã commit tiếp tục thuộc phân hệ nghiệp vụ ngay cả khi hội thoại tạo ra chúng đã bị xóa.

## Quyền sử dụng AI và kiểm soát chi phí

Các lượt suy luận tiếp tục đi qua Hybrid AI Access. Thành phần này áp dụng policy, consent, provider approval và hạn mức hiện có. Nguồn khóa, provider, model và phiên bản thông tin xác thực được giữ cố định giữa các lượt suy luận của một chuỗi công cụ. Nếu cấu hình hoặc thông tin xác thực thay đổi, chuỗi dừng thay vì tự chuyển sang một nguồn chi phí khác.

Chuỗi công cụ bị giới hạn số lượt suy luận, số lời gọi, số đề xuất ghi, thời gian và kích thước ngữ cảnh. Mỗi lượt suy luận đặt trước hạn mức và đối soát usage qua dịch vụ hiện có. Khi nhà cung cấp không trả số token, hệ thống giữ trạng thái chưa biết thay vì ghi thành không sử dụng. Các thao tác xác nhận, hủy, chỉnh sửa và đọc trạng thái không gọi thêm mô hình.

Kiểm thử với provider giả lập xác minh giao thức và các bất biến phần mềm như quyền sở hữu, transaction và chống trùng. Loại kiểm thử này không đo độ chính xác lựa chọn công cụ của mô hình thương mại, chất lượng giảng dạy hoặc mức cải thiện kết quả IELTS. Những nhận định đó cần một bộ đánh giá riêng với đầu vào học tập, tiêu chí chuyên môn và kết quả quan sát phù hợp.
