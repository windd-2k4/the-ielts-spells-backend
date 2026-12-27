# The IELTS Spells Backend

Zoom hiện hỗ trợ cấu hình tập trung từ giao diện, tạo/mở phòng theo buổi và điểm danh độc lập với chat. Xem [hướng dẫn Zoom hiện hành](docs/zoom-classroom.md) để cấu hình V151, khóa mã hóa, scopes/webhooks và khôi phục yêu cầu tạo phòng bị gián đoạn. Hướng dẫn này thay thế các yêu cầu chờ chat trong các giai đoạn Zoom cũ bên dưới.

## Mail lời mời nhân sự

Mail nhân sự dùng SMTP riêng qua `STAFF_INVITATION_MAIL_*`, có STARTTLS/SSL
và không dùng chung cấu hình mail tài chính. Cần SMTP gửi thật; Mailpit chỉ bắt
thư trong máy và bị từ chối cho lời mời nhân sự. Với Gmail, nhập App Password
bằng `./scripts/set-staff-mail-password.ps1`, rồi khởi động lại backend.
Chi tiết luồng gửi, phân loại lỗi SMTP và hiện trạng kiểm tra production tại
[staff-invitation-mail.md](docs/staff-invitation-mail.md).

## Redis: CMS công khai và từ điển

Cache Redis tùy chọn cho trang CMS đã xuất bản, tra từ và gợi ý từ. Có TTL riêng,
vô hiệu hóa sau commit và fallback PostgreSQL khi Redis lỗi; trạng thái sổ từ và
lịch sử tra cứu vẫn xử lý theo từng học viên. Chạy
`docker compose --profile public-cache up -d redis`, đặt
`PUBLIC_READ_CACHE_ENABLED=true` trong môi trường backend rồi khởi động lại theo
quy trình hiện có. Mặc định tắt để môi trường chưa cấu hình Redis vẫn hoạt động.
Không thay đổi API, migration hoặc luồng tài chính.
Xem [cấu hình, kiểm thử và giới hạn nhất quán](docs/public-read-cache.md).

## Supabase Storage: upload audio lớn

Upload vào Supabase hosted dùng hostname Storage trực tiếp `https://<project>.storage.supabase.co`, theo [hướng dẫn Supabase](https://supabase.com/docs/guides/storage/uploads/resumable-uploads). Kết nối upload qua hostname project thông thường có thể bị ngắt dù yêu cầu đọc vẫn thành công. `FileStorageService` chỉ đổi ingress cho hai hàm upload; GET, ký URL, DELETE, bucket và object path giữ nguyên. Custom domain và Supabase self-hosted không bị đổi. Không cần biến môi trường, API hoặc migration mới.

Kiểm tra: `mvn "-Dspring.config.import=" "-Dtest=FileStorageServiceTests,ListeningReviewMetadataTests,ReadingPublishGateIntegrationTest" test` (24 ca). Bao gồm upload multipart/bytes trên 6 MB, lỗi provider, đọc file cũ và chế độ audio full/section.

Bốn file `P1-9.mp3`, `P2-8.mp3`, `P3-11.mp3`, `P4-9.mp3` của draft Listening `9e255954-0dd3-40fa-89f4-2fb1780b4e42` đã chuyển sang Supabase ngày 2026-12-06. Đã tải ngược và đối chiếu SHA-256 cả bốn file trước khi chuyển metadata trong một transaction. Giữ nguyên file ID, object path, nội dung draft và các file khác. File local còn lại chỉ là bản sao lưu; đề đọc nguồn Supabase. Báo cáo vận hành nằm trong `review-audio-migration.log`, bản sao metadata trước chuyển tại `target/review-audio-migration-backup.tsv`.

## Flyway V126: trùng phiên bản giữa hai migration

V126 đã áp dụng là `V126__expand_economy_and_achievements.sql` (checksum `-1988026479`), giữ nguyên từ `origin/yami`. Phần PvP mới dùng `V128__verified_mobile_pvp.sql`; V127 giữ nguyên. V128 không thêm lại `rank_shields` vì cột này đã được V126 tạo.

Nếu gặp lỗi checksum, đối chiếu cả `script` và `checksum` trong `flyway_schema_history`: hai nội dung khác nhau có thể bị dùng chung số phiên bản. Không dùng `repair` để chấp nhận nhầm migration. Xóa bản sao **build** cũ `target/classes/db/migration/V126__verified_mobile_pvp.sql` nếu còn tồn tại, rồi đồng bộ resources trước khi Run; không xóa dữ liệu hay lịch sử Flyway. Với source hiện tại, lần khởi động tiếp theo sẽ áp dụng các migration còn pending theo thứ tự.

## Khởi động báo không tìm thấy class entity

Nếu Hibernate báo `Unable to load class` / `ClassNotFoundException` cho một entity vẫn tồn tại trong `src/main/java`, kiểm tra output/classpath trước khi sửa mapping hay database. Không chạy IDE và Maven clean/recompile cùng lúc trên `target/classes`: file class có thể mất giữa bước quét entity và bước nạp class.

Dừng cấu hình Run/Debug, chờ các lượt Maven đang chạy kết thúc, dùng JDK 21 chạy `mvn clean compile`, đợi BUILD SUCCESS rồi mới Run lại `IeltsCenterApplication`. Với artifact JAR, build hoàn tất trước rồi chạy một bản JAR ổn định thay vì trỏ vào output đang bị build lại. Chỉ làm sạch thư mục build đã xác minh, không xóa dữ liệu hoặc thay migration để xử lý lỗi classpath.

## Yêu cầu nâng cấp gói Pro (thủ công)

Migration **V123** thêm yêu cầu nâng cấp thuộc identity, độc lập thanh toán. Học viên GET/POST `/api/v1/student/access-plan/upgrade-request`; Admin đọc `/api/v1/admin/student-plan-upgrade-requests` và POST `/{id}/reject`. Cấp Pro bằng API access-plan hiện có tự hoàn tất yêu cầu đang chờ trong cùng transaction. Yêu cầu trùng trả lại bản đang chờ, không tự cấp quyền. Chi tiết API, recovery và kiểm tra tại `../the-ielts-spells-frontend/docs/student-plan-upgrade.md`.

Luồng tài chính/hóa đơn/thanh toán thực tế được bảo vệ theo `AGENTS.md` và `../AGENTS.md`; chỉ thay đổi khi người dùng yêu cầu rõ ràng cho thay đổi đó.

### Kiểm thử tích hợp ngoài tài chính

Các fixture tích hợp học vụ dùng `NonFinancialIntegrationApplication` trong `src/test`: loại component/entity/repository billing, bỏ migration V035–V044 và V087, không bật scheduling, giữ async và nhật ký sự kiện Spring Modulith. SQL còn lại được sao chép nguyên trạng vào thư mục tạm; không sửa migration production. Database do PostgreSQL 16 Testcontainers tạo riêng; runner kiểm tra không có bảng tài chính. Ví dụ chạy một nhóm: `mvn "-Dspring.config.import=" "-Dtest=ConsultationIntegrationTests,AttendanceImportIntegrationTests" test`. Chỉ chọn lớp/phương thức đã duyệt; không dùng lệnh chạy toàn bộ suite nếu phạm vi loại tài chính. Harness trình duyệt `AdaptiveStudioBrowserQaTests#serveBrowserWorkspace` vẫn là opt-in và cần driver QA xác nhận xong trước khi tạo marker `done`.

## Zoom Basic: webhook vào/ra và chat từ máy giáo viên

Đặt `ZOOM_MODE=BASIC`, `ZOOM_ENABLED=true`, account ID và webhook secret của ứng dụng Zoom trên backend. Basic không gọi Recording API hoặc Participants Report API. Migration **V115** bổ sung nguồn BASIC, sự kiện hiện diện và mã kết nối máy giáo viên. Các khóa OAuth không cần đưa xuống máy giáo viên.

Trong cùng Event Subscription của ứng dụng Zoom, thêm `meeting.started`, `meeting.ended`, `meeting.participant_joined`, `meeting.participant_left`. Granular scopes cần có: `meeting:read:meeting:admin`, `meeting:read:participant:admin`. Giữ nguyên endpoint `/api/v1/webhooks/zoom`; xác minh HMAC, thời gian chữ ký và account được dùng chung. Tài liệu chính thức: [Meetings webhooks](https://developers.zoom.us/docs/api/meetings/events/). Việc có scope không thay thế kiểm thử sự kiện từ một cuộc họp thật do tài khoản đã kết nối làm host.

Luồng sử dụng:

1. Gắn mã Zoom vào đúng buổi học. Giáo viên tổ chức bằng Zoom desktop và bật **Meeting chat – Auto-save**; xem [hướng dẫn Zoom](https://support.zoom.com/hc/en/article?id=zm_kb&sysparm_article=KB0067312).
2. Khi webhook tạo lần họp trong Điểm danh → Nhập file Zoom → Dữ liệu Zoom tự động, tải mã kết nối của đúng lần họp và chương trình `zoom_basic_sync.py`. Chương trình dùng Python 3 và thư viện chuẩn, không có gói bổ sung.
3. Đặt hai file cạnh nhau. Chạy `python zoom_basic_sync.py --config zoom-connection.json`, chọn **thư mục của đúng lần họp**, chỉ có một file TXT. Hoặc truyền `--folder "<thư mục lần họp>"`. Không chọn thư mục Zoom gốc. Việc gắn folder/lần họp là bước xác nhận ban đầu bắt buộc vì chat TXT không chứng minh meeting UUID.
4. Giữ chương trình chạy. Chương trình chờ webhook kết thúc thêm 60 giây và file ổn định 20 giây, tự gửi tổng số tin công khai. Không gửi nội dung chat, tin riêng hay đường dẫn file. Sự cố mạng/429/5xx được thử lại đến khi mã hết hạn. Mỗi lần chạy hoàn thành một snapshot rồi dừng; file rỗng hoặc nhiều TXT không bị đoán thành kết quả hợp lệ.
5. Backend ghép các đoạn JOIN/LEAVE đã nhận, hợp thời gian vào lại và tự điền **nháp** cho học viên khớp duy nhất, chưa được sửa. Chưa có ngưỡng thì giữ PENDING. Không có chat không đồng nghĩa vắng; thiếu LEAVE không tự lấy giờ kết thúc thay thế. Tên trùng/không khớp giữ để giáo viên đối chiếu. Bảng đã khóa bị từ chối; các dòng đã sửa không ghi đè. Giáo viên duyệt và khóa cuối.

Mã máy giáo viên có hạn 12 giờ, chỉ được đọc tiến trình/gửi số tương tác cho một job đã gắn buổi. Database chỉ giữ SHA-256; cấp mã mới thu hồi mã cũ, có nút thu hồi riêng. Đây là capability có hạn được giáo viên cấp, không phải tài khoản đăng nhập; muốn ngắt thiết bị phải thu hồi mã. Không gửi file mã kết nối lên chat/Git, xóa sau khi dùng. Chỉ cho HTTPS; localhost HTTP chỉ được bật với cờ kiểm thử `--allow-localhost`. Không chuyển tiếp mã khi HTTP redirect.

Các lần họp bị ngắt rồi tạo lại bởi giới hạn Basic là các UUID riêng: cần chọn đúng từng lần, không tự suy luận một file thuộc lần khác. Hiện tự điền chỉ bảo vệ và điền dòng chưa có dữ liệu; không tự cộng các bản nháp đã nhập từ nhiều lần họp vào cùng học viên. Giáo viên cần đối chiếu các lần họp này trước khi chốt. Sự kiện đến sau khi đã điền nháp cập nhật bằng chứng và hiện cảnh báo, giữ nguyên điểm danh đã nhập. Webhook bị mất không thể suy lại đầy đủ thời lượng.

API mới:

- `POST /api/v1/admin/courses/{courseId}/attendance/sessions/{sessionId}/zoom/jobs/{id}/local-chat-ticket`: `attendance.mark` theo khóa, trả `{token,jobId,meetingUuid,meetingId,startedAt,expiresAt}` một lần. `DELETE` cùng đường dẫn thu hồi, trả 204.
- `GET /api/v1/webhooks/zoom/local-chat/status`: header `X-Zoom-Sync-Token`, trả trạng thái/kết thúc/canUpload/received, không trả danh sách học viên.
- `POST /api/v1/webhooks/zoom/local-chat`: cùng header, JSON `{people:[{name,messages}],privateMessages}` chỉ số đếm, tối đa 1.000 tên/100.000 tin. Chống snapshot trùng; đổi snapshot sau khi tự điền nháp bị từ chối. Trả `{accepted,duplicate,draftedStudents,reviewRequired}`.
- `GET /api/v1/public/zoom-basic/sync.py`: tải chương trình không chứa secret.
- Status Zoom hiện có bổ sung `mode`; job bổ sung `source`, `endedAt`, `autoDraftedAt`; trạng thái mới `LIVE`, `WAITING_CHAT`. CLOUD giữ luồng cũ khi `ZOOM_MODE=CLOUD`.

Kiểm thử: `python scripts/test_zoom_basic_sync.py`; `mvn -Dtest=ZoomBasicSyncIntegrationTests,ZoomSyncIntegrationTests,ZoomApiClientTests,AttendanceImportIntegrationTests,ZoomFileParserTests,ModularityTests test`. PostgreSQL thử nghiệm riêng có thể truyền `-Dattendance.test.jdbc-url=jdbc:postgresql://127.0.0.1:55439/postgres` (user consultation_test), không dùng database vận hành. Test end-to-end chạy chính companion Python trên folder thật → HTTP server Spring Boot thật → PostgreSQL → bảng nháp, với webhook giả lập có chữ ký; chưa thay thế buổi học Zoom thật.

Recovery: rollback ứng dụng và `ZOOM_MODE`, giữ nguyên V115 để bảo toàn bằng chứng; thu hồi mã thiết bị bằng DELETE hoặc cập nhật revoked qua quy trình vận hành. Không xóa/drop bảng để rollback.

## Đồng bộ Zoom tự động (giai đoạn 4)

Luồng đã triển khai: `recording.completed` → xác minh webhook → lưu job trong PostgreSQL → worker lấy chat + toàn bộ trang người tham gia bằng **UUID lần họp** → lưu bằng chứng tổng hợp → giáo viên mở bản xem trước đang có → xác nhận nhập nháp. Không tự chốt điểm danh (giai đoạn 5–6). Không cần Redis hoặc dependency mới.

### Cấu hình để chạy với tài khoản doanh nghiệp

1. Chủ tài khoản tạo và kích hoạt **Server-to-Server OAuth app** trong Zoom Marketplace. Tài khoản cần gói có Cloud Recording và quyền đọc các cuộc họp của tài khoản.
2. Thêm các granular scopes tương ứng: `cloud_recording:read:list_recording_files:admin`, `cloud_recording:read:recording:admin` (sự kiện bản ghi), `meeting:read:list_past_participants:admin`. Kiểm tra quyền được cấp trên chính tài khoản đang tổ chức lớp.
3. Điền các biến **backend** trong `.env.example`: `ZOOM_ACCOUNT_ID`, `ZOOM_CLIENT_ID`, `ZOOM_CLIENT_SECRET`, `ZOOM_WEBHOOK_SECRET`, rồi bật `ZOOM_ENABLED=true`. Không đưa các giá trị này vào frontend. Token OAuth được giữ trong bộ nhớ và xin lại khi hết hạn; không lưu token webhook/download vào database.
4. Bật Event Subscriptions → Recording → **All Recordings have completed** (`recording.completed`). Endpoint công khai HTTPS: `https://<backend-domain>/api/v1/webhooks/zoom`. Endpoint xử lý `endpoint.url_validation` và kiểm tra chữ ký cả khi xác minh URL. Reverse proxy cần giữ nguyên body và hai header `x-zm-signature`, `x-zm-request-timestamp`.
5. Bật **Cloud Recording + lưu chat** trước buổi học và thực sự ghi cloud. Chỉ dữ liệu chat được Zoom lưu mới có thể đếm; không suy ra phát biểu micro từ chat.
6. Trong khóa → Điểm danh → Nhập file Zoom → **Dữ liệu Zoom tự động**, mở phần gắn cuộc họp, lưu mã Zoom của buổi. Có thể điền UUID lần họp để gắn chính xác. Mã lặp lại được đối chiếu duy nhất theo lịch: thời gian bắt đầu lệch tối đa 30 phút, buổi học chưa kết thúc. Nếu không tìm được duy nhất một buổi, job vào **Cần gắn buổi học**; admin chọn sự kiện theo ngày/giờ và lưu UUID vào đúng buổi. Không tự đoán khi trùng lịch.
7. Sau khi Zoom xử lý bản ghi, worker mặc định kiểm tra mỗi 20 giây. Khi **Sẵn sàng để duyệt**, bấm **Xem dữ liệu Zoom**, kiểm tra tên/trạng thái rồi nhập nháp. Màn hình cập nhật trạng thái mỗi 15 giây khi đang mở và tab còn hiển thị. Vẫn dùng luồng upload file nếu không có cloud recording.

[Server-to-Server OAuth](https://developers.zoom.us/docs/internal-apps/s2s-oauth/), [webhook và xác minh chữ ký](https://developers.zoom.us/docs/api/webhooks/), [sự kiện recording.completed](https://developers.zoom.us/docs/api/meetings/events/), [Recording/Participants API](https://developers.zoom.us/docs/api/meetings/) là tài liệu cấu hình chính thức.

### Vận hành và giới hạn

- Migration **V114** thêm UUID của lần họp, index và bảng job có RLS; chưa có cấu hình thì tính năng mặc định tắt. Recovery: rollback ứng dụng, giữ bảng/cột mới và bằng chứng; không xóa dữ liệu.
- Webhook chỉ làm kiểm tra chữ ký/HMAC SHA-256 trên body gốc, giới hạn lệch giờ 5 phút và đúng account, rồi enqueue; không chờ tải file. UUID unique chống sự kiện trùng. Đồng hồ máy chủ cần chính xác.
- Claim job dùng transaction + `FOR UPDATE SKIP LOCKED`, lease và token sở hữu. Worker chạy trên virtual thread riêng, không chặn scheduler thông báo. Lỗi tạm thời (429/5xx, dữ liệu Zoom chưa sẵn sàng) thử lại có backoff tối đa 5 lượt; job hết lease được khôi phục, hết lượt chuyển FAILED. Người có quyền điểm danh có thể thử lại lỗi của đúng khóa.
- Tải chat tối đa 2 MB, JSON API 4 MB, tối đa 1.000 lượt tham gia và 20 trang; chat nhiều file hoặc định dạng/tên không phân giải được chuyển lỗi rõ ràng để xử lý thủ công. Chưa hỗ trợ hợp tự động nhiều file chat/khối breakout.
- Chỉ nhận download URL HTTPS từ miền được cho phép (`ZOOM_DOWNLOAD_HOSTS`, mặc định `zoom.us,zoom.com`, gồm miền con). Redirect chỉ tới miền cho phép; không gửi bearer sang host khác. Nếu Zoom dùng CDN khác, quản trị phải xác minh rồi thêm đúng hostname CDN, không mở toàn bộ miền tùy ý.
- Bằng chứng lưu tên/email, số tin công khai và các khoảng vào/ra; không lưu nội dung tin nhắn, tin riêng, raw webhook, download URL hay token. Bản ghi nguồn API có nhãn `ZOOM`, import source `zoom_api`, dùng cùng engine đối chiếu/khóa/chống nhập trùng với file.
- Một lần họp chỉ thuộc một buổi; UUID gắn cụ thể là lựa chọn tốt nhất cho lớp dùng chung mã lặp lại. Mất webhook hoặc buổi không ghi cloud thì không tự xuất hiện dữ liệu; có thể dùng upload file. Tài khoản thật, entitlement và các định dạng Zoom thực tế cần được smoke-test sau khi cấu hình.

### API mới

- `POST /api/v1/webhooks/zoom`: public ở HTTP nhưng bắt buộc chữ ký Zoom; mặc định tắt trả 503.
- Dưới `/api/v1/admin/courses/{courseId}/attendance/sessions/{sessionId}/zoom`: `GET /` trạng thái (attendance.read), `PUT /link` `{meetingId,meetingUuid?}` (attendance.mark), `POST /jobs/{id}/retry`, `/preview`, `/confirm` (attendance.mark của khóa).
- `/confirm` nhận JSON `{fingerprint,choices:[{key,studentId,status}]}` và lưu nháp; không cần gửi lại file.
- `GET /api/v1/admin/zoom/unmatched`: attendance.reopen, chỉ admin/manager; metadata của tối đa 50 sự kiện chưa gắn, không trả nội dung chat.
- Kiểm thử: `mvn -Dtest=ZoomSyncIntegrationTests,ZoomApiClientTests,AttendanceImportIntegrationTests,ZoomFileParserTests,ModularityTests test`. Có thể dùng PostgreSQL thử nghiệm riêng như hướng dẫn giai đoạn 1–3. Zoom API được mô phỏng trong test; không có cuộc họp Zoom thật trong bộ test.

## Nhập điểm danh từ file Zoom (giai đoạn 1–3)

- Quy tắc đã xác nhận với chủ hệ thống: **mỗi tin nhắn công khai có nội dung = một tương tác**; tin riêng và tin trống bị loại. Không dùng AI đánh giá nội dung.
- Chưa có ngưỡng chuyên cần mặc định. Mỗi khóa bắt đầu với ngưỡng trống, `confirmed=false`. Giáo viên vẫn nhập số tương tác/thời gian và tự duyệt trạng thái. Admin/manager có thể nhập và xác nhận ba ngưỡng (tỷ lệ thời lượng, phút muộn, phút về sớm) sau khi doanh nghiệp thống nhất.
- Tỷ lệ chuyên cần = `(PRESENT + LATE + LEFT_EARLY) / (PRESENT + LATE + LEFT_EARLY + ABSENT)`; bỏ PENDING và EXCUSED khỏi mẫu số. Với cả muộn và về sớm, ưu tiên LATE và giữ thời gian gốc. Học xem bản ghi vẫn do giáo viên ghi chú/duyệt, chưa tự suy ra từ Zoom.
- Trong khóa → Điểm danh → chọn buổi → **Nhập file Zoom** → tải chat TXT và/hoặc participant CSV → xem trước, gán tên, chọn trạng thái/Bỏ qua → xác nhận đúng buổi → nhập **nháp** → giáo viên xác nhận khóa. Nhiều tên về cùng học viên được cộng tin nhắn và hợp các khoảng vào/ra không tính trùng.
- File UTF-8 tối đa 2 MB/file, tối đa 1.000 người; không lưu đường dẫn do người dùng cung cấp và không thực thi nội dung. Nhận chat `HH:mm:ss From Tên to Everyone: nội dung` (hoặc bỏ From); nhận BOM/CRLF/nhiều dòng. CSV tiếng Anh có Name (hoặc Name (Original Name)), Join Time, Leave Time, tùy chọn User Email; hỗ trợ dấu ngoặc kép và giờ ISO-8601, M/d/yyyy H:mm:ss, M/d/yyyy h:mm:ss a, yyyy-MM-dd HH:mm:ss. Giờ không có offset dùng múi giờ cấu hình của khóa. Các định dạng chưa nhận diện bị từ chối; cần kiểm chứng thêm bằng file xuất thật từ tài khoản doanh nghiệp.
- Thời lượng chỉ tính phần giao với lịch buổi; không có CSV/không giao thời gian thì không đề xuất vắng. Học viên không có trong file giữ nguyên. Đối chiếu email chính xác trước, rồi tên/mã học viên; tên trùng không tự chọn. Giáo viên cần kiểm tra đúng ngày/buổi vì file chat thiếu định danh cuộc họp đáng tin cậy.
- Bảo vệ: bảng khóa không sửa/nhập được; mở lại cần quyền và lý do. Mọi lệnh điểm danh tuần tự theo buổi. Xem trước có fingerprint của file + dữ liệu + quy tắc; xác nhận bản cũ trả 409. Nhập lại bộ file cùng buổi không cộng trùng. Dòng đã được chỉnh sửa hoặc đã nhập được bảo vệ, kể cả sau khi mở lại; muốn sửa kết quả dùng bảng thủ công.
- Lưu nguồn ZOOM_FILE, hash file, người nhập, thời điểm, snapshot quy tắc và bằng chứng tổng hợp người tham gia vào các bảng hiện có. Không giữ nội dung chat/tin riêng hoặc bản gốc sau xử lý. Lịch sử nhập chỉ hiển thị cho người có quyền đọc điểm danh.
- Migration **V112** thêm quy tắc, hash chống trùng và nguồn file; không backfill dữ liệu cũ. Recovery: rollback ứng dụng, giữ các cột/bảng mới để bảo toàn lịch sử. Giai đoạn nhập file không cần biến môi trường mới. Migration **V113** bật RLS và chặn truy cập trực tiếp bảng quy tắc qua Supabase client; backend giữ quyền theo migration owner. Phần kết nối API/webhook được bổ sung ở giai đoạn 4 phía trên.

API dưới `/api/v1/admin/courses/{courseId}/attendance`:

| Method/path | Quyền | Nội dung |
| --- | --- | --- |
| GET `/rules` | attendance.read theo khóa | Quy tắc hiện hành |
| PUT `/rules` | attendance.reopen | `minimumAttendancePercent`, `lateMinutes`, `earlyLeaveMinutes` nullable; `timeZone`, `confirmed` |
| POST `/sessions/{sessionId}/imports/preview` | attendance.mark theo khóa | Multipart `chat` (.txt), `participants` (.csv), ít nhất một file; trả fingerprint, rules, rows, warnings, alreadyImported |
| POST `/sessions/{sessionId}/imports/confirm` | attendance.mark theo khóa | Cùng file + JSON part `request`: `{fingerprint, choices:[{key, studentId, status}]}`; studentId null = bỏ qua; trả bảng nháp |
| GET `/sessions/{sessionId}/imports` | attendance.read theo khóa | Lịch sử nhập |

Kiểm thử PostgreSQL: `mvn -Dtest=AttendanceImportIntegrationTests,ZoomFileParserTests,ModularityTests test` (Docker) hoặc thêm `-Dattendance.test.jdbc-url=jdbc:postgresql://127.0.0.1:55439/postgres` với PostgreSQL **thử nghiệm riêng**, user `consultation_test`. Không dùng database vận hành.

Backend của **The IELTS Spells**, nền tảng quản lý đào tạo và học tập IELTS tích hợp các luồng vận hành trung tâm, theo dõi tiến độ, kho học liệu, ngân hàng đề và các chức năng đánh giá bằng AI.

Ứng dụng được xây dựng dưới dạng **Spring Boot Modular Monolith**: triển khai như một service duy nhất trong giai đoạn MVP nhưng chia tách rõ theo domain để dễ kiểm thử, bảo trì và tách thành service độc lập khi hệ thống phát triển.

## Mục lục

- [Chức năng chính](#chức-năng-chính)
- [Vị trí trong hệ thống](#vị-trí-trong-hệ-thống)
- [Kiến trúc tổng thể](#kiến-trúc-tổng-thể)
- [Công nghệ sử dụng](#công-nghệ-sử-dụng)
- [Cấu trúc dự án](#cấu-trúc-dự-án)
- [Yêu cầu môi trường](#yêu-cầu-môi-trường)
- [Cài đặt và chạy local](#cài-đặt-và-chạy-local)
- [Cấu hình môi trường](#cấu-hình-môi-trường)
- [Database và migration](#database-và-migration)
- [Kiểm thử và build](#kiểm-thử-và-build)
- [API và tài liệu kỹ thuật](#api-và-tài-liệu-kỹ-thuật)
- [Xử lý sự cố thường gặp](#xử-lý-sự-cố-thường-gặp)

## Chức năng chính

- Xác thực Supabase JWT và phân quyền cho Admin, Manager, Teacher, Admissions.
- Quản lý nhân sự, lời mời kích hoạt tài khoản và hồ sơ người dùng.
- Quản lý học viên, khách tiềm năng, ghi danh và vòng đời học vụ.
- Quản lý khóa học, session, thời khóa biểu, giáo viên phụ trách và Zoom.
- Điểm danh theo từng session, hỗ trợ dữ liệu thủ công và nguồn tích hợp.
- Theo dõi tiến độ học tập theo cặp kỹ năng Listening–Reading hoặc Speaking–Writing.
- Quản lý bài tập, bài nộp, hạn nộp và hoạt động trong session.
- Kho học liệu, media, bài tập mẫu, upload/download file và gắn tài liệu vào khóa học.
- Ngân hàng đề và Test Builder cho đề IELTS, bắt đầu với Reading.
- CMS, tuyển sinh, thông báo, báo cáo và đánh giá Writing bằng AI theo lộ trình phát triển.

> Trong mô hình nghiệp vụ hiện tại, **khóa học và lớp học là một aggregate `Course`**. Mỗi khóa chỉ đào tạo một cặp kỹ năng: `LISTENING_READING` hoặc `SPEAKING_WRITING`.

## Vị trí trong hệ thống

```mermaid
flowchart LR
    MAIN["Main Web<br/>Public & Student"] -->|REST + Bearer JWT| API["Spring Boot API<br/>localhost:8080"]
    ADMIN["Management Web<br/>Admin / Manager / Teacher / Admissions"] -->|REST + Bearer JWT| API
    API --> PG["PostgreSQL 16<br/>Business data"]
    MAIN --> AUTH["Supabase Auth"]
    ADMIN --> AUTH
    API --> AUTH
    API --> STORAGE["Local Storage hoặc<br/>Supabase Storage"]
    API --> EXT["Zoom / Email / AI services"]
```

- Frontend xác thực người dùng qua Supabase và gửi access token trong header `Authorization: Bearer <token>`.
- Backend xác minh JWT, áp dụng RBAC và xử lý toàn bộ nghiệp vụ.
- PostgreSQL là nguồn dữ liệu chuẩn cho dữ liệu vận hành.
- Supabase service-role key chỉ được sử dụng ở backend.

## Kiến trúc tổng thể

Mỗi domain là một module trực tiếp dưới package `com.theieltsspells` và thường gồm bốn lớp:

| Lớp | Trách nhiệm |
| --- | --- |
| `domain` | Entity, value object, enum, quy tắc và trạng thái nghiệp vụ |
| `application` | Use case, orchestration, transaction và DTO mapping |
| `infrastructure` | JPA repository, storage, email, Supabase, Zoom và adapter ngoài |
| `presentation` | REST Controller, validation đầu vào và HTTP response |

Luồng xử lý tiêu chuẩn:

```text
HTTP Request
  -> Presentation / Controller
  -> Application Service / Use Case
  -> Domain Rules
  -> Repository hoặc External Adapter
  -> Response DTO
```

Các module không truy cập trực tiếp repository hoặc JPA entity của nhau. Giao tiếp liên module đi qua application API công khai hoặc domain event. `ModularityTests` kiểm tra ranh giới này.

## Công nghệ sử dụng

| Thành phần | Công nghệ |
| --- | --- |
| Ngôn ngữ | Java 21 |
| Framework | Spring Boot 3.5 |
| Kiến trúc module | Spring Modulith 1.4 |
| REST API | Spring Web MVC |
| Validation | Jakarta Validation |
| Security | Spring Security, OAuth2 Resource Server, Supabase JWT |
| Persistence | Spring Data JPA, Hibernate |
| Database | PostgreSQL 16 |
| Migration | Flyway |
| API documentation | Springdoc OpenAPI / Swagger UI |
| Monitoring | Spring Boot Actuator |
| Email | Spring Mail |
| Test | JUnit 5, Spring Boot Test, Spring Security Test, Testcontainers |
| Build | Maven 3.9+ |
| Container | Docker, Docker Compose |

## Cấu trúc dự án

```text
the-ielts-spells-backend/
├─ src/
│  ├─ main/
│  │  ├─ java/com/theieltsspells/
│  │  │  ├─ academic/          # Khóa học, session, ghi danh, vòng đời học vụ
│  │  │  ├─ admissions/        # Lead và tuyển sinh
│  │  │  ├─ assignment/        # Bài tập và bài nộp
│  │  │  ├─ attendance/        # Điểm danh theo session
│  │  │  ├─ identity/          # Người dùng, học viên, nhân sự, lời mời
│  │  │  ├─ learninglibrary/   # Học liệu, file, media, bài tập mẫu
│  │  │  ├─ progress/          # Tiến độ và kết quả hoạt động
│  │  │  ├─ testing/           # Ngân hàng đề và Test Builder
│  │  │  ├─ cms/               # Nội dung công khai
│  │  │  ├─ curriculum/        # Lộ trình và nội dung đào tạo
│  │  │  ├─ notification/      # Thông báo
│  │  │  ├─ reporting/         # Báo cáo
│  │  │  ├─ writingevaluation/ # Đánh giá Writing
│  │  │  └─ shared/            # Security, config, web và thành phần dùng chung
│  │  └─ resources/
│  │     ├─ application.yml
│  │     └─ db/migration/      # Flyway migrations
│  └─ test/java/               # Unit và integration tests
├─ data/uploads/                # File local khi FILE_STORAGE_PROVIDER=LOCAL
├─ docs/                        # Tài liệu kỹ thuật và script hỗ trợ
├─ compose.yaml                 # PostgreSQL local
├─ Dockerfile
├─ .env.example
├─ AGENTS.md                    # Quy ước làm việc cho AI agent
└─ pom.xml
```

## Yêu cầu môi trường

- **Java Development Kit 21**.
- **Maven 3.9+** hoặc Maven tích hợp trong IDE.
- **Docker Desktop** và Docker Compose để chạy PostgreSQL local.
- Git.
- Một project Supabase để đăng nhập và kiểm thử endpoint được bảo vệ.

Kiểm tra:

```bash
java -version
mvn -version
docker --version
docker compose version
```

## Cài đặt và chạy local

### 1. Clone và vào thư mục backend

```bash
git clone <backend-repository-url>
cd the-ielts-spells-backend
```

### 2. Tạo file môi trường

**PowerShell**

```powershell
Copy-Item .env.example .env
```

**Bash**

```bash
cp .env.example .env
```

Cập nhật ít nhất cấu hình Supabase JWT và CORS trong `.env`. Không commit file này.

### 3. Khởi động PostgreSQL và Speech Runtime

```bash
docker compose up -d postgres speaches
docker compose run --rm speaches-model-init
docker compose ps
```

Lệnh `speaches-model-init` tải một lần hai model STT/TTS vào volume
`speaches-model-cache`; các lần chạy sau tái sử dụng cache này. Hãy để lệnh hoàn tất
trước khi khởi động backend lần đầu.

Nếu Windows dùng antivirus/proxy để kiểm tra HTTPS (ví dụ Avast Web Shield),
container Linux sẽ không tự tin cậy CA của Windows. Xuất **chỉ public CA** rồi chạy
Compose override; không tắt kiểm tra TLS:

```powershell
.\scripts\export-windows-ca-bundle.ps1
docker compose -f compose.yaml -f compose.windows-ca.yaml up -d --force-recreate speaches
docker compose -f compose.yaml -f compose.windows-ca.yaml run --rm speaches-model-init
```

Bundle sinh ra nằm trong `runtime/certs` và đã được bỏ khỏi Git. Trước khi mở
Part 2, đo độ trễ first/warm của cả TTS và STT:

```powershell
.\scripts\measure-speaches-latency.ps1
```

Probe chạy 5 mẫu, lưu báo cáo vào `runtime/metrics` và chỉ trả exit code `0` khi
warm p95 TTS không quá 5 giây và warm p95 STT không quá 10 giây. First request
được báo riêng để nhận diện thời gian nạp model, không bị trộn vào warm p95.
Đoạn tổng hợp mặc định chỉ kiểm tra runtime và không thể bật `part2Ready`. Cổng
Part 2 phải dùng một bản ghi WebM/WAV thật dài 60–120 giây, có accent mục tiêu:

```powershell
.\scripts\measure-speaches-latency.ps1 -InputAudioPath C:\path\to\part-2-sample.webm
```
Local Compose ép ONNX dùng CPU trong image `-cpu` thay vì thử CUDA rồi mới
fallback.

Container tạo database local với thông tin mặc định:

| Thuộc tính | Giá trị |
| --- | --- |
| Host | `localhost` |
| Port | `5432` |
| Database | `ielts_center` |
| Username | `ielts` |
| Password | `ielts` |

### 4. Chạy backend

```bash
mvn spring-boot:run
```

Khi ứng dụng khởi động, Flyway tự chạy các migration chưa được áp dụng.

### 5. Kiểm tra

- API base: [http://localhost:8080/api/v1](http://localhost:8080/api/v1)
- Swagger UI: [http://localhost:8080/swagger-ui](http://localhost:8080/swagger-ui)
- Health check: [http://localhost:8080/actuator/health](http://localhost:8080/actuator/health)

Để gọi endpoint bảo vệ trong Swagger, chọn **Authorize** và nhập access token Supabase theo dạng:

```text
Bearer eyJ...
```

## Cấu hình môi trường

Spring Boot tự đọc file `.env` ở thư mục gốc qua `application.yml`.

### Database và HTTP

| Biến | Ý nghĩa | Giá trị local gợi ý |
| --- | --- | --- |
| `DATABASE_URL` | JDBC URL PostgreSQL | `jdbc:postgresql://localhost:5432/ielts_center` |
| `DATABASE_USERNAME` | Tài khoản database | `ielts` |
| `DATABASE_PASSWORD` | Mật khẩu database | `ielts` |
| `PORT` | Cổng backend | `8080` |
| `PUBLIC_API_BASE_URL` | URL công khai tùy chọn của API dùng cho ảnh đại diện; gồm `/api/v1`. Nếu bỏ trống, backend trả đường dẫn tương đối ổn định. | `http://localhost:8080/api/v1` |
| `CORS_ALLOWED_ORIGINS` | Origin frontend được phép gọi API | `http://localhost:3000,http://localhost:5174` |

### Egress của Supabase trên trang quản trị

Thẻ Egress gọi `GET /api/v1/admin/dashboard/egress` khi mở trang, làm mới tổng quan hoặc bấm thẻ. Chỉ admin được gọi. Khai báo hai biến ở backend rồi khởi động lại dịch vụ.

- `SUPABASE_ORG_SLUG` lấy từ phần nằm giữa `/org/` và `/usage` trong địa chỉ trang Usage của tổ chức.
- `SUPABASE_MANAGEMENT_TOKEN` là [token quản lý](https://supabase.com/dashboard/account/tokens) giới hạn ở tổ chức đó, có quyền đọc `billing_read`. Không dùng khóa dự án, không lưu token trên frontend hoặc trong Git.

Backend chỉ đọc [kỳ và hạn mức](https://supabase.com/docs/reference/api/v2-get-organization-billing-subscription) cùng [lượng Egress đã dùng](https://supabase.com/docs/reference/api/v2-get-organization-usage-meter) của toàn tổ chức theo biến thể `uncached`. Hai API v2 đang ở giai đoạn Alpha. Thời gian hiển thị là lúc tải dữ liệu. Khi thiếu cấu hình (503) hoặc Supabase không trả dữ liệu hợp lệ (502), các chỉ số còn lại vẫn hoạt động.

### Supabase Auth

| Biến | Ý nghĩa |
| --- | --- |
| `SUPABASE_JWT_ISSUER` | Issuer của Supabase Auth |
| `SUPABASE_JWK_SET_URI` | Endpoint JWKS dùng xác minh chữ ký JWT |
| `SUPABASE_JWT_AUDIENCE` | Audience, mặc định `authenticated` |
| `SUPABASE_URL` | URL project Supabase |
| `SUPABASE_SERVICE_ROLE_KEY` | Khóa server-only cho thao tác quản trị |

> Không đưa `SUPABASE_SERVICE_ROLE_KEY` vào frontend, Git, log hoặc ảnh chụp màn hình.

Để đăng ký học viên trên Main Web hoạt động đầy đủ, migration `V002__supabase_jwt_role_hook.sql`
phải được áp dụng và `public.custom_access_token_hook` phải được bật tại
Supabase Dashboard > Authentication > Hooks. Endpoint xác thực
`POST /api/v1/auth/student/onboarding` tạo idempotent `profiles`,
`student_profiles` và role `STUDENT` sau khi Supabase đã xác thực người dùng.

### File storage

| Biến | Ý nghĩa |
| --- | --- |
| `FILE_STORAGE_PROVIDER` | `LOCAL`, `SUPABASE` hoặc `R2`; file cũ vẫn được đọc theo `storage_provider` đã lưu |
| `FILE_STORAGE_LOCAL_DIRECTORY` | Thư mục lưu file khi chạy local |
| `FILE_STORAGE_MAX_UPLOAD_BYTES` | Giới hạn upload do ứng dụng kiểm tra |
| `FILE_STORAGE_MAX_FILE_SIZE` | Giới hạn multipart cho một file |
| `FILE_STORAGE_MAX_REQUEST_SIZE` | Giới hạn toàn request multipart |
| `SUPABASE_STORAGE_BUCKET` | Bucket khi dùng Supabase Storage |
| `R2_ENDPOINT`, `R2_REGION`, `R2_BUCKET_NAME` | Endpoint Cloudflare R2, vùng ký S3 (`auto`) và bucket |
| `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` | Credential R2; chỉ đặt trong môi trường server nếu không dùng SSM |
| `R2_SSM_REGION`, `R2_ACCESS_KEY_ID_PARAMETER`, `R2_SECRET_ACCESS_KEY_PARAMETER` | Khi chọn `R2` và credential chưa đặt, backend đọc hai `SecureString` qua IAM role. Role cần `ssm:GetParameter` đúng hai path và `kms:Decrypt` khi gọi qua SSM. Mặc định là `ap-southeast-1` và `/the-ielts-spells/prod/R2_ACCESS_KEY_ID`, `/the-ielts-spells/prod/R2_SECRET_ACCESS_KEY`. |

Các file đang mang metadata `SUPABASE` tiếp tục được đọc từ Supabase; chỉ upload mới chuyển sang R2 sau khi đặt `FILE_STORAGE_PROVIDER=R2`. Trước khi bật trên production, áp dụng migration `V156__allow_r2_learning_resource_files.sql` bằng quy trình release hiện hành. Giữ bucket R2 private; backend trả signed URL ngắn hạn cho file R2.

### Lời mời nhân sự và email

| Biến | Ý nghĩa |
| --- | --- |
| `MANAGEMENT_APP_URL` | URL web quản trị dùng trong invitation link |
| `STUDENT_APP_URL` | URL Main Web dùng trong link kích hoạt sau thanh toán |
| `ADMIN_APPROVAL_EMAIL` | Email quản trị gốc |
| `MAIL_HOST`, `MAIL_PORT` | SMTP server |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Tài khoản SMTP hoặc app password |
| `MAIL_FROM` | Địa chỉ người gửi |
| `STAFF_INVITATION_MAIL_HOST`, `STAFF_INVITATION_MAIL_PORT` | SMTP riêng cho lời mời nhân sự; Gmail: smtp.gmail.com:587 |
| `STAFF_INVITATION_MAIL_USERNAME`, `STAFF_INVITATION_MAIL_PASSWORD` | Tài khoản gửi và App Password |
| `STAFF_INVITATION_MAIL_FROM` | Địa chỉ người gửi lời mời nhân sự |
| `STAFF_INVITATION_MAIL_AUTH`, `STAFF_INVITATION_MAIL_STARTTLS`, `STAFF_INVITATION_MAIL_SSL` | Mặc định true/true/false |

Nếu chưa kiểm thử email, có thể để trống cấu hình mail; các luồng gửi mail tương ứng sẽ không hoạt động đầy đủ.

### AI đa provider

Backend dùng `AiProviderRouter` để điều phối Gemini và NVIDIA theo từng loại tác vụ. Mỗi tác vụ có thứ tự provider, danh sách model và timeout riêng:

| Nhóm biến | Ý nghĩa |
| --- | --- |
| `AI_IMPORT_PROVIDERS`, `AI_CHAT_PROVIDERS`, `AI_QUIZ_PROVIDERS` | Thứ tự provider, ví dụ `GEMINI,NVIDIA` |
| `GEMINI_*_MODELS`, `NVIDIA_*_MODELS` | Danh sách model thử lần lượt cho import, chat và quiz |
| `AI_*_TIMEOUT_SECONDS` | Thời gian tối đa chờ một lần gọi theo loại tác vụ |
| `AI_MAX_RETRIES_PER_MODEL` | Số lần retry thêm cho lỗi timeout, mạng, 429 và 5xx |
| `AI_INITIAL_BACKOFF_MILLIS`, `AI_MAX_BACKOFF_MILLIS` | Khoảng backoff có jitter giữa các lần retry |
| `AI_CIRCUIT_FAILURE_THRESHOLD`, `AI_CIRCUIT_COOLDOWN_SECONDS` | Ngưỡng mở circuit và thời gian tạm bỏ qua route lỗi |

Router retry cùng model đối với lỗi tạm thời, sau đó chuyển model và provider. Model không tồn tại được bỏ qua; provider sai API key hoặc thiếu quyền bị tạm ngắt để request tiếp theo không tiếp tục chờ. Lỗi request 400/422 không được fallback vì thay provider không sửa được payload sai. Nếu toàn bộ route import thất bại, bộ phân tách offline vẫn được dùng và kết quả được đánh dấu bằng cảnh báo thay vì giả vờ AI đã thành công.

Không đặt API key trong frontend hoặc log. NVIDIA hosted endpoint thuộc chương trình thử nghiệm/phát triển; cần kiểm tra giấy phép và hình thức triển khai trước khi dùng production.

### Speech Runtime cho AI Speaking Examiner

Backend gọi Speaches qua API tương thích OpenAI để nhận dạng WebM/Opus và sinh giọng examiner. Image CPU được pin trong `compose.yaml`; model được lưu trong volume Docker để không tải lại sau mỗi lần khởi động.

| Biến | Ý nghĩa |
| --- | --- |
| `SPEECH_SERVICE_BASE_URL` | URL Speaches; local là `http://localhost:8000`, backend trong Compose dùng `http://speaches:8000` |
| `SPEECH_STT_MODEL` | Model Speech-to-Text |
| `SPEECH_TTS_MODEL` | Model Text-to-Speech |
| `SPEECH_TTS_VOICE` | Voice examiner |
| `SPEECH_CONNECT_TIMEOUT`, `SPEECH_READ_TIMEOUT` | Giới hạn kết nối và xử lý; dùng giá trị Duration như `3s`, `120s` |

#### Hugging Face Inference Providers

Để thay Speaches bằng Hugging Face mà không đổi API phiên thi, đặt `SPEECH_PROVIDER=huggingface` và cấu hình `HF_TOKEN` chỉ trong môi trường backend. Mặc định dùng STT `openai/whisper-large-v3-turbo`, TTS `hexgrad/Kokoro-82M` với voice `af_heart`; có thể thay qua `HF_STT_MODEL`, `HF_TTS_MODEL`, `HF_TTS_VOICE`. Router mặc định là `https://router.huggingface.co`. Token cần quyền gọi Inference Providers và tài khoản cần có credits hoặc bật thanh toán. Audio học viên sẽ được gửi tới Hugging Face và provider được định tuyến; không bật adapter trong production trước khi cấu hình token và chính sách đồng ý dữ liệu phù hợp.

## Database và migration

- PostgreSQL local dùng cho phát triển, thử migration và dữ liệu test.
- Hibernate được cấu hình `ddl-auto: none`; schema chỉ được quản lý bằng Flyway.
- Migration nằm tại `src/main/resources/db/migration`.
- Mỗi thay đổi schema phải tạo file mới theo mẫu `V###__short_description.sql`.
- Không chỉnh sửa migration đã chạy trên bất kỳ môi trường dùng chung nào.
- Không dùng `Flyway clean`, drop schema hoặc reset dữ liệu nếu chưa được cho phép rõ ràng.

Xem log database:

```bash
docker compose logs postgres
```

Dừng PostgreSQL nhưng giữ dữ liệu:

```bash
docker compose stop postgres
```

Xóa volume sẽ làm mất toàn bộ dữ liệu local, vì vậy không thực hiện trừ khi chủ động muốn reset môi trường.

## Kiểm thử và build

```bash
# Chạy test
mvn test

# Kiểm tra đầy đủ tương đương CI và ranh giới module
mvn verify

# Build JAR
mvn clean package

# Chạy JAR đã build
java -jar target/the-ielts-spells-backend-*.jar

# Build Docker image
docker build -t the-ielts-spells-backend .
```

## API và tài liệu kỹ thuật

### Yêu cầu tư vấn từ landing page

- `POST /api/v1/public/leads` không cần đăng nhập; trả `201 { "id": "<uuid>" }` sau khi lưu.
- Payload: `fullName`, `phone` (9–15 chữ số, có thể bắt đầu bằng `+`), `email` tùy chọn,
  `currentLevel` (`0-3.0`, `3.0-5.0`, `5.0-6.0`, `6.0+`), `targetBand` (0–9),
  `interestedProgram` (`stepping-stone`, `foundation-lr`, `sw-intensive`, `lr-intensive`), `notes` tùy chọn (tối đa 2.000 ký tự).
- Lead có nguồn `Website`, trạng thái `NEW`; nhân viên có quyền `admissions.lead.read` xem qua
  `GET /api/v1/admin/leads`. Khoảng trình độ tự khai được lưu riêng, không coi là điểm IELTS chính thức.
- Migration cộng thêm `V111__landing_consultation_details.sql` giữ nguyên lead cũ.
  Không có biến môi trường mới; frontend tiếp tục dùng `NEXT_PUBLIC_API_URL`.
- Kiểm thử: `mvn -Dtest=ConsultationIntegrationTests test` dùng PostgreSQL Testcontainers;
  hoặc chỉ định PostgreSQL thử nghiệm riêng bằng `-Dconsultation.test.jdbc-url=jdbc:postgresql://127.0.0.1:55439/postgres`
  với user `consultation_test`. Tuyệt đối không trỏ kiểm thử vào production.

- Mọi API chính sử dụng prefix `/api/v1`.
- Endpoint quản trị thường nằm dưới `/api/v1/admin/...`.
- Response phân trang sử dụng cấu trúc `PageResponse<T>`.
- UUID được dùng làm identifier; ngày giờ truyền qua API ở định dạng ISO-8601.
- Controller trả request/response DTO, không trả trực tiếp JPA entity.
- Swagger phản ánh contract đang triển khai và hỗ trợ Bearer JWT.

Khi thay đổi API được frontend sử dụng, cập nhật đồng thời DTO/enum bên frontend và chạy kiểm tra cho cả hai repository. Xem thêm [AGENTS.md](./AGENTS.md).

## Xử lý sự cố thường gặp

### Port 5432 đã được sử dụng

Kiểm tra PostgreSQL hoặc container khác đang chiếm cổng:

```bash
docker compose ps
docker ps
```

### Backend trả 401

- Kiểm tra access token còn hạn.
- Kiểm tra issuer, JWKS URI và audience đúng project Supabase.
- Đăng xuất và đăng nhập lại để lấy JWT mới sau khi đổi role hoặc JWT signing key.

### Backend trả 403

JWT hợp lệ nhưng tài khoản không có authority cần thiết. Kiểm tra role trong hệ thống và `@PreAuthorize` của endpoint.

### Frontend bị lỗi CORS

Đảm bảo `CORS_ALLOWED_ORIGINS` chứa đúng origin đang chạy, đặc biệt management web mặc định là `http://localhost:5174`.

### Flyway không khởi động

- Kiểm tra PostgreSQL đã healthy.
- Kiểm tra thứ tự/version migration không bị trùng.
- Không sửa checksum bằng cách chỉnh migration cũ; tạo migration mới để sửa dữ liệu/schema.

### Upload thành công nhưng không thấy file

- Với provider `LOCAL`, kiểm tra `FILE_STORAGE_LOCAL_DIRECTORY` và quyền ghi của process.
- Kiểm tra metadata đã được lưu vào PostgreSQL, không chỉ có file vật lý.
- Với Supabase Storage, kiểm tra bucket, service-role key và policy.

## Quy ước đóng góp

- Đọc [AGENTS.md](./AGENTS.md) trước khi thay đổi code hoặc giao việc cho AI agent.
- Kiểm tra `git status --short` và không ghi đè thay đổi đang làm dở.
- Thay đổi contract theo workflow backend-first, sau đó đồng bộ frontend.
- Chạy `mvn verify` trước khi bàn giao thay đổi backend có code.
- Không commit `.env`, file upload local, log, token hoặc credential.


## Reading: chấm cụm chọn nhiều và chế độ thi liên tục

Reading `POST /api/v1/student/reading/attempts/{id}/resume` nhận query tùy chọn `mode=EXAM|PRACTICE`. EXAM được lưu trong metadata của lượt SELF_PRACTICE, không thể đổi ngược bằng request PRACTICE; pause không thay deadline, resume sau hạn chấm EXPIRED. Phiên luyện tập vẫn tạm dừng được. Ngân sách không tự tăng/reset khi hết giờ; phép tính giờ dùng clock PostgreSQL thống nhất. Attempt DTO bổ sung `timerMode` và `elapsedSeconds` (thời gian hoạt động, không gồm pause).

Cụm MULTIPLE_ANSWERS được tách thành từng ô số trước chấm: lựa chọn đúng được một điểm, không đếm trùng, không lan sang cụm kế tiếp. API vẫn nhận cả `{value}` và `{values}`. Không tự chấm lại các lượt đã nộp trước bản sửa.

Khi xuất bản hoặc bắt đầu đề, materializer chuẩn hóa tọa độ evidence theo textContent UTF-16 của passage đã sanitize, giữ quote/đáp án/lời giải. Publish validation chặn quote không tìm được trong passage. Các khoảng cũ có thể tìm lại được sẽ sửa tại normalized evidence rows khi bắt đầu đề; không thay passage hoặc ID câu hỏi. Không thêm migration, biến môi trường hay thay đổi quyền.

Kiểm tra: `ReadingAutoGraderTests`, `ReadingEvidenceOffsetsTests`, `ReadingDraftValidatorTests`, `ReadingPublishGateIntegrationTest`, `ReadingQuestionTypeCompatibilityIntegrationTest` (57 test); PostgreSQL riêng, không dùng database vận hành để chạy fixture. Báo cáo regression VOL10: `../artifacts/reading-vol10-qa/`. Sau khi Student Portal chuyển sang public facade `StudentStreakService`, `ModularityTests` không còn báo dependency trực tiếp vào application type nội bộ của module AI mentor.

## Listening: thời lượng theo audio

Đề Listening tự luyện dùng `FULL_AUDIO` có thể chọn thời lượng gốc (40 phút), hoặc hết audio cộng 60/120 giây kiểm tra trước khi tự nộp. Trước khi phát, frontend gọi `POST /student/listening/attempts/{id}/listening-timing?audioSeconds=...&reviewSeconds=0|60|120`; lựa chọn được cố định trong metadata của lượt. Khi audio kết thúc, `POST /student/listening/attempts/{id}/listening-audio-finished` bắt đầu thời gian kiểm tra và chỉ xử lý một lần. Response bổ sung `listeningReviewSeconds`. Hai lệnh dùng quyền sở hữu lượt hiện tại, không áp dụng cho bài được giao. Không cần migration hay biến môi trường mới. Cần triển khai backend và frontend cùng đợt.
