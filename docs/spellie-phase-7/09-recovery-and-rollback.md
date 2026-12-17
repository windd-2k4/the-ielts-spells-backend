# Recovery, rollback và vận hành

## Minh chứng đã thực thi

`../../../.qa/spellie-phase7/rc5-host/recovery.json` ghi thời điểm, PID và kết quả của phép thử **dừng JVM thật**. `Phase7QaServerTests#serveLearningTools` tạo database PostgreSQL dùng một lần; `Phase7RecoveryProcess` là tiến trình con do chính phép thử sở hữu, không phải IDE, Docker Desktop hay dịch vụ người dùng.

1. Xác nhận một preview lưu từ bằng owner service thật và lưu receipt bền vững.
2. Khởi động JVM con, tạo generation qua HTTP thật, chờ delta được lưu.
3. Dừng cưỡng bức đúng Process vừa tạo; khởi động JVM mới với cùng database và cùng migrations đóng băng.
4. Xác nhận lại receipt qua HTTP: `SUCCEEDED`, số tài nguyên trùng **0**.
5. Chờ cửa sổ stale **90 giây thực**; generation thành `INTERRUPTED`, partial còn nguyên, reservation `EXPIRED`. Không sửa timestamp để mô phỏng thời gian.

Kết quả: **PASSED** trên rc5; từng input backend được đối chiếu byte-identical với rc6 trong `component-evidence-binding.json`. Đây là minh chứng riêng của cùng phiên bản backend, không phải chạy lại process kill dưới nhãn rc6. Đây là phục hồi JVM với database còn sống. Không phải thử mất PostgreSQL, mất ổ đĩa, failover đa node, restore backup production, hoặc kill tại thời điểm chưa rõ write đã commit hay chưa. Kịch bản `toolExpiredCancelledAndUnknownExecutingOutcomesNeverExecuteAutomatically` chỉ dùng fixture trạng thái và phải được đọc riêng với kết quả full verify trong `03-verification.json`.

## Runbook khi gặp generation treo

1. Ghi generation/request ID, trạng thái, thời điểm heartbeat và usage reservation; chỉ dùng metadata được phân quyền. Không chép prompt, key, audio, essay hoặc ciphertext vào ticket/log.
2. Dừng nhận công việc mới bằng kill switch/rollout của đúng feature trong giao diện quản trị hiện có. Thay đổi này cần quy trình vận hành của môi trường, không chạy tự động từ tài liệu.
3. Kiểm tra owner process, lease và trạng thái provider. Không replay POST inference chỉ để “xem đã chạy chưa”; đọc generation/events/receipt đã lưu.
4. Đợi cơ chế stale/reconciliation hiện hữu. Token usage chưa biết vẫn là unknown/null, không tự quy đổi thành 0. Đối chiếu reservation và usage theo request ID; không sửa sổ tài chính.
5. Với action `EXECUTING` chưa rõ kết quả: đọc receipt và tài nguyên đích bằng quyền owner; không tự chạy lại action hoặc tạo proposal thay thế. Ghi người xác minh, kết quả truy vấn và quyết định thủ công. Chỉ retry theo trạng thái/command được thiết kế cho action đó.
6. Chỉ mở lại feature sau khi lỗi được xác định, kiểm thử trên staging và có người vận hành chịu trách nhiệm.

## Rollback cấu hình và phiên bản

Tắt rollout Personal giữ kết nối/preference/lịch sử đã lưu; request Personal tiếp theo phải bị chặn theo policy, không âm thầm tiêu System. Official assessment, import và operations vẫn System. Tắt riêng `app.dictionary.public-online-enabled` để dừng network public; giữ DB/cache dictionary. Mặc định `app.dictionary.public-ai-fallback-enabled=false`; không bật hai caller legacy này để né coverage gap.

Trước rollback ứng dụng: lưu version, hash artifact, cấu hình không chứa secret và trạng thái migrations; sao lưu bằng quy trình DBA; xác minh tương thích schema với bản chạy trước. Không tự chạy Flyway repair, downgrade SQL hoặc restore đè dữ liệu. Rollback cấu hình đã được kiểm tra bằng integration/browser khi có kết quả tương ứng; rollback binary và restore production **NOT_RUN**.

## Secret, retention và production gates

Encryption keyring cần KMS/secret manager riêng, least privilege và khả năng giải mã lịch sử khi rotate. Không xoá key cũ trước khi chuyển ciphertext có kiểm chứng; không ghi key vào `.env` mẫu, URL, frontend bundle hay screenshot. Trước mở production cần HTTPS, exact provider/model/data-class approvals, cơ sở pháp lý/độ tuổi, consent có version, hợp đồng lưu trữ và vùng dữ liệu, và quy trình thu hồi/xoá/export dữ liệu.

Đề xuất chính sách cần chủ dự án phê duyệt, **chưa được áp dụng**: quy định thời hạn riêng cho nội dung hội thoại, evidence snapshot, usage metadata và action receipt; xác định dữ liệu nào giữ phục vụ chống trùng/kiểm toán sau khi người dùng xoá hội thoại. Không coi việc xoá hội thoại là xoá tài nguyên học tập đã xác nhận. Backup phải có lịch thử restore, RPO/RTO đo thực, người trực và giới hạn quyền truy cập.

Monitoring cần cảnh báo generation stale, reservation không kết thúc, pool chờ, quota/429, 401 theo credential version, tool unknown outcome, tỷ lệ lỗi decoder và authorization denial. Log chỉ metadata đã redaction. Ngưỡng/SLA, distributed limits, production backup/restore, key rotation drill và on-call **chưa được xác minh**. Không có lệnh deploy hoặc thao tác tài chính trong Phase 7.

## Rà soát migration V137–V151

Hash từng SQL thuộc baseline nằm trong `02-release-baseline.json`. Phase 7 không sửa migration đã áp dụng và không tạo migration mới. `FlywayMigrationIntegrityTest#migrationsApplyCleanlyAndAreIdempotent` chạy toàn bộ resource migrations trên PostgreSQL disposable, validate checksum và migrate lần hai phải bằng 0; trạng thái chính xác xem `03-verification.json`. Những learning integration dùng bootstrap phi tài chính giữ nguyên danh sách loại V35–44/V87; không nhầm nhóm đó với kiểm tra full migration chain riêng.

| Migration | Điều đã rà soát | Hệ quả compatibility / vận hành |
|---|---|---|
| V137 | AI configuration, provider approval, encrypted connection, preferences, reservations/attempts/audit; official constraint System-only | Global enable/provider approvals mặc định off. Không provision tài khoản provider. Giữ keyring cho dữ liệu cũ |
| V138 | Conversations/messages/generations/events; unique active generation và request identity | Trạng thái/sequence durable để replay. Không assume binary cũ hiểu mọi context/action mới |
| V139 | Context reference và generation source digest/consent/blocks | Nguồn bị thu hồi vẫn cần recheck khi replay; snapshot không phải quyền vĩnh viễn |
| V140 | Learning-data approval tách ordinary chat | Mặc định false; phải review rõ trước khi truyền nội dung học tập |
| V141 | Version policy frequency-priority đã tồn tại trước Phase 7 | Không đổi công thức/tham số hoặc rewrite lịch sử; retain version để giải thích provenance |
| V142 | Bounded action arguments/snapshots/preview, confirmation/lease constraints, unique write/confirmation/proposal identities, tool inference rounds | Chỉ bốn write allowlisted. Durable receipt/audit cần giữ theo retention được duyệt; không auto retry unknown execution |
| V143 | Forward FK generation link khi conversation bị xoá | Tài nguyên học tập đã tạo và receipt không bị “undo” khi xoá hội thoại; hồi quy có test riêng |
| V144 | Feature rollout mặc định off, exact model/data capability và 30-day consent; real profile staff accounting | Staff dùng profile thật, không cần student giả. Binary rollback phải hiểu staff usage/provenance; không ép FK giả |
| V145 | Server-authored assessment job context và budget phù hợp evaluator hiện hữu | Consent/key/origin cần đọc lại lúc thực thi; không dùng snapshot consent vĩnh viễn |
| V146 | Nullable ai_access JSON trên evaluation | Metadata, không thay điểm/rubric/publication. Null của lịch sử không được suy thành đã có Personal provenance |
| V147 | System pool, concurrency và official reserved allocation | Mặc định pool disabled; không tương đương hạn mức/balance của provider |
| V148 | Nullable retry_index | Historical retry index unknown, không quy thành 0; mỗi actual inference có reservation riêng |
| V149 | Official placement binding/backfill theo existing owned references | Binding server độc lập display link. Trước production rà dữ liệu lịch sử; không tự tái phân loại/ghi lại điểm |
| V150 | System source/day/active reservation indexes | Không drop index hoặc thay query sau một microbenchmark; query plan/cardinality lớn chưa đo |
| V151 | Zoom connection/session room migration do thay đổi đồng thời, đã có trong rc5 | Giữ nguyên source. Chỉ xác minh build/migrations và tests hiện có; không coi đây là tính năng do Phase 7 triển khai |

Forward migrate/validate trên disposable database không chứng minh restore backup production hoặc compatibility với mọi binary trước. Nếu rollback không chắc tương thích, tắt feature bằng cờ hiện hữu rồi forward fix có review; không drop bảng, xoá lịch sử, Flyway repair hoặc sửa SQL đã áp dụng để ép chạy.
