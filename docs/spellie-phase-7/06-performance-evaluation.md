# Đánh giá hiệu năng cục bộ

## Phương pháp và phạm vi

Phiên đo 2026-12-17T02:38:29.195031+07:00 đến 2026-12-17T02:39:29.837186+07:00, rc5. Windows, 16 logical processors, RAM 16.52 GB; Java 21, ứng dụng giới hạn heap 512 MiB; PostgreSQL 16-alpine trong Docker, Hikari pool quan sát 5 connections. Máy có các tiến trình người dùng khác; không coi tài nguyên máy là dành riêng cho benchmark.

Client Python gửi HTTP loopback thật tới Spring và PostgreSQL disposable. Dữ liệu: một bài Reading tổng hợp hai câu đã nộp, một sai/một đúng; owner học viên đã có dữ liệu, owner thiếu dữ liệu và Personal owner riêng. Provider HTTP cục bộ trả nội dung/frames cố định, không có commercial inference. Metrics controller, DataSource wrapper và fake JWT chỉ nằm trong test source, không có trong production JAR.

Bảy operation được đo: context options, conversation list (size=10), conversation history, analysis 30 ngày, adaptive profile, KC và usage. Mỗi operation có 5 probe serial, sau đó đọc trộn tải 1 → 10 → 25 VU, mỗi mức 4 giây cộng thời gian drain. Không có warm-up chuẩn hóa ngoài việc JVM đã chạy recovery và 35 probe đầu; không có steady-state soak test. Ngưỡng dừng tăng tải đọc: lỗi bất thường >20%, heap >95%, hoặc pool awaiting >20. Không chạm ngưỡng trong phiên này.

Controlled load chạy lần lượt 1 rồi 10 VU, mỗi VU ba bước: plain stream, native read, cancel; chỉ ba tài khoản và per-owner concurrency=2 để quan sát quota. Daily budget được tăng trong fixture, không thay production config. SSE được đọc thật; TTFT tính từ trước POST message đến delta đầu đọc được, bao gồm mở/replay SSE, không phải latency provider riêng.

## Kết quả đọc backend

| VU | Samples | Giây | RPS | p50 ms | p95 ms | p99 ms | Lỗi HTTP | JDBC execute | CPU giây |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 53 | 4.013 | 13.206 | 63.547 | 166.59 | 185.214 | 0 | 516 | 10.234 |
| 10 | 208 | 4.225 | 49.23 | 166.452 | 437.422 | 523.63 | 0 | 2076 | 20.297 |
| 25 | 336 | 4.247 | 79.114 | 257.683 | 600.859 | 835.546 | 0 | 3380 | 17.172 |

CPU giây là tổng CPU process, có thể lớn hơn wall-clock khi dùng nhiều core; không phải % CPU toàn máy. Đây là tổng các endpoint trong workload, không phải latency của từng endpoint. Percentile nội suy trên sample đã lưu; số mẫu và thời gian nhỏ nên p99 không ổn định.

## Probe và database

| Operation | Samples | p50 ms | p95 ms | JDBC execute/sample |
|---|---:|---:|---:|---:|
| context-options | 5 | 88.058 | 189.814 | 5.0 |
| conversation-list | 5 | 51.714 | 135.983 | 2.0 |
| conversation-history | 5 | 102.055 | 190.095 | 11.0 |
| learning-analysis | 5 | 57.502 | 277.314 | 8.0 |
| adaptive-profile | 5 | 92.806 | 144.128 | 21.0 |
| knowledge-component | 5 | 62.993 | 93.778 | 18.0 |
| usage | 5 | 20.969 | 40.312 | 5.0 |

JDBC counter đếm lời gọi execute* thực tại Statement/PreparedStatement; batch là một execute, không phải số row. Probe serial đọc số delta giữa hai lần snapshot metrics. Tổng controlled load còn chứa polling generation, SSE authorization/freshness guards và background reconciliation; không quy toàn bộ thành một query endpoint hoặc N+1.

Source review: các danh sách/analysis có giới hạn mẫu và owner scope; context phải recheck release/enrollment/active attempt để không replay dữ liệu bị thu hồi. Adaptive profile/KC có 21/18 execute trên fixture nhỏ, cần profiling với cardinality lớn trước production. Bài đo này chưa chạy EXPLAIN/ANALYZE, pg_stat_statements hay nhiều kích thước dữ liệu; **chưa chứng minh không có N+1**, hiệu quả index hoặc query plan ở production. Không thêm index/migration/cache làm yếu freshness chỉ từ một fixture. Nếu p95 lớn ở staging, xác định query/time trước khi chọn batch/projection/index đúng module.

## Controlled AI software workload

| VU | Samples | Giây | p50 ms | p95 ms | p99 ms | Hoàn tất đúng source | Hủy hợp lệ | Quota rejection | Lỗi bất thường sau phân loại | TTFT p50 / p95 ms |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 3 | 5.971 | 2397.778 | 3049.767 | 3107.721 | 2 | 1 | 0 | 0 | 2669.472 / 2942.539 |
| 10 | 30 | 37.794 | 7906.817 | 27580.061 | 27753.855 | 18 | 10 | 2 | 0 | 9087.924 / 27127.297 |

**Hiệu chỉnh bộ phân loại:** raw `performance.json` đánh dấu 1/10 cancellation là lỗi vì đòi `actualSource` luôn có. Kiểm tra actual generation thấy tất cả đã CANCELLED; hủy trước chọn credential có source=null là đúng. `classification.json` lưu phương pháp, raw SHA-256 và từng sample; raw run không bị sửa. Không dùng cancellation source=null làm bằng chứng đã dùng credential đúng. Hai generation FAILED/SYSTEM_QUOTA_EXCEEDED ở 10 VU được giữ là quota rejection, không cộng vào completed. Tổng completed có source đúng 20, cancel 11, quota 2; không có source khác được quan sát trên completed.

p95 controlled ~27.6 giây tại 10 VU, pool snapshot cuối 5 active/3 awaiting: có độ trễ đáng kể trong môi trường này. Không đủ bằng chứng kết luận latency đạt mục tiêu tương tác; không có SLA đã định để chấm pass latency. Đây là giới hạn P2/cần staging profiling trước vận hành, không được giấu trong tỷ lệ “100% thành công”.

## Tài nguyên và giới hạn

- readLevels, 1 VU: heap cuối 246.3/512 MiB; pool active/idle/total/awaiting=0/2/2/0; JDBC=516; provider calls=0.
- readLevels, 10 VU: heap cuối 296.7/512 MiB; pool active/idle/total/awaiting=0/5/5/0; JDBC=2076; provider calls=0.
- readLevels, 25 VU: heap cuối 309.6/512 MiB; pool active/idle/total/awaiting=0/5/5/0; JDBC=3380; provider calls=0.
- controlledLevels, 1 VU: heap cuối 399.6/512 MiB; pool active/idle/total/awaiting=1/4/5/0; JDBC=907; provider calls=3.
- controlledLevels, 10 VU: heap cuối 382.5/512 MiB; pool active/idle/total/awaiting=5/0/5/3; JDBC=16131; provider calls=26.

Đây là snapshot trước/sau, **không phải peak** heap/CPU/pool. Docker PostgreSQL đo sau tải: 118.3 MiB và CPU 0.00% tại thời điểm snapshot; không phải đỉnh hay trung bình trong tải. Raw Docker metrics ở `rc5-performance/postgres-after-load.json`.

50/100 VU, dữ liệu lớn, multi-node, mạng thật, commercial load, mobile/device load và soak test: **NOT_RUN**. Máy 16 GB đồng thời có tiến trình người dùng; dừng ở 25 read VU và 10 controlled VU là lựa chọn phạm vi thực nghiệm, không suy ra capacity. Không thay timeout sản phẩm hoặc tăng retry để làm đẹp kết quả. Commercial smoke không chạy do chưa được cấp quyền chi phí. No production SLA/capacity/quality claim.

Binding: toàn bộ backend rc5 đo tải byte-identical backend rc6 theo `logs/component-evidence-binding.json`; không gọi đây là lượt đo full-stack rc6 mới.
Dữ liệu gốc: `../../../.qa/spellie-phase7/rc5-performance/`; script tái lập `local_load.py`, harness `Phase7QaServerTests`, metrics `Phase7JdbcMetrics`. Chỉ chạy với ready.json fixture=phase7-disposable/port3362.
