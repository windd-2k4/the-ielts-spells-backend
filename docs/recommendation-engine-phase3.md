# Engine đề xuất, micro và khóa giáo viên

Ghi chú tích hợp repo chính ngày 17/12/2026: projection/fallback Adaptive dùng V152. V142 trong báo cáo nghiệm thu worktree là tên lịch sử; V142 của repo chính thuộc AI/Spellie và được giữ nguyên. Chưa chạy migration này lên database từ xa.

Hiện trạng source sau 4b; chưa deploy. [Luồng tổng thể/API/bảng](adaptive-learning.md), [vận hành và giới hạn phát hành](adaptive-release-checklist.md).

## Policy hiện dùng

`ADAPTIVE_RECOMMENDATION_VERSION=priority-frequency-v2` chọn policy V152. V141/priority-frequency-v1 và V136/priority-v1 giữ nguyên để đối chiếu/rollback. Policy bất biến; đổi tham số phải tạo version mới, không sửa hàng hoặc migration cũ. Version policy đề xuất độc lập với version số học mastery.

V2 tần suất giữ trọng số đã quan sát của v1, đổi fallback cho dạng chưa có từ 1 sang **0,102506**, mức thấp nhất quan sát (SHORT_ANSWER). Nguồn: [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md). Đây là lựa chọn thận trọng khởi đầu, không phải tần suất đã đo của dạng chưa gặp.

Snapshot: 11 phiên bản Reading hiện xuất bản, 439 câu, 15 dạng, công thức count × 15 / 439. Chỉ dùng current_published_version_id/PUBLISHED; không cộng draft/revision cũ. Bảng đầy đủ ở [báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md). Đây là **tần suất dữ liệu hệ thống, không phải mức tác động đã đo lên band**; publish mới không tự đổi trọng số.

Môi trường nguồn đã được xác minh bổ sung là project dùng cho production/shared production, bằng đối chiếu cấu hình và bundle công khai, không kết nối lại DB trong 4b: [bằng chứng môi trường](D:/KLTN/artifacts/phase4b/snapshot-environment-verification.json). Không dùng lại kết nối snapshot cho các việc khác. Chuỗi source policy v2 giữ cả câu mô tả fallback v1 kế thừa; giá trị vận hành v2 là defaultImpact và câu chú thích mới cuối chuỗi, không phải mức 1 cũ.

## Xếp hạng và reason

- Dưới 2 câu trả lời có chấm/ánh xạ: Chưa đánh giá; không dùng prior nội bộ làm điểm yếu.
- Từ 2 đến dưới ngưỡng xác nhận mặc định 5: Sơ bộ; weakness=0, explorationBonus=0,25 × impact. Không dùng mastery cao của nhóm này để gắn Đạt ngưỡng.
- Đủ bằng chứng, mastery dưới 0,75: priority=(1−mastery) × impact.
- Đủ bằng chứng, mastery từ 0,75: priority=0,25 × min(days/14,1); không cộng ôn cho kiến thức chưa đạt/sơ bộ. Danh sách dueReview chỉ đưa vào khi tới hạn reviewAfterDays.

Các mốc trên là tham số/quy tắc khởi đầu theo [báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md) và [2b](D:/KLTN/artifacts/mastery-2b/verification.md), không phải kết quả hiệu chuẩn. Impact một kiến thức là trung bình trọng số dạng câu theo bằng chứng đã gặp. Days là ngày lịch Asia/Ho_Chi_Minh từ lần gặp gần nhất, kể cả câu bỏ trống; không âm. Hòa điểm theo component code; chỉ điểm dương mới đề xuất. Quan hệ tiên quyết/hỗ trợ không tham gia rank hoặc khóa.

Engine dùng đúng MasteryKernel v2 kể cả khi cấu hình projection hồ sơ về v1. State/decision lưu version đã dùng, không trộn trước/sau của hai version. reasonDetails chụp component, mastery/version, evidenceSupportScore/Level, evidenceCount/assessmentStatus, daysSincePractice, weakness/impact/review/exploration/priority, reviewReason, policyVersion, skippedContent, teacherReason. UI tạo câu giải thích từ cấu trúc này; Main chỉ hiển thị độ chắc chắn Thấp/Vừa/Cao, Management giữ số kỹ thuật. Reason lúc quyết định không tự đổi theo evidence về sau.

## Refresh gần no-op

V152 lưu projection v2 trong adaptive_rank_projections, revision evidence/mapping/content và refresh_key. Sau lần dựng đầu, không có thay đổi thì không replay raw evidence/kernel hoặc ghi lại state/decision/run timestamp. Luôn xét khóa còn hiệu lực và attempt đang làm trước fast path; hết hạn khóa được xét lại khi mở/quay về Hôm nay.

Evidence hoặc mapping đổi làm mất hiệu lực projection số học; content đổi chỉ cần xét lại lựa chọn. Đổi ngày theo giờ Việt Nam, policy/quy tắc đủ bằng chứng hoặc trạng thái bài ưu tiên cũng làm xét lại. Recalculate chủ động không bị fast path bỏ qua. [Báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md) ghi test ba lần POST journey/refresh không replay/ghi lại và kiểm tra invalidation; chưa có benchmark latency/tải production.

## Chọn nội dung và hoàn tất

Chọn trọn nhóm câu Reading đã xuất bản có ánh xạ phù hợp, giữ passage và ngân hàng lựa chọn. Ghi practice_plan gồm version/group/câu/thời lượng; không clone đề hoặc dùng builder draft. Không có mapping/nội dung thì ghi NO_ACTIVE_MAPPING hoặc NO_PUBLISHED_MAPPED_GROUP vào skippedContent rồi thử kiến thức kế tiếp. Hết nội dung trả NO_CONTENT; trạng thái khác gồm READY, NO_EVIDENCE, NO_PRIORITY, LOCKED, DISABLED. Endpoint recommendation legacy trả 204 khi trống, không thay thế selection status.

Attempt SELF_PRACTICE có adaptive_recommendation_id và test_attempt_question_selections riêng. Chỉ giao/lưu/chấm các câu trong nhóm đã pin; không tính những câu khác của đề nguồn là bỏ trống. Cùng recommendation start/resume cùng attempt. Testing kiểm tra lại đề xuất bản/quyền/plan khi bắt đầu, từ chối đáp án ngoài nhóm. Chỉ COMPLETED khi attempt gắn đúng chủ đã nộp, chấm server (GRADED/EXPIRED); accept/start không hoàn tất. Micro không làm placement và không tạo band từ điểm nhóm câu.

Thời lượng trong plan là ước lượng vận hành theo nhóm câu, không phải độ khó hoặc thời gian học tối ưu đã hiệu chỉnh. Nguồn luồng micro: [báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md), [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md).

## Khóa giáo viên

API scoped tại /admin/courses/{courseId}/adaptive-learning/learners/{learnerId}/overrides: GET context/lịch sử, POST tạo, POST /{id}/cancel hủy. Cần test.assignment.manage theo đúng khóa và enrollment ACTIVE. Tạo bắt buộc contentMappingId, reason, lockedUntil tương lai; hạn tối đa lấy ADAPTIVE_OVERRIDE_MAX_DAYS (mặc định 30 theo [báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md)). Hủy sớm bắt buộc reason; lưu actor/thời điểm/lý do. Response hủy hiện là HTTP 200 với JSON cancelled=true theo [báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md).

Hiện mỗi học viên chỉ có một ACTIVE, vì vậy khóa chặn toàn bộ lựa chọn tự động cho học viên, không chạy song song một đề xuất khác cho kiến thức khác. Recalculate vẫn tính năng lực nhưng giữ bài khóa; bài đã bắt đầu được giữ đến nộp. Hết hạn xét trên refresh/grade, không có timer production mới. Hủy cho engine xét lại, không xóa attempt đang làm. Advisory transaction lock và unique ACTIVE bảo vệ tạo đồng thời/đồng bộ lặp.

## Mô phỏng và rollback

Mô phỏng UI và engine dùng cùng kernel số học; script ngoại tuyến ở scripts/mastery-simulation gọi code Java test. [Báo cáo ngoại tuyến](D:/KLTN/artifacts/phase3/frequency-simulation/engine-report.md) chỉ đo tuân thủ chính sách với năng lực/đáp án giả lập, không chứng minh hiệu quả học hay tăng band.

Quay về policy cũ bằng ADAPTIVE_RECOMMENDATION_VERSION=priority-frequency-v1 hoặc priority-v1 trong app hiện tại; giữ schema và lịch sử. ADAPTIVE_MASTERY_VERSION chỉ chọn số học mastery; không tự đổi policy đề xuất. Policy đề xuất mặc định priority-frequency-v2 được chọn riêng bằng ADAPTIVE_RECOMMENDATION_VERSION; engine xếp ưu tiên hiện vẫn tính mastery v2. **Không quay toàn bộ app cũ sau khi đã có dữ liệu micro, kể cả bài đã nộp**: cần code hiểu selections để giao bài, chấm, đọc kết quả/lịch sử đúng. Không khôi phục index full self-practice cũ. [Checklist/rollback](adaptive-release-checklist.md), [thứ tự migration đề xuất](migration-release-proposal.md).

## Giới hạn

- Chỉ Reading; Writing, Listening, Speaking chưa tích hợp vào pipeline adaptive.
- Mastery là ước lượng kiến thức, không phải band IELTS. Band chỉ lấy từ placement đã xác minh ở backend; chưa xác minh thì không gán số.
- Hệ số học, guess rate, trọng số tần suất, ngưỡng sơ bộ và điểm ôn là giá trị khởi đầu, chưa hiệu chuẩn bằng dữ liệu học viên thật. Không có độ khó từng câu đã hiệu chỉnh.
- Kết quả mô phỏng chỉ đo mức tuân thủ chính sách trên dữ liệu giả lập, không chứng minh hiệu quả học hay tăng band.
- Chưa kiểm chứng trên staging/production, Supabase Auth/RLS thật, tải lớn hoặc audit WCAG toàn bộ. E2E dùng backend/PostgreSQL thật cục bộ nhưng session/JWT QA và dữ liệu giả lập.

## Nguồn và kiểm chứng

- [Báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md), [tổng hợp backend](D:/KLTN/artifacts/phase4b/backend-test-summary.json): mvn verify có 677 test, 673 đạt, 4 skip SePay, không có failure/error test. Có log worker Speaking gọi container đã đóng; không coi đây là lỗi adaptive đã được sửa.
- [JUnit Management](D:/KLTN/artifacts/phase4b/management-final2/junit.xml): 2/2 E2E đạt; [JUnit Main](D:/KLTN/artifacts/phase4b/main-final/junit.xml): 3/3 đạt. [Báo cáo 4b](D:/KLTN/artifacts/phase4b/review.md) ghi Main 41/41 và Management 22/22 unit test, typecheck/build đạt. Không gộp lượt lỗi cũ vào kết quả cuối.
- [Báo cáo 4a](D:/KLTN/artifacts/phase3/phase3-4a-review.md), [manifest ảnh 4a](D:/KLTN/artifacts/phase3/screenshots-4a/manifest.json), [ảnh 4b](D:/KLTN/artifacts/phase4b/screenshots.md): nguồn giao diện, route và hình minh họa; ảnh QA chưa phải bằng chứng triển khai production.
- [Báo cáo 2b](D:/KLTN/artifacts/mastery-2b/verification.md), [run mô phỏng và cấu hình](D:/KLTN/artifacts/mastery-2b/simulation/run.json): nguồn tham số mastery/đủ bằng chứng. [Báo cáo mô phỏng engine](D:/KLTN/artifacts/phase3/frequency-simulation/engine-report.md) chỉ phản ánh dữ liệu giả lập.

Tài liệu mô tả source và kết quả QA cục bộ, không xác nhận phiên bản đang chạy trên production. Giai đoạn 4c chỉ cập nhật tài liệu; không chạy lại các bộ test ứng dụng hay kết nối database nguồn snapshot.
