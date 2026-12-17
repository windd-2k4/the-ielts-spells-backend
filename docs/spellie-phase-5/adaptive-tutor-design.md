# Tích hợp trợ lý học tập với mô hình năng lực Reading

Trợ lý học tập sử dụng dữ liệu của mô hình năng lực để giải thích kết quả và hướng dẫn người học đến tài nguyên phù hợp. Mô hình năng lực tiếp tục quản lý thành phần kiến thức, bằng chứng và quyết định đề xuất; trợ lý không thực hiện lại thuật toán và không sửa trạng thái học tập. Cách phân chia này giúp giữ thống nhất kết quả giữa không gian học tập và hội thoại.

Một câu trả lời chỉ được sử dụng làm bằng chứng khi có nội dung trả lời và kết quả chấm xác định. Quan hệ giữa câu hỏi và thành phần kiến thức ưu tiên mapping primary theo phiên bản đề; mapping theo dạng câu được sử dụng khi không có mapping riêng. Vì vậy, dạng câu hỏi và thành phần kiến thức không được xem là hai tên gọi của cùng một đối tượng.

Với mô hình trọng số thích nghi, đặt m là chỉ số mastery hiện tại, n là số bằng chứng trước cập nhật, y thuộc {0,1} là kết quả câu trả lời, w là trọng số dạng câu và g là mức điều chỉnh theo dạng câu. Thuật toán hiện có xác định:

```text
alpha = max(minimumAlpha, initialAlpha / sqrt(1 + n / decay))
rate  = min(1, alpha * w * (y == 1 ? 1 - g : 1))
m_new = round4(clamp(m + rate * (y - m), 0, 1))
```

Phiên bản trọng số cố định trước đó sử dụng m_new = round4(0,8m + 0,2y). Phiên bản mô hình và các tham số được lưu riêng để có thể đối chiếu kết quả. Những giá trị này là giả định kỹ thuật của mô hình hiện thực; chúng không chứng minh khả năng quy đổi mastery thành band IELTS hoặc mức tăng điểm kỳ vọng.

Chỉ số hỗ trợ bằng chứng kết hợp số lượng quan sát với độ ổn định của chuỗi đúng/sai gần đây. Chỉ số này không phải độ tin cậy đã được hiệu chuẩn bằng một mô hình xác suất. Trạng thái đánh giá được xác định riêng: chưa được đánh giá, bằng chứng sơ bộ và đủ ngưỡng bằng chứng theo chính sách. Việc chưa đạt số lượng quan sát tối thiểu không được diễn giải là năng lực thấp.

Khuyến nghị học tập sử dụng mức cần củng cố, trọng số dạng câu, ưu tiên ôn lại và ưu tiên thu thập bằng chứng. Các hệ số được quản lý bằng phiên bản chính sách. Trợ lý đọc căn cứ của quyết định đã lưu, đồng thời giữ riêng mastery hiện tại và mastery tại thời điểm ra quyết định. Quan hệ tiên quyết trong đồ thị kiến thức hiện có vai trò mô tả; chúng chưa phải điều kiện khóa bài hoặc đầu vào xếp hạng.

Dữ liệu hội thoại gồm một phạm vi kiến thức nhỏ, evidence count, trạng thái đánh giá, thời điểm cập nhật và một đề xuất đang khả dụng. Trước khi sử dụng dữ liệu, hệ thống kiểm tra chủ sở hữu, trạng thái công bố kết quả, quyền khóa học và bài đang làm. Khi nguồn bị thu hồi, nội dung liên quan bị chặn. Khi dữ liệu hợp lệ được cập nhật sau hoạt động học tập, phản hồi cũ được đánh dấu không còn mới nhất và có thể được tạo lại từ nguồn hiện tại sau khi kiểm tra quyền.

Các số liệu, chỉ báo và liên kết được giao diện dựng từ dữ liệu cấu trúc do máy chủ cung cấp. Mô hình ngôn ngữ chỉ tạo nội dung diễn giải và gợi ý kế hoạch ở dạng văn bản. Hệ thống phân biệt gợi ý đó với khuyến nghị chính thức; việc tạo phiên luyện tập được thực hiện khi người học chủ động đi vào luồng luyện tập hiện có. Không có cơ sở để khẳng định chất lượng chuyên môn của nội dung sinh từ việc kiểm thử giao thức hoặc đối chiếu số liệu phần mềm.

Mục tiêu Overall và Reading đã lưu được cung cấp riêng như trạng thái hiện tại của người học. Mục tiêu không phải điểm đã đạt và không tạo phép quy đổi mastery sang band. Gợi ý kế hoạch kết hợp mục tiêu với bằng chứng, quyết định đề xuất và tài nguyên khả dụng; thời lượng là đề xuất, không phải thời gian đã đo. Khi mục tiêu thay đổi, nội dung tư vấn trước đó cần được tạo lại từ nguồn hiện tại. Gợi ý không tự tạo lịch học, giao bài hoặc lưu kế hoạch.

Nguồn đối chiếu hiện thực: [kernel cập nhật](../../src/main/java/com/theieltsspells/adaptivelearning/domain/MasteryKernel.java), [quy tắc đủ bằng chứng](../../src/main/java/com/theieltsspells/adaptivelearning/domain/AssessmentRules.java), [hàm ưu tiên](../../src/main/java/com/theieltsspells/adaptivelearning/domain/RecommendationPriority.java). Các liên kết này chỉ dùng để đối chiếu thiết kế phần mềm, không thay thế tài liệu thực nghiệm về đánh giá năng lực.
