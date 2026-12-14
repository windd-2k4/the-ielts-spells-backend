package com.theieltsspells.testing.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SystemTestReportService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public record SectionScore(int sectionNo, BigDecimal score, BigDecimal maxScore) {}
    public record StudentResult(UUID studentId, String fullName, String studentCode, int attemptsCount,
                                BigDecimal averageScore, UUID attemptId, int attemptNo, String status,
                                BigDecimal score, BigDecimal maxScore, OffsetDateTime startedAt,
                                OffsetDateTime submittedAt, Long durationSeconds,
                                List<SectionScore> sections, List<Integer> wrongQuestions) {}

    // Only submitted attempts contribute. Equal scores prefer the faster, then earlier submission.
    private static final String ATTEMPTS = """
            with completed as (
              select t.*, coalesce(t.final_score,t.auto_score) score,
                greatest(0,least(coalesce(a.duration_seconds,v.duration_minutes*60),
                  extract(epoch from(t.submitted_at-t.started_at))::bigint)) duration_used
              from public.test_attempts t join public.test_assignments a on a.id=t.test_assignment_id
              join public.test_versions v on v.id=t.test_version_id
              where a.id=? and a.audience='SYSTEM' and t.submitted_at is not null and t.status<>'IN_PROGRESS'
            ), ranked as (
              select c.*, count(*) over(partition by student_id) used,
                round(avg(score) over(partition by student_id),2) average_score,
                row_number() over(partition by student_id order by score desc nulls last,
                  duration_used, submitted_at, id) rank
              from completed c
            )
            """;

    public PageResponse<StudentResult> results(UUID id, int page, int size) {
        assertAssignment(id);
        int safePage = Math.max(0,page), safeSize = Math.min(100,Math.max(1,size));
        long total = jdbc.queryForObject(ATTEMPTS + "select count(*) from ranked where rank=1", Long.class,id);
        var rows = jdbc.query(ATTEMPTS + """
                select b.*,p.full_name,sp.student_code,
                  (select coalesce(sum(q.max_score),0) from public.test_version_questions q where q.test_version_id=b.test_version_id) max_score,
                  (select coalesce(jsonb_agg(x order by x."sectionNo"),'[]'::jsonb)::text from (
                    select s.section_no "sectionNo",coalesce(sum(r.auto_score),0) score,coalesce(sum(q.max_score),0) "maxScore"
                    from public.test_version_sections s
                    left join public.test_version_question_groups g on g.section_id=s.id
                    left join public.test_version_questions q on q.group_id=g.id
                    left join public.test_attempt_responses r on r.attempt_id=b.id and r.question_key=q.question_key
                    where s.test_version_id=b.test_version_id group by s.section_no
                  ) x) sections,
                  (select coalesce(jsonb_agg(q.question_no order by q.question_no),'[]'::jsonb)::text
                    from public.test_version_questions q left join public.test_attempt_responses r
                      on r.attempt_id=b.id and r.question_key=q.question_key
                    where q.test_version_id=b.test_version_id and r.is_correct is distinct from true) wrong_questions
                from ranked b join public.profiles p on p.id=b.student_id
                left join public.student_profiles sp on sp.user_id=p.id
                where b.rank=1 order by lower(p.full_name),p.id limit ? offset ?
                """, (rs,n) -> new StudentResult(rs.getObject("student_id",UUID.class),rs.getString("full_name"),
                rs.getString("student_code"),rs.getInt("used"),rs.getBigDecimal("average_score"),
                rs.getObject("id",UUID.class),rs.getInt("attempt_no"),rs.getString("status"),rs.getBigDecimal("score"),
                rs.getBigDecimal("max_score"),rs.getObject("started_at",OffsetDateTime.class),
                rs.getObject("submitted_at",OffsetDateTime.class),rs.getLong("duration_used"),
                read(rs.getString("sections"),new TypeReference<List<SectionScore>>() {}),
                read(rs.getString("wrong_questions"),new TypeReference<List<Integer>>() {})),id,safeSize,(long)safePage*safeSize);
        int pages=(int)Math.ceil((double)total/safeSize);
        return new PageResponse<>(rows,safePage,safeSize,total,pages,safePage==0,safePage+1>=pages);
    }

    private <T> T read(String value, TypeReference<T> type) throws SQLException {
        try { return json.readValue(value,type); }
        catch (java.io.IOException exception) { throw new SQLException("Invalid report data",exception); }
    }

    private void assertAssignment(UUID id) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from public.test_assignments where id=? and audience='SYSTEM')",Boolean.class,id)))
            throw new ResourceNotFoundException("Không tìm thấy đợt kiểm tra");
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public byte[] excel(UUID id) {
        assertAssignment(id);
        String skill=jdbc.queryForObject("select v.primary_skill::text from public.test_assignments a join public.test_versions v on v.id=a.test_version_id where a.id=?",String.class,id);
        int count="READING".equals(skill)?3:"LISTENING".equals(skill)?4:0;
        try (var workbook=new SXSSFWorkbook(100); var bytes=new ByteArrayOutputStream()) {
            try {
                var sheet=workbook.createSheet("Báo cáo kiểm tra");
                CellStyle header=style(workbook,IndexedColors.GREY_25_PERCENT,true);
                CellStyle bestHeader=style(workbook,IndexedColors.ROSE,true);
                CellStyle best=style(workbook,IndexedColors.ROSE,false);
                var group=sheet.createRow(0);
                group.createCell(0).setCellValue("Tổng hợp các lượt đã nộp");
                group.createCell(3).setCellValue("LƯỢT ĐIỂM CAO NHẤT — điểm, thời gian và chi tiết bài làm");
                sheet.addMergedRegion(new CellRangeAddress(0,0,0,2));
                sheet.addMergedRegion(new CellRangeAddress(0,0,3,6+count));
                var titles=new java.util.ArrayList<>(List.of("Học viên","Số lượt làm","Điểm trung bình","Điểm cao nhất","Thời gian làm","Nộp lúc"));
                for(int i=1;i<=count;i++) titles.add(("READING".equals(skill)?"Passage ":"Part ")+i);
                titles.add("Câu sai hoặc bỏ trống");
                var headings=sheet.createRow(1);
                for(int i=0;i<titles.size();i++) { var cell=headings.createCell(i);cell.setCellValue(titles.get(i));cell.setCellStyle(i>=3?bestHeader:header);sheet.setColumnWidth(i,(i==0?32:i==titles.size()-1?48:20)*256); }
                int rowNo=2,page=0;
                PageResponse<StudentResult> data;
                do {
                    data=results(id,page++,100);
                    for(var item:data.content()) {
                        var row=sheet.createRow(rowNo++);
                        row.createCell(0).setCellValue(item.fullName()); row.createCell(1).setCellValue(item.attemptsCount());
                        number(row,2,item.averageScore()); number(row,3,item.score());
                        row.createCell(4).setCellValue(item.durationSeconds()==null?"—":duration(item.durationSeconds()));
                        row.createCell(5).setCellValue(item.submittedAt().atZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")));
                        for(int i=1;i<=count;i++) { int no=i; var section=item.sections().stream().filter(s->s.sectionNo()==no).findFirst();row.createCell(5+i).setCellValue(item.score()==null?"—":section.map(s->s.score().stripTrailingZeros().toPlainString()+"/"+s.maxScore().stripTrailingZeros().toPlainString()).orElse("—")); }
                        row.createCell(6+count).setCellValue(item.score()==null?"Chưa chấm":item.wrongQuestions().stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", ")));
                        for(int i=3;i<=6+count;i++) row.getCell(i).setCellStyle(best);
                    }
                } while(!data.last());
                sheet.createFreezePane(1,2);
                sheet.setAutoFilter(new CellRangeAddress(1,Math.max(1,rowNo-1),0,6+count));
                workbook.write(bytes);
                return bytes.toByteArray();
            } finally { workbook.dispose(); }
        } catch(java.io.IOException exception) { throw new IllegalStateException("Không thể xuất báo cáo Excel",exception); }
    }
    private static void number(Row row,int index,BigDecimal value) { var cell=row.createCell(index);if(value==null)cell.setCellValue("—");else cell.setCellValue(value.doubleValue()); }
    private static String duration(long value) { return String.format("%02d:%02d:%02d",value/3600,value/60%60,value%60); }
    private static CellStyle style(Workbook workbook,IndexedColors color,boolean bold) {
        var style=workbook.createCellStyle();style.setFillForegroundColor(color.getIndex());style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        var font=workbook.createFont();font.setBold(bold);style.setFont(font);style.setVerticalAlignment(VerticalAlignment.CENTER);return style;
    }
}
