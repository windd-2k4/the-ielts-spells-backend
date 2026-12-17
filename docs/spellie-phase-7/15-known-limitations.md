# Giới hạn và điều kiện chưa được kiểm chứng

## Phân biệt các loại bằng chứng

Whole-source backend: PASSED; browser tổng hợp: PASSED. Mỗi trạng thái và từng identifier nằm trong `03-verification.json`; không suy ra PASSED cho bước chưa chạy. Development/demo cần chủ dự án xem xét, không tự nghiệm thu. Không deploy production.

UI-01 (P2, observed): ở ảnh Tutor 768×1024, thanh điều hướng cố định che một phần dòng gợi ý/quota ở chân trang. Composer và Send vẫn thao tác được; chưa kết luận toàn bộ giao diện đạt pixel-perfect. Không sửa CSS ngoài phạm vi candidate đã chốt.

1. Commercial provider smoke: NOT_RUN do chưa có explicit cost authorization. Không đọc hoặc dùng real private keys. Exact provider/model/media/tool commercial capability và điều khoản/vùng xử lý dữ liệu chưa được xác nhận bằng phiên chạy này.
2. Chuyên gia IELTS/learning-outcome study: NOT_RUN. Dataset 63 tình huống chuẩn bị; actual response/model version/quality score/reviewer null. Không có quality/evidence-reasoning/tool-choice accuracy rate hoặc band-improvement claim. Software evidence reference/offset chỉ chứng minh định dạng/quyền/nguồn theo assertions.
3. Hybrid server LLM source coverage là 11/13 sites. Hai public legacy bị tắt mặc định; bật lại sẽ mở lại gap. Public network guard chỉ mỗi process, không anonymous/distributed provider quota, không per-IP fairness. Không tạo fake guest/student.
4. Performance chỉ loopback, dữ liệu nhỏ, tải đọc 4 giây/mức, controlled fake provider. p95 controlled khoảng 27.6s tại 10 VU và pool chờ là giới hạn thực tế. Không có SLA/capacity verdict, soak, 50/100 VU, cardinality scaling hoặc EXPLAIN/pg_stat_statements. Metrics heap/pool là snapshot, không peak.
5. Actual child-JVM kill/restart đạt với database còn sống; chưa kill tại unknown-write commit point, mất database/đĩa, restore backup, failover đa node hay rollback binary production. Fixture unknown-state không thay các phép thử đó.
6. Browser dùng synthetic JWT và auth/portal shell, provider HTTP local. Không kiểm định Supabase production signature/issuer/audience, SSO/login/logout toàn hệ thống hoặc mọi payload injection thương mại. Source review/generic untrusted-context assertions không phải chứng minh model chống mọi injection.
7. Flutter web shell dùng production widgets/API client và test identity, APK normal-entry build riêng. Physical Android/iOS, device network/audio permissions và commercial Mentor/Quick Speaking trên thiết bị chưa được kiểm chứng. Xem device inventory thực tế trong logs, không suy build thành runtime pass.
8. Official Writing/Speaking/Placement/Import có server integration/worker E2E; chưa có một continuous browser script đi tất cả official flows. Đây là mức coverage khác với UI Tutor/tool workflows.
9. Retention/deletion/export policy, KMS/keyring rotation drill, backup retention/restore, HTTPS, monitoring/on-call và production security review là gates chưa hoàn tất. Không tự chạy purge, drop SQL, Flyway repair hoặc financial reconciliation.
10. `rc6` là snapshot dirty/untracked có hash, không phải clean Git release commit. Các thay đổi đồng thời trong original worktrees được giữ nguyên và ghi riêng trong `02`. Những gì phát sinh sau capture không được gán kết quả rc6. Các candidate/compile failures trước rc6 được giữ, không tính vào full final run.
11. Bản rubric ADVISOR/REPORT hiện có là mapping thứ cấp; chưa có đủ mô tả mức điểm REPORT gốc. Không tự chấm điểm; chưa sửa/duyệt Word Final.

## Phân loại còn mở

PERF-01 (P2): latency và số JDBC execute cần staging profiling trên dữ liệu thực tế được phép. Production gates thiếu bằng chứng không được tự quy thành “không có rủi ro”. Không có failure/error trong full backend rc6; những nhóm chưa chạy không được hạ mức hoặc tính là đạt. Hai legacy public LLM cần giữ default disabled.

Không mở thêm Phase, tool P1, scoring/mastery/FSRS algorithm hoặc financial workflow để giải quyết các giới hạn này.
