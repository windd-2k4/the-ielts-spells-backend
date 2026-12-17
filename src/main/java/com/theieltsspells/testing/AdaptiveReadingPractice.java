package com.theieltsspells.testing;

import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ReadingAttemptGradedEvent;
import com.theieltsspells.shared.persistence.enums.SkillType;
import com.theieltsspells.testing.application.StudentReadingDeliveryService;
import com.theieltsspells.testing.application.StudentPracticeCatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Public Testing application API for Adaptive Learning; delivery DTOs remain internal. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdaptiveReadingPractice {
    private final StudentReadingDeliveryService readingDelivery;
    private final StudentPracticeCatalogService practiceCatalog;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public record TestOption(UUID id, UUID versionId, String title, List<String> questionTypes, boolean ready) { }
    public record QuestionInfo(String key, int number, String type, String prompt) { }
    public record PracticePlan(UUID versionId, String groupKey, List<String> questionKeys, int durationMinutes) { }

    public PracticePlan groupPlan(UUID versionId, Set<String> mappedKeys) {
        var groups=jdbc.query("""
                select g.group_key from test_version_question_groups g
                join test_version_questions q on q.group_id=g.id and q.test_version_id=g.test_version_id
                where g.test_version_id=? order by g.display_order,q.question_no
                """, (rs,i)->rs.getString(1),versionId);
        for(String group:groups.stream().distinct().toList()) {
            var keys=jdbc.query("""
                    select q.question_key from test_version_questions q join test_version_question_groups g on g.id=q.group_id
                    where q.test_version_id=? and g.group_key=? order by q.question_no
                    """,(rs,i)->rs.getString(1),versionId,group);
            if(keys.stream().anyMatch(mappedKeys::contains)) return new PracticePlan(versionId,group,keys,Math.max(3,(int)Math.ceil(keys.size()*1.5)));
        }
        return null;
    }

    @Transactional
    public UUID startPlan(PracticePlan plan,UUID learner,UUID recommendation) {
        return readingDelivery.startAdaptivePractice(plan.versionId(),learner,recommendation,plan.groupKey(),plan.questionKeys(),plan.durationMinutes());
    }
    public record QuestionReview(UUID attemptId, String questionKey, int questionNo, String prompt,
                                 java.util.Map<String, Object> answer, List<String> correctAnswers,
                                 String explanation, List<String> reasoningSteps, boolean resultVisible) { }

    public QuestionReview review(UUID attemptId, UUID learnerId, String questionKey) {
        var result = readingDelivery.getResult(attemptId, learnerId);
        if (!result.resultVisible()) return new QuestionReview(attemptId, questionKey, 0, "", java.util.Map.of(), List.of(), null, List.of(), false);
        var question = result.questions().stream().filter(q -> q.questionKey().equals(questionKey)).findFirst()
                .orElseThrow(() -> new com.theieltsspells.shared.application.ResourceNotFoundException("Không tìm thấy câu hỏi"));
        var attempt = readingDelivery.getAttempt(attemptId, learnerId);
        String prompt = jdbc.queryForObject("select prompt from test_version_questions where test_version_id=? and question_key=?", String.class, attempt.testVersionId(), questionKey);
        var solution = question.solution();
        String explanation = solution != null && solution.explanation() != null ? solution.explanation() : question.explanation();
        return new QuestionReview(attemptId, questionKey, question.questionNo(), text(prompt), question.answer(), question.correctAnswers(),
                explanation == null ? null : text(explanation), solution == null || solution.reasoningSteps() == null ? List.of() : solution.reasoningSteps().stream().map(this::text).toList(), true);
    }

    private String text(String html) { return org.jsoup.Jsoup.parse(java.util.Objects.toString(html, "")).text(); }

    public List<TestOption> publishedReadingTests(UUID actorId) {
        var result = new java.util.ArrayList<TestOption>();
        int page = 0;
        while (true) {
            var data = practiceCatalog.list(actorId, SkillType.READING, null, "ALL", "ALL", null, "ALL", page++, 48);
            data.content().forEach(item -> result.add(new TestOption(item.testId(), item.testVersionId(), item.title(), item.questionTypes(), item.deliveryReady())));
            if (data.last()) return result;
        }
    }

    public List<QuestionInfo> questions(UUID versionId) {
        return jdbc.query("""
                select question.question_key, question.question_no, question.type_format, question.prompt
                from public.test_version_questions question
                join public.test_versions version on version.id = question.test_version_id
                join public.tests test on test.current_published_version_id = version.id
                where version.id = ? and version.primary_skill = 'READING' and test.status = 'PUBLISHED'
                order by question.question_no
                """, (rs, ignored) -> new QuestionInfo(rs.getString(1), rs.getInt(2), rs.getString(3),
                org.jsoup.Jsoup.parse(java.util.Objects.toString(rs.getString(4), "")).text()), versionId);
    }

    public List<ReadingAttemptGradedEvent> evidence(UUID learnerId, Set<UUID> knownAttempts) {
        return readingDelivery.adaptiveEvidence(learnerId, knownAttempts);
    }

    public boolean isInProgress(UUID attemptId, UUID learnerId) {
        return "IN_PROGRESS".equals(readingDelivery.getAttempt(attemptId, learnerId).status());
    }

    @Transactional
    public UUID start(UUID versionId, UUID learnerId) {
        return readingDelivery.startOrResumeSelfPractice(versionId, learnerId).attemptId();
    }

    public UUID resolveVersion(UUID learner,String type,UUID target,String href) {
        return resolveVersions(learner,type,target,href).stream().findFirst().orElseThrow(()->new ConflictException("Chưa có đề Reading đã xuất bản phù hợp để luyện. Giáo viên cần bổ sung học liệu."));
    }
    public boolean isGraded(UUID attempt, UUID learner) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from test_attempts where id=? and student_id=? and status in ('GRADED','EXPIRED') and submitted_at is not null and final_score is not null)",Boolean.class,attempt,learner));
    }

    public List<UUID> resolveVersions(UUID learnerId, String targetType, UUID targetVersionId, String href) {
        var parameters = new HashMap<String, String>();
        if ("PRACTICE_FILTER".equals(targetType)) {
            try {
                var uri = java.net.URI.create(href);
                if (uri.isAbsolute() || !"/student/practice".equals(uri.getPath())) throw new IllegalArgumentException();
                if (uri.getRawQuery() != null) for (String part : uri.getRawQuery().split("&")) {
                    String[] pair = part.split("=", 2);
                    parameters.put(java.net.URLDecoder.decode(pair[0], java.nio.charset.StandardCharsets.UTF_8),
                            pair.length == 2 ? java.net.URLDecoder.decode(pair[1], java.nio.charset.StandardCharsets.UTF_8) : "");
                }
                if (!"READING".equalsIgnoreCase(parameters.getOrDefault("skill", "READING"))) throw new IllegalArgumentException();
            } catch (IllegalArgumentException exception) {
                throw new ConflictException("Liên kết bài luyện chưa phù hợp với Reading. Vui lòng liên hệ giáo viên.");
            }
        } else if (targetVersionId == null) {
            throw new ConflictException("Học liệu chưa chọn phiên bản đề cụ thể.");
        }
        var versions=new java.util.LinkedHashSet<UUID>();
        for (String progress : List.of("NOT_STARTED", "ALL")) {
            int page = 0;
            while (true) {
                var catalog = practiceCatalog.list(learnerId, SkillType.READING, parameters.get("q"),
                        parameters.get("type"), parameters.get("format"), parameters.get("questionTypes"), progress, page++, 48);
                for (var item : catalog.content()) {
                    if (!item.deliveryReady()) continue;
                    if (targetVersionId != null && !targetVersionId.equals(item.testVersionId())) continue;
                    String types = parameters.get("questionTypes");
                    if (types != null && java.util.Arrays.stream(types.split(",")).noneMatch(item.questionTypes()::contains)) continue;
                    versions.add(item.testVersionId());
                }
                if (catalog.last()) break;
            }
        }
        return List.copyOf(versions);
    }

}
