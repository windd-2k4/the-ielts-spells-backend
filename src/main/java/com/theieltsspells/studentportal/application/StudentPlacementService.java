package com.theieltsspells.studentportal.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.testing.PlacementAttemptAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StudentPlacementService {
    private static final Map<String, Part> PARTS = Map.of(
            "reading", new Part("reading_attempt_id", "READING", UUID.fromString("838a5f5d-3c18-42ab-bd9f-53aa0c879604")),
            "listening", new Part("listening_attempt_id", "LISTENING", UUID.fromString("f93eed49-78d6-4230-a088-bc007edee6fb")),
            "writingT1", new Part("writing_t1_attempt_id", "WRITING", UUID.fromString("51607221-130b-42c9-bf8b-8ddbc0f1cc56")),
            "writingT2", new Part("writing_t2_attempt_id", "WRITING", UUID.fromString("6f647982-e37e-4d5b-8199-00cbcc8467d4")),
            "speaking", new Part("speaking_attempt_id", "SPEAKING", UUID.fromString("48cc9b26-ee76-445c-a6a5-4a770ed92a15")));

    private final JdbcTemplate jdbc;
    private final PlacementAttemptAccess attempts;
    private final ObjectMapper mapper;

    public record Completion(UUID id, BigDecimal estimatedReadingBand, BigDecimal estimatedListeningBand,
                             BigDecimal estimatedWritingBand, BigDecimal estimatedSpeakingBand,
                             BigDecimal estimatedOverallBand, JsonNode detailedReport,
                             OffsetDateTime completedAt) { }
    public record Survey(BigDecimal targetBand, LocalDate examDate, Integer studyHoursPerWeek) { }
    public record PlacementView(UUID id, UUID studentId, String status, BigDecimal targetBand,
                                LocalDate examDate, Integer studyHoursPerWeek, UUID readingAttemptId,
                                UUID listeningAttemptId, UUID writingT1AttemptId, UUID writingT2AttemptId,
                                UUID speakingAttemptId, BigDecimal estimatedOverallBand,
                                BigDecimal estimatedReadingBand, BigDecimal estimatedListeningBand,
                                BigDecimal estimatedWritingBand, BigDecimal estimatedSpeakingBand,
                                JsonNode detailedReport, OffsetDateTime startedAt, OffsetDateTime completedAt) { }
    private record Part(String column, String skill, UUID versionId) { }
    private record Placement(UUID id, UUID studentId, String status, BigDecimal targetBand,
                             LocalDate examDate, UUID reading, UUID listening, UUID writingT1,
                             UUID writingT2, UUID speaking) { }

    @Transactional(readOnly = true)
    public PlacementView current(UUID studentId) {
        return jdbc.query("""
                select id, student_id, status, target_band, exam_date, study_hours_per_week,
                       reading_attempt_id, listening_attempt_id, writing_t1_attempt_id,
                       writing_t2_attempt_id, speaking_attempt_id, estimated_overall_band,
                       estimated_reading_band, estimated_listening_band, estimated_writing_band,
                       estimated_speaking_band, detailed_report::text, started_at, completed_at
                  from public.student_placement_tests where student_id = ?
                 order by created_at desc, id desc limit 1
                """, (rs, index) -> {
            JsonNode report;
            try { report = mapper.readTree(rs.getString("detailed_report")); }
            catch (Exception exception) { throw new IllegalStateException("Không đọc được báo cáo đầu vào", exception); }
            return new PlacementView(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class),
                    rs.getString("status"), rs.getBigDecimal("target_band"),
                    rs.getObject("exam_date", LocalDate.class), rs.getObject("study_hours_per_week", Integer.class),
                    rs.getObject("reading_attempt_id", UUID.class), rs.getObject("listening_attempt_id", UUID.class),
                    rs.getObject("writing_t1_attempt_id", UUID.class), rs.getObject("writing_t2_attempt_id", UUID.class),
                    rs.getObject("speaking_attempt_id", UUID.class), rs.getBigDecimal("estimated_overall_band"),
                    rs.getBigDecimal("estimated_reading_band"), rs.getBigDecimal("estimated_listening_band"),
                    rs.getBigDecimal("estimated_writing_band"), rs.getBigDecimal("estimated_speaking_band"),
                    report, rs.getObject("started_at", OffsetDateTime.class),
                    rs.getObject("completed_at", OffsetDateTime.class));
        }, studentId).stream().findFirst().orElse(null);
    }

    @Transactional
    public PlacementView start(UUID studentId, Survey survey) {
        if (survey.targetBand() != null && (survey.targetBand().compareTo(BigDecimal.ZERO) < 0
                || survey.targetBand().compareTo(BigDecimal.valueOf(9)) > 0
                || survey.targetBand().remainder(BigDecimal.valueOf(.5)).signum() != 0)) {
            throw new ConflictException("Band mục tiêu phải từ 0 đến 9 theo bước 0,5");
        }
        if (survey.examDate() != null && survey.examDate().isBefore(LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")))) {
            throw new ConflictException("Ngày thi không được ở trong quá khứ");
        }
        if (survey.studyHoursPerWeek() != null
                && (survey.studyHoursPerWeek() < 1 || survey.studyHoursPerWeek() > 80)) {
            throw new ConflictException("Số giờ học mỗi tuần phải từ 1 đến 80");
        }
        int updated = jdbc.update("""
                update public.student_profiles
                   set target_band = coalesce(?, target_band),
                       planned_exam_date = coalesce(?, planned_exam_date),
                       exam_plan_status = case when ?::date is null then exam_plan_status else 'PLANNED' end
                 where user_id = ?
                """, survey.targetBand(), survey.examDate(), survey.examDate(), studentId);
        if (updated == 0) throw new ResourceNotFoundException("Không tìm thấy hồ sơ học viên");
        jdbc.update("""
                insert into public.student_placement_tests(student_id, status, target_band, exam_date,
                                                           study_hours_per_week)
                values (?, 'IN_PROGRESS', ?, ?, ?)
                """, studentId, survey.targetBand(), survey.examDate(), survey.studyHoursPerWeek());
        return current(studentId);
    }

    @Transactional
    public void link(UUID placementId, UUID studentId, String partName, UUID attemptId) {
        var part = PARTS.get(partName);
        if (part == null) throw new ConflictException("Phần thi đầu vào không hợp lệ");
        var placement = placement(placementId, studentId);
        if ("COMPLETED".equals(placement.status())) throw new ConflictException("Bài test đầu vào đã hoàn tất");
        var attempt = attempts.requireOwned(attemptId, studentId, part.versionId(), part.skill());
        if (!"IN_PROGRESS".equals(attempt.status()) || attempt.submitted()) {
            throw new ConflictException("Cần liên kết lượt thi trước khi nộp bài");
        }
        if ("reading".equals(partName)) attempts.markReadingPlacement(attemptId, studentId, part.versionId());
        if ("WRITING".equals(part.skill()) || "SPEAKING".equals(part.skill())) {
            // Backend-owned marker survives edits/deletion of the visible placement association.
            jdbc.update("insert into public.ai_official_placement_bindings(attempt_id,owner_id,placement_id) values (?,?,?) on conflict(attempt_id) do nothing",
                    attemptId,studentId,placementId);
        }
        jdbc.update("update public.student_placement_tests set " + part.column()
                + " = ?, updated_at = now() where id = ? and student_id = ?", attemptId, placementId, studentId);
        if ("reading".equals(partName)) {
            jdbc.update("""
                    insert into public.verified_placement_reading(placement_id,student_id,attempt_id)
                    values(?,?,?) on conflict(placement_id) do update
                    set attempt_id=excluded.attempt_id, linked_at=now(), reading_band=null, verified_at=null
                    """, placementId, studentId, attemptId);
        }
    }

    @Transactional
    public Completion complete(UUID placementId, UUID studentId, JsonNode report) {
        var placement = placement(placementId, studentId);
        if ("COMPLETED".equals(placement.status())) return completed(placementId, studentId);
        if (placement.reading() == null || placement.listening() == null || placement.writingT1() == null
                || placement.writingT2() == null || placement.speaking() == null) {
            throw new ConflictException("Cần liên kết đủ năm phần thi trước khi tổng hợp kết quả");
        }
        var reading = attempts.objectiveScore(placement.reading(), studentId, PARTS.get("reading").versionId(), "READING");
        var listening = attempts.objectiveScore(placement.listening(), studentId, PARTS.get("listening").versionId(), "LISTENING");
        if (!reading.visible() || !listening.visible()) throw new ConflictException("Kết quả bài thi chưa được công bố");
        if (reading.questionCount() != 40 || listening.questionCount() != 40) {
            throw new ConflictException("Đề đầu vào cần có đủ 40 câu Reading và Listening");
        }
        var readingBand = objectiveBand(reading.correctCount(), true);
        // A client-edited placement link can never create or replace a trusted link.
        jdbc.update("""
                update public.verified_placement_reading set reading_band=?, verified_at=now()
                 where placement_id=? and student_id=? and attempt_id=? and verified_at is null
                """, readingBand, placementId, studentId, placement.reading());
        var listeningBand = objectiveBand(listening.correctCount(), false);
        var w1 = attempts.writingBand(placement.writingT1(), studentId, PARTS.get("writingT1").versionId());
        var w2 = attempts.writingBand(placement.writingT2(), studentId, PARTS.get("writingT2").versionId());
        var speakingBand = attempts.speakingBand(placement.speaking(), studentId, PARTS.get("speaking").versionId());
        var writingBand = halfBand(w1.add(w2.multiply(BigDecimal.valueOf(2)))
                .divide(BigDecimal.valueOf(3), 4, RoundingMode.HALF_UP));
        var overallBand = halfBand(readingBand.add(listeningBand).add(writingBand).add(speakingBand)
                .divide(BigDecimal.valueOf(4), 4, RoundingMode.HALF_UP));

        ObjectNode safeReport = report != null && report.isObject()
                ? ((ObjectNode) report).deepCopy() : mapper.createObjectNode();
        replaceSection(safeReport, "reading", readingBand);
        replaceSection(safeReport, "listening", listeningBand);
        replaceSection(safeReport, "writingTask1", w1);
        replaceSection(safeReport, "writingTask2", w2);
        replaceSection(safeReport, "speaking", speakingBand);
        jdbc.update("""
                update public.student_placement_tests
                   set status = 'COMPLETED', estimated_reading_band = ?, estimated_listening_band = ?,
                       estimated_writing_band = ?, estimated_speaking_band = ?, estimated_overall_band = ?,
                       detailed_report = cast(? as jsonb), completed_at = now(), updated_at = now()
                 where id = ? and student_id = ?
                """, readingBand, listeningBand, writingBand, speakingBand, overallBand,
                safeReport.toString(), placementId, studentId);
        // Keep the existing profile's target and exam plan; they are already managed by studentportal.
        jdbc.update("update public.student_profiles set current_band = ? where user_id = ?", overallBand, studentId);
        return completed(placementId, studentId);
    }

    private void replaceSection(ObjectNode report, String key, BigDecimal band) {
        if (report.path(key).isObject()) ((ObjectNode) report.path(key)).put("band", band);
    }

    private Completion completed(UUID id, UUID studentId) {
        return jdbc.query("""
                select estimated_reading_band, estimated_listening_band, estimated_writing_band,
                       estimated_speaking_band, estimated_overall_band, detailed_report::text, completed_at
                  from public.student_placement_tests where id = ? and student_id = ?
                """, (rs, index) -> {
            JsonNode report;
            try { report = mapper.readTree(rs.getString("detailed_report")); }
            catch (Exception exception) { throw new IllegalStateException("Không đọc được báo cáo đầu vào", exception); }
            return new Completion(id, rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                    rs.getBigDecimal(4), rs.getBigDecimal(5), report,
                    rs.getObject("completed_at", OffsetDateTime.class));
        }, id, studentId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bài test đầu vào"));
    }

    private Placement placement(UUID id, UUID studentId) {
        return jdbc.query("""
                select id, student_id, status, target_band, exam_date, reading_attempt_id,
                       listening_attempt_id, writing_t1_attempt_id, writing_t2_attempt_id, speaking_attempt_id
                  from public.student_placement_tests where id = ? and student_id = ? for update
                """, (rs, index) -> new Placement(rs.getObject("id", UUID.class),
                rs.getObject("student_id", UUID.class), rs.getString("status"), rs.getBigDecimal("target_band"),
                rs.getObject("exam_date", LocalDate.class), rs.getObject("reading_attempt_id", UUID.class),
                rs.getObject("listening_attempt_id", UUID.class), rs.getObject("writing_t1_attempt_id", UUID.class),
                rs.getObject("writing_t2_attempt_id", UUID.class), rs.getObject("speaking_attempt_id", UUID.class)),
                id, studentId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bài test đầu vào"));
    }

    static BigDecimal objectiveBand(int correct, boolean reading) {
        int[] thresholds = reading ? new int[]{39,37,35,33,30,27,23,19,15,13,10,8,6,4}
                : new int[]{39,37,35,32,30,26,23,18,16,13,10,8,6,4};
        for (int index = 0; index < thresholds.length; index++) {
            if (correct >= thresholds[index]) return BigDecimal.valueOf(9.0 - index * .5);
        }
        return BigDecimal.valueOf(2.0);
    }

    private static BigDecimal halfBand(BigDecimal value) {
        return value.multiply(BigDecimal.valueOf(2)).setScale(0, RoundingMode.HALF_UP)
                .divide(BigDecimal.valueOf(2), 1, RoundingMode.UNNECESSARY);
    }
}
