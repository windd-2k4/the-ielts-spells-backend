package com.theieltsspells.identity.application;

import com.theieltsspells.identity.StudentPlanService;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentPlanUpgradeService {
    public record Request(UUID id, UUID studentId, String fullName, String studentCode, String email,
                          String status, OffsetDateTime requestedAt, OffsetDateTime resolvedAt) { }
    public record Current(Request request) { }
    private final JdbcTemplate jdbc;
    private final StudentPlanService plans;
    private static final String SELECT = """
            select r.id,r.student_id,p.full_name,s.student_code,p.email,r.status,r.requested_at,r.resolved_at
            from public.student_plan_upgrade_requests r
            join public.student_profiles s on s.user_id=r.student_id
            join public.profiles p on p.id=r.student_id
            """;

    public Current current(UUID studentId) {
        plans.get(studentId);
        return new Current(jdbc.query(SELECT + " where r.student_id=? order by r.requested_at desc,r.id desc limit 1",
                this::map, studentId).stream().findFirst().orElse(null));
    }

    @Transactional
    public Request submit(UUID studentId) {
        lockStudent(studentId);
        if (plans.get(studentId).plan() == StudentPlanService.Plan.PRO) {
            throw new BusinessRuleException("Bạn đang sử dụng gói Pro.");
        }
        var pending = jdbc.query(SELECT + " where r.student_id=? and r.status='PENDING'", this::map, studentId);
        if (!pending.isEmpty()) return pending.getFirst();
        jdbc.update("insert into public.student_plan_upgrade_requests(student_id) values(?)", studentId);
        return current(studentId).request();
    }

    public PageResponse<Request> pending(int page, int size) {
        int index = Math.max(0, Math.min(page, 100000)), length = Math.max(1, Math.min(size, 50));
        long count = jdbc.queryForObject("select count(*) from public.student_plan_upgrade_requests where status='PENDING'", Long.class);
        var rows = jdbc.query(SELECT + " where r.status='PENDING' order by r.requested_at,r.id limit ? offset ?",
                this::map, length, (long) index * length);
        int pages = (int) Math.ceil((double) count / length);
        return new PageResponse<>(rows, index, length, count, pages, index == 0, index + 1 >= pages);
    }

    @Transactional
    public Request reject(UUID id, UUID actor) {
        var rows = jdbc.query(SELECT + " where r.id=?", this::map, id);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy yêu cầu nâng cấp.");
        lockStudent(rows.getFirst().studentId());
        if (jdbc.update("update public.student_plan_upgrade_requests set status='REJECTED',resolved_at=now(),resolved_by=? where id=? and status='PENDING'", actor, id) != 1) {
            throw new ConflictException("Yêu cầu này đã được xử lý. Tải lại danh sách.");
        }
        return jdbc.query(SELECT + " where r.id=?", this::map, id).getFirst();
    }

    private void lockStudent(UUID id) {
        if (jdbc.queryForList("select user_id from public.student_profiles where user_id=? for update", UUID.class, id).isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy học viên.");
        }
    }

    private Request map(ResultSet rs, int row) throws SQLException {
        return new Request(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class),
                rs.getString("full_name"), rs.getString("student_code"), rs.getString("email"), rs.getString("status"),
                rs.getObject("requested_at", OffsetDateTime.class), rs.getObject("resolved_at", OffsetDateTime.class));
    }
}
