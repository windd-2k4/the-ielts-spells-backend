# Spellie: mặc định dùng khóa hệ thống

Chat thường của Spellie (`TUTOR`) dùng nguồn `SYSTEM` khi không chỉ định nguồn. Người học không cần nhập khóa cá nhân hoặc bật kết nối cá nhân để dùng nguồn này. Lựa chọn cá nhân chỉ áp dụng khi được chỉ định rõ và vẫn phải qua quyền truy cập, mã hóa và consent hiện hành.

Nguồn hệ thống lấy khóa, provider và model từ cấu hình AI trung tâm hiện có (`CHAT`), không sao chép khóa xuống trình duyệt. Provider phải bật, có khóa và hỗ trợ streaming; model phải thuộc tuyến CHAT đã cấu hình. Tài khoản học viên đang hoạt động, công tắc chức năng TUTOR, giới hạn đầu vào/đầu ra, hạn mức tài khoản và System pool tiếp tục được kiểm tra. Tắt TUTOR hoặc CHAT để dừng chat hệ thống; công tắc kết nối cá nhân chỉ kiểm soát nguồn cá nhân của chat thường.

Không tự duyệt provider cho khóa cá nhân, sửa consent, nới quyền gửi bài làm/ngữ cảnh học tập, bật công cụ học tập hoặc thay đổi luồng AI nghiệp vụ khác. Các tính năng này tiếp tục dùng cơ chế xét duyệt riêng. Không thay đổi HTTPS production, hợp đồng API, migration, dữ liệu hay luồng tài chính.

Sau khi cập nhật backend, chạy lại `IeltsCenterApplication` và tải lại giao diện. Khóa hệ thống vẫn cần được cấu hình sẵn; nếu nguồn hoặc model bị tắt/thiếu khóa, giao diện phải hiển thị chưa sẵn sàng thay vì dùng phản hồi giả hoặc tự chuyển sang khóa cá nhân.

Kiểm chứng: `ConversationIntegrationTests` dùng PostgreSQL tạm và HTTP provider giả lập cục bộ, gồm trường hợp kết nối cá nhân tắt, không có khóa mã hóa cá nhân, chưa duyệt provider cá nhân và có lựa chọn cá nhân đã lưu trước đó. Chat mặc định vẫn dùng SYSTEM; yêu cầu PERSONAL bị từ chối. Các kiểm thử quota, công tắc TUTOR, model, tài khoản đang hoạt động và consent cá nhân tiếp tục phải đạt. Không thực hiện suy luận thương mại để kiểm thử.

AI không còn yêu cầu ngày sinh hoặc độ tuổi tối thiểu, với cả nguồn hệ thống và nguồn cá nhân. Tài khoản học viên phải đang hoạt động; các quyền truy cập, phê duyệt provider, consent dữ liệu, mã hóa và quota vẫn được kiểm tra như trước. Trường minimumAge trong hợp đồng/quy tắc lưu trữ cũ được giữ để tương thích, không dùng để quyết định quyền sử dụng AI và không còn xuất hiện trong biểu mẫu cấu hình. Không thay đổi ngày sinh hay dữ liệu hồ sơ của học viên.
