package com.theieltsspells.identity;

import com.theieltsspells.shared.application.CodedApiException;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class StudentPlanService {
    public enum Plan { BASIC, PRO }
    public enum Feature { SPEAKING_EXAMINER, SPEAKING_EVALUATION, WRITING_EVALUATION }
    public record Update(@NotNull Plan plan,@NotNull @Min(0) @Max(1000) Integer weeklyLimit,@NotNull @PositiveOrZero Long revision) { }
    public record Allowance(long used,boolean available) { }
    public record View(UUID studentId,Plan plan,int weeklyLimit,long revision,long usedThisWeek,long remainingThisWeek,OffsetDateTime weekStartsAt,
                       OffsetDateTime resetsAt,Map<Feature,Allowance> features) { }
    private final JdbcTemplate jdbc;
    private static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");

    private OffsetDateTime weekStart() {
        return LocalDate.now(ZONE).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(ZONE).toOffsetDateTime();
    }
    private void student(UUID id,boolean lock) {
        if(jdbc.queryForList("select user_id from public.student_profiles where user_id=?"+(lock?" for update":""),UUID.class,id).isEmpty())
            throw new ResourceNotFoundException("Không tìm thấy học viên");
    }
    public View get(UUID id) {
        student(id,false);
        var rows=jdbc.queryForList("select plan,weekly_limit,revision from public.student_access_plans where student_id=?",id);
        Plan plan=rows.isEmpty()?Plan.BASIC:Plan.valueOf((String)rows.getFirst().get("plan"));
        int limit=rows.isEmpty()?7:((Number)rows.getFirst().get("weekly_limit")).intValue();
        long revision=rows.isEmpty()?0:((Number)rows.getFirst().get("revision")).longValue();
        var start=weekStart();
        Map<Feature,Long> usage=new EnumMap<>(Feature.class);
        jdbc.queryForList("select feature,count(*) used from public.student_ai_weekly_usage where student_id=? and used_at>=? and used_at<? group by feature",id,start,start.plusWeeks(1))
                .forEach(row->usage.put(Feature.valueOf((String)row.get("feature")),((Number)row.get("used")).longValue()));
        Map<Feature,Allowance> features=new EnumMap<>(Feature.class);
        long totalUsed=usage.values().stream().mapToLong(Long::longValue).sum();
        long remaining=plan==Plan.PRO?Math.max(0,limit-totalUsed):0;
        for(var feature:Feature.values()) {
            long used=usage.getOrDefault(feature,0L);
            features.put(feature,new Allowance(used,plan==Plan.PRO&&remaining>0));
        }
        return new View(id,plan,limit,revision,totalUsed,remaining,start,start.plusWeeks(1),features);
    }
    @Transactional
    public View update(UUID id,Update input,UUID actor) {
        student(id,true);var before=get(id);
        if(input.revision()!=before.revision()) throw new ConflictException("Gói học viên đã thay đổi. Tải lại trước khi lưu.");
        jdbc.update("insert into public.student_access_plans(student_id,plan,weekly_limit,revision,updated_by) values(?,?,?,?,?) on conflict(student_id) do update set plan=excluded.plan,weekly_limit=excluded.weekly_limit,revision=excluded.revision,updated_by=excluded.updated_by,updated_at=now()",
                id,input.plan().name(),input.weeklyLimit(),before.revision()+1,actor);
        jdbc.update("insert into public.student_access_plan_history(student_id,actor_id,previous_plan,plan,previous_weekly_limit,weekly_limit) values(?,?,?,?,?,?)",
                id,actor,before.plan().name(),input.plan().name(),before.weeklyLimit(),input.weeklyLimit());
        if (input.plan() == Plan.PRO) {
            jdbc.update("update public.student_plan_upgrade_requests set status='APPROVED',resolved_at=now(),resolved_by=? where student_id=? and status='PENDING'", actor, id);
        }
        return get(id);
    }
    public void requirePro(UUID studentId) {
        if(get(studentId).plan()!=Plan.PRO) throw new CodedApiException(HttpStatus.FORBIDDEN,"PRO_REQUIRED","Tính năng này dành cho gói Pro. Liên hệ Admin để được cấp gói.");
    }
    public boolean available(UUID studentId,Feature feature) { return get(studentId).features().get(feature).available(); }
    public boolean availableFor(UUID studentId,Feature feature,UUID resourceId) {
        var access=get(studentId);
        return access.plan()==Plan.PRO && (access.features().get(feature).available() || alreadyCovered(studentId,feature,resourceId));
    }
    private boolean alreadyCovered(UUID studentId,Feature feature,UUID resourceId) {
        // Examiner includes its automatic speaking evaluation; one session spends one shared use.
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.student_ai_weekly_usage where student_id=? and resource_id=? and (feature=? or (?='SPEAKING_EVALUATION' and feature='SPEAKING_EXAMINER')))",Boolean.class,studentId,resourceId,feature.name(),feature.name()));
    }
    @Transactional
    public void consume(UUID studentId,Feature feature,UUID resourceId) {
        student(studentId,true);var access=get(studentId);
        if(access.plan()!=Plan.PRO) throw new CodedApiException(HttpStatus.FORBIDDEN,"PRO_REQUIRED","Tính năng này dành cho gói Pro. Liên hệ Admin để được cấp gói.");
        if(alreadyCovered(studentId,feature,resourceId)) return;
        if(!access.features().get(feature).available()) throw new CodedApiException(HttpStatus.TOO_MANY_REQUESTS,"WEEKLY_AI_LIMIT","Bạn đã dùng hết quỹ lượt AI chung của tuần này. Hạn mức được đặt lại vào thứ Hai theo giờ Việt Nam.");
        jdbc.update("insert into public.student_ai_weekly_usage(student_id,feature,resource_id) values(?,?,?)",studentId,feature.name(),resourceId);
    }
}
