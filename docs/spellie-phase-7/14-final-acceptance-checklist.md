# Checklist để chủ dự án quyết định nghiệm thu

Tình trạng hồ sơ kỹ thuật: các kiểm tra phần mềm liệt kê đã đạt; chờ chủ dự án xem xét. Đây không phải chữ ký nghiệm thu hoặc quyền triển khai.

## A. Development Acceptance

- [x] Full `mvn verify` trên rc6, không Surefire/source filters; JAR tạo thành công; detected 1456, executed 979, passed 979, failed 0, error 0, skipped 477.
- [x] Main/Management typecheck/unit/build; Flutter analyze/full tests/normal-entry APK có kết quả thực.
- [x] Browser regression và bổ sung responsive/Mentor có báo cáo theo identifier.
- [x] Rủi ro public LLM mitigation default off; input/network bounds và error redaction có kiểm thử.
- [x] Recovery actual owned child-JVM giữ partial/receipt và duplicate=0; giới hạn được ghi rõ.
- [x] Có baseline, RTM, quality dataset, performance/security/recovery và giới hạn.
- [ ] Chủ dự án xác nhận phạm vi, source/version và không có P0/P1 chưa xử lý ảnh hưởng nghiệm thu; ký quyết định.

## B. Thesis Demonstration Readiness

- [x] Có các luồng UI đã chạy và ảnh thật; không lấy mockup làm runtime evidence.
- [x] Có dữ liệu tổng hợp hợp lệ, scenario script và trả lời phản biện trong `13`.
- [x] Phân biệt provider fixture với commercial quality; không tuyên bố tăng band.
- [x] Có nội dung Markdown Chương 1–5 và mapping ADVISOR/REPORT thứ cấp; Word Final chưa bị sửa.
- [ ] Tác giả/giảng viên duyệt Word, rubric gốc, đóng góp cá nhân và bản demo; diễn tập trên máy bảo vệ.

## C. Production Readiness — chưa đủ điều kiện

- [ ] Provider eligibility, terms/region/retention, age/legal/guardian review nếu áp dụng.
- [ ] Explicit commercial cost authorization; exact provider/model/structured/native/media smoke.
- [ ] Production IdP/JWK/issuer/audience và HTTPS validation.
- [ ] KMS/secret rotation drill, access controls, backup retention/restore.
- [ ] Consent/data deletion/export/retention policy được phê duyệt và kiểm chứng.
- [ ] Staging realistic load, query plans/cardinality, SLA và capacity.
- [ ] Distributed admission/usage accounting review; public LLM giữ off đến khi governance đầy đủ.
- [ ] Monitoring, alert thresholds, on-call và unknown-write reconciliation drill.
- [ ] Production recovery/RPO/RTO/binary rollback compatibility và restore backup đã thử.
- [ ] Operational security review, release approval và deployment authorization riêng.

Không có thao tác deploy, migration production, kích hoạt provider, giao dịch tài chính hay thay đổi luồng invoice/payment/SePay trong checklist này.
