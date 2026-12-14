package com.theieltsspells.testing.application;

import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.testing.application.dto.CreateSystemTestAssignmentRequest;
import com.theieltsspells.testing.application.dto.SystemTestAssignmentResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SystemTestAssignmentService {
    private final JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final SystemTestReportService reports;

    @Transactional
    public SystemTestAssignmentResponse create(CreateSystemTestAssignmentRequest request, UUID actor) {
        validateWindow(request.opensAt(), request.closesAt(), OffsetDateTime.now());
        var versions = jdbc.query("""
                select v.test_id from public.test_versions v join public.tests t on t.id = v.test_id
                where v.id = ? and t.status = 'PUBLISHED' and t.current_published_version_id = v.id
                  and v.primary_skill::text in ('READING', 'LISTENING', 'WRITING', 'SPEAKING')
                for update of t
                """, (rs, n) -> rs.getObject(1, UUID.class), request.testVersionId());
        if (versions.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy phiên bản đề đang xuất bản");
        try {
            UUID id = jdbc.queryForObject("""
                    insert into public.test_assignments(test_id, test_version_id, course_id, assigned_by,
                      audience, instructions, opens_at, closes_at, max_attempts, mode, duration_seconds,
                      show_result_after_submit)
                    values (?, ?, null, ?, 'SYSTEM', ?, ?, ?, ?, ?, ?, ?) returning id
                    """, UUID.class, versions.getFirst(), request.testVersionId(), actor,
                    request.instructions() == null ? null : request.instructions().trim(), request.opensAt(),
                    request.closesAt(), request.maxAttempts(), "EXAM", request.durationSeconds(),
                    request.showResultAfterSubmit() == null || request.showResultAfterSubmit());
            return list(null, null, false).stream().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
        } catch (DuplicateKeyException exception) {
            throw new ConflictException("Đề này đã có đợt kiểm tra toàn hệ thống. Hãy lưu trữ đợt cũ trước khi tạo đợt mới.");
        }
    }

    static void validateWindow(OffsetDateTime opensAt, OffsetDateTime closesAt, OffsetDateTime now) {
        if (closesAt == null || !closesAt.isAfter(now)
                || (opensAt != null && !closesAt.isAfter(opensAt))) {
            throw new BusinessRuleException("Hạn làm phải ở tương lai và sau thời điểm mở đề");
        }
    }

    public List<SystemTestAssignmentResponse> list(UUID studentId, String skill, boolean openOnly) {
        if (studentId != null) assertStudent(jdbc, studentId);
        return jdbc.query("""
                select a.id, a.test_version_id, v.title, v.primary_skill::text skill, a.instructions,
                  'EXAM' mode, a.opens_at, a.closes_at, a.max_attempts,
                  coalesce(a.duration_seconds / 60, v.duration_minutes) duration_minutes,
                  a.show_result_after_submit, a.archived_at, v.builder_content::text builder_content,
                  (select count(*) from public.test_attempts t where t.test_assignment_id = a.id and t.student_id = ?) used,
                  (select t.id from public.test_attempts t where t.test_assignment_id = a.id and t.student_id = ?
                    and t.status = 'IN_PROGRESS' order by t.started_at desc limit 1) active_id
                from public.test_assignments a join public.test_versions v on v.id = a.test_version_id
                where a.audience = 'SYSTEM'
                  and (cast(? as text) is null or v.primary_skill::text = ?)
                """ + (openOnly ? " and a.archived_at is null and (a.opens_at is null or a.opens_at <= now()) and a.closes_at > now()" : "")
                + " order by a.created_at desc, a.id", (rs, n) -> new SystemTestAssignmentResponse(
                rs.getObject("id", UUID.class), rs.getObject("test_version_id", UUID.class), rs.getString("title"),
                rs.getString("skill"), rs.getString("instructions"), rs.getString("mode"),
                rs.getObject("opens_at", OffsetDateTime.class), rs.getObject("closes_at", OffsetDateTime.class),
                rs.getInt("max_attempts"), rs.getInt("duration_minutes"), rs.getBoolean("show_result_after_submit"),
                rs.getObject("archived_at", OffsetDateTime.class), rs.getInt("used"), rs.getObject("active_id", UUID.class), cover(rs.getString("skill"), rs.getString("builder_content"))),
                studentId, studentId, skill, skill);
    }

    public static void assertAccess(JdbcTemplate jdbc, UUID assignmentId, UUID studentId) {
        assertStudent(jdbc, studentId);
        Boolean exists = jdbc.queryForObject("select exists(select 1 from public.test_assignments where id = ? and audience = 'SYSTEM')",
                Boolean.class, assignmentId);
        if (!Boolean.TRUE.equals(exists)) throw new ResourceNotFoundException("Không tìm thấy đề kiểm tra toàn hệ thống");
    }

    private static void assertStudent(JdbcTemplate jdbc, UUID studentId) {
        Boolean student = jdbc.queryForObject("""
                select exists(select 1 from public.profiles p join public.user_roles r on r.user_id = p.id
                  where p.id = ? and p.is_active and r.role::text = 'STUDENT')
                """, Boolean.class, studentId);
        if (!Boolean.TRUE.equals(student)) throw new BusinessRuleException("Đề kiểm tra dành cho tài khoản học viên đang hoạt động");
    }

    @Transactional
    public void archive(UUID id) {
        if (jdbc.update("update public.test_assignments set archived_at = coalesce(archived_at, now()), updated_at = now() where id = ? and audience = 'SYSTEM'", id) == 0)
            throw new ResourceNotFoundException("Không tìm thấy đợt kiểm tra");
    }

    private java.util.Map<String, Object> cover(String skill, String content) {
        try {
            return com.theieltsspells.testing.PublishedTestCover.resolve(
                    com.theieltsspells.shared.persistence.enums.SkillType.valueOf(skill),
                    objectMapper.readValue(content == null ? "{}" : content, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {}));
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException("Invalid published test content", exception);
        }
    }

    public com.theieltsspells.shared.web.PageResponse<SystemTestReportService.StudentResult> results(UUID id, int page, int size) {
        return reports.results(id, page, size);
    }
}
