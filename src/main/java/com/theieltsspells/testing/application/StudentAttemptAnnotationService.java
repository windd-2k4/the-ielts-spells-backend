package com.theieltsspells.testing.application;

import com.theieltsspells.academic.application.AcademicMembershipService;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.testing.application.dto.ReadingAnnotationResponse;
import com.theieltsspells.testing.application.dto.SaveReadingAnnotationRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Student study marks, scoped to the immutable attempt; never changes answers or scores. */
@Service
@RequiredArgsConstructor
public class StudentAttemptAnnotationService {
    private final JdbcTemplate jdbc;
    private final AcademicMembershipService memberships;

    @Transactional(readOnly = true)
    public List<ReadingAnnotationResponse> list(UUID attemptId, UUID studentId) {
        requireOwner(attemptId, studentId, false);
        return jdbc.query("select * from test_attempt_annotations where attempt_id=? order by section_key,start_offset,created_at", this::map, attemptId);
    }

    @Transactional
    public ReadingAnnotationResponse save(UUID attemptId, UUID annotationId, SaveReadingAnnotationRequest request, UUID studentId) {
        Owner owner = requireOwner(attemptId, studentId, true);
        if (request.endOffset() <= request.startOffset()) throw new BusinessRuleException("Vị trí kết thúc phải nằm sau vị trí bắt đầu.");
        if ("NOTE".equals(request.type()) && (request.note() == null || request.note().isBlank())) throw new BusinessRuleException("Nội dung ghi chú không được để trống.");
        // Namespaced surfaces cover Writing/Speaking prompts, responses and review-only content.
        // Legacy Reading/Listening marks keep their published section keys and offsets unchanged.
        boolean namespaced = request.sectionKey().matches("surface:" + owner.skill().toLowerCase(java.util.Locale.ROOT) + ":[A-Za-z0-9:._-]+");
        if (!namespaced && !Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from test_version_sections where test_version_id=? and section_key=?)", Boolean.class, owner.versionId(), request.sectionKey()))) {
            throw new BusinessRuleException("Nội dung được đánh dấu không thuộc lượt làm bài này.");
        }
        int changed = jdbc.update("""
                insert into test_attempt_annotations(id,attempt_id,section_key,annotation_type,color,start_offset,end_offset,
                    selected_text,prefix_text,suffix_text,note_text,created_at,updated_at)
                values(?,?,?,?,?,?,?,?,?,?,?,now(),now())
                on conflict(id) do update set section_key=excluded.section_key,annotation_type=excluded.annotation_type,
                    color=excluded.color,start_offset=excluded.start_offset,end_offset=excluded.end_offset,
                    selected_text=excluded.selected_text,prefix_text=excluded.prefix_text,suffix_text=excluded.suffix_text,
                    note_text=excluded.note_text,updated_at=now()
                where test_attempt_annotations.attempt_id=excluded.attempt_id
                """, annotationId, attemptId, request.sectionKey(), request.type(), request.color(), request.startOffset(), request.endOffset(),
                request.selectedText(), request.prefix() == null ? "" : request.prefix(), request.suffix() == null ? "" : request.suffix(), request.note());
        if (changed == 0) throw new ResourceNotFoundException("Không tìm thấy đánh dấu trong lượt làm bài này.");
        return jdbc.queryForObject("select * from test_attempt_annotations where id=? and attempt_id=?", this::map, annotationId, attemptId);
    }

    @Transactional
    public void delete(UUID attemptId, UUID annotationId, UUID studentId) {
        requireOwner(attemptId, studentId, true);
        if (jdbc.update("delete from test_attempt_annotations where id=? and attempt_id=?", annotationId, attemptId) == 0) throw new ResourceNotFoundException("Không tìm thấy đánh dấu.");
    }

    private Owner requireOwner(UUID attemptId, UUID studentId, boolean write) {
        var rows = jdbc.query("""
                select a.test_version_id,a.status::text status,a.expires_at,a.paused_remaining_seconds,
                    a.test_assignment_id,assignment.course_id,a.attempt_origin,version.primary_skill::text skill
                from test_attempts a join test_versions version on version.id=a.test_version_id
                left join test_assignments assignment on assignment.id=a.test_assignment_id
                where a.id=? and a.student_id=?
                """ + (write ? " for update of a" : ""), (rs, row) -> new Owner(rs.getObject("test_version_id", UUID.class),
                rs.getString("status"), rs.getObject("expires_at", OffsetDateTime.class), rs.getObject("paused_remaining_seconds"),
                rs.getObject("test_assignment_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getString("attempt_origin"), rs.getString("skill")), attemptId, studentId);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy lượt làm bài.");
        Owner owner = rows.getFirst();
        if ("ASSIGNMENT".equals(owner.origin()) && owner.courseId() == null) {
            SystemTestAssignmentService.assertAccess(jdbc, owner.assignmentId(), studentId);
        } else if ("ASSIGNMENT".equals(owner.origin()) && !memberships.hasActiveEnrollment(owner.courseId(), studentId)) throw new BusinessRuleException("Bạn không có ghi danh đang hoạt động trong khóa học này.");
        if (write && "IN_PROGRESS".equalsIgnoreCase(owner.status()) && owner.paused() == null && owner.expiresAt() != null && owner.expiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessRuleException("Đã hết thời gian. Hãy nộp bài trước khi tiếp tục ghi chú ở màn xem lại.");
        }
        return owner;
    }

    private ReadingAnnotationResponse map(ResultSet rs, int row) throws SQLException {
        return new ReadingAnnotationResponse(rs.getObject("id", UUID.class), rs.getString("section_key"), rs.getString("annotation_type"),
                rs.getString("color"), rs.getInt("start_offset"), rs.getInt("end_offset"), rs.getString("selected_text"),
                rs.getString("prefix_text"), rs.getString("suffix_text"), rs.getString("note_text"),
                rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class));
    }
    private record Owner(UUID versionId, String status, OffsetDateTime expiresAt, Object paused, UUID assignmentId, UUID courseId, String origin, String skill) {}
}
