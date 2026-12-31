package com.theieltsspells.testing.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.persistence.enums.SkillType;
import com.theieltsspells.shared.web.PageResponse;
import com.theieltsspells.testing.application.dto.*;
import com.theieltsspells.testing.application.crawl.CrawlBatchResult;
import com.theieltsspells.testing.application.crawl.CrawlDiscoverBatchResult;
import com.theieltsspells.testing.application.crawl.CrawledTestDocument;
import com.theieltsspells.testing.application.crawl.OpenSourceTestCrawler;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CrawlHubApplicationService {

    private static final Set<String> ALLOWED_CRAWLER_TYPES = Set.of("scrapy", "playwright", "rss", "github", "api");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final AiTestParserService aiParserService;
    private final TestBankApplicationService testBankService;
    private final OpenSourceTestCrawler openSourceTestCrawler;

    // -------------------------------------------------------------------------
    // CRAWL SOURCES CRUD & TRIGGER
    // -------------------------------------------------------------------------

    public List<CrawlSourceDto> listSources() {
        return jdbc.query("select * from public.crawl_sources order by created_at desc", this::mapSource);
    }

    public CrawlSourceDto getSource(UUID id) {
        var list = jdbc.query("select * from public.crawl_sources where id = ?", this::mapSource, id);
        if (list.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy nguồn crawl");
        return list.getFirst();
    }

    @Transactional
    public CrawlSourceDto createSource(SaveCrawlSourceRequest request) {
        NormalizedSourceInput normalized = validateAndNormalizeSource(request);
        UUID id = jdbc.queryForObject("""
                insert into public.crawl_sources (name, source_url, crawler_type, target_skill, config, schedule_cron, is_active)
                values (?, ?, ?, cast(? as public.skill_type), cast(? as jsonb), ?, ?)
                returning id
                """, UUID.class,
                normalized.name(),
                normalized.sourceUrl(),
                normalized.crawlerType(),
                request.targetSkill().name(),
                json(normalized.config()),
                normalized.scheduleCron(),
                normalized.isActive()
        );
        return getSource(id);
    }

    @Transactional
    public CrawlSourceDto updateSource(UUID id, SaveCrawlSourceRequest request) {
        getSource(id); // Check existence
        NormalizedSourceInput normalized = validateAndNormalizeSource(request);
        jdbc.update("""
                update public.crawl_sources
                set name = ?, source_url = ?, crawler_type = ?, target_skill = cast(? as public.skill_type),
                    config = cast(? as jsonb), schedule_cron = ?, is_active = ?, updated_at = now()
                where id = ?
                """,
                normalized.name(),
                normalized.sourceUrl(),
                normalized.crawlerType(),
                request.targetSkill().name(),
                json(normalized.config()),
                normalized.scheduleCron(),
                normalized.isActive(),
                id
        );
        return getSource(id);
    }

    @Transactional
    public void deleteSource(UUID id) {
        getSource(id);
        jdbc.update("delete from public.crawl_sources where id = ?", id);
    }

    public CrawlDiscoverResponse previewDiscoverSource(SaveCrawlSourceRequest request, int page) {
        NormalizedSourceInput normalized = validateAndNormalizeSource(request);
        OffsetDateTime now = OffsetDateTime.now();
        CrawlSourceDto transientSource = new CrawlSourceDto(
                null,
                normalized.name(),
                normalized.sourceUrl(),
                normalized.crawlerType(),
                request.targetSkill(),
                normalized.config(),
                normalized.scheduleCron(),
                normalized.isActive(),
                null,
                "idle",
                0,
                now,
                now
        );
        try {
            CrawlDiscoverBatchResult result = openSourceTestCrawler.discover(transientSource, page, Set.of());
            return new CrawlDiscoverResponse(
                    null,
                    normalized.name(),
                    result.page(),
                    result.hasMorePages(),
                    result.items()
            );
        } catch (BusinessRuleException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new BusinessRuleException("Kiểm tra nguồn thất bại: " + rootMessage(exception));
        }
    }

    private NormalizedSourceInput validateAndNormalizeSource(SaveCrawlSourceRequest request) {
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isBlank()) {
            throw new BusinessRuleException("Tên nguồn crawl không được để trống");
        }
        String rawUrl = request.sourceUrl() == null ? "" : request.sourceUrl().trim();
        URI parsedUri;
        try {
            parsedUri = URI.create(rawUrl);
        } catch (IllegalArgumentException exception) {
            throw new BusinessRuleException("URL nguồn crawl không hợp lệ");
        }
        String scheme = parsedUri.getScheme() == null ? "" : parsedUri.getScheme().toLowerCase(Locale.ROOT);
        if ((!"http".equals(scheme) && !"https".equals(scheme)) || parsedUri.getHost() == null || parsedUri.getHost().isBlank()) {
            throw new BusinessRuleException("URL nguồn crawl phải bắt đầu bằng http:// hoặc https:// và có tên miền hợp lệ");
        }

        String crawlerType = request.crawlerType() == null || request.crawlerType().isBlank()
                ? "api"
                : request.crawlerType().trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_CRAWLER_TYPES.contains(crawlerType)) {
            throw new BusinessRuleException("Loại engine không hợp lệ. Chỉ hỗ trợ: " + String.join(", ", ALLOWED_CRAWLER_TYPES));
        }

        Map<String, Object> sanitizedConfig = new LinkedHashMap<>();
        if (request.config() != null) {
            request.config().forEach((key, value) -> {
                if (key == null || key.isBlank() || value == null) {
                    return;
                }
                if (value instanceof String str) {
                    String trimmed = str.trim();
                    if (!trimmed.isEmpty()) {
                        sanitizedConfig.put(key, trimmed);
                    }
                } else {
                    sanitizedConfig.put(key, value);
                }
            });
        }
        if (sanitizedConfig.get("detailUrlRegex") instanceof String regex && !regex.isBlank()) {
            try {
                Pattern.compile(regex);
            } catch (PatternSyntaxException exception) {
                throw new BusinessRuleException("Regex URL chi tiết không hợp lệ: " + exception.getDescription());
            }
        }

        String scheduleCron = request.scheduleCron() == null || request.scheduleCron().isBlank()
                ? null
                : request.scheduleCron().trim();
        boolean isActive = request.isActive() == null || request.isActive();

        return new NormalizedSourceInput(name, parsedUri.toString(), crawlerType, sanitizedConfig, scheduleCron, isActive);
    }

    private record NormalizedSourceInput(
            String name,
            String sourceUrl,
            String crawlerType,
            Map<String, Object> config,
            String scheduleCron,
            boolean isActive
    ) {}

    public CrawlDiscoverResponse discoverSourceItems(UUID sourceId, int page) {
        var source = getSource(sourceId);
        if (!source.isActive()) {
            throw new BusinessRuleException("Nguồn crawl đang bị tắt");
        }
        try {
            Set<String> knownSourceTestIds = loadKnownSourceTestIds(sourceId);
            CrawlDiscoverBatchResult result = openSourceTestCrawler.discover(source, page, knownSourceTestIds);
            return new CrawlDiscoverResponse(
                    source.id(),
                    source.name(),
                    result.page(),
                    result.hasMorePages(),
                    result.items()
            );
        } catch (BusinessRuleException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new BusinessRuleException("Quét danh sách bài từ nguồn thất bại: " + rootMessage(exception));
        }
    }

    @Transactional(noRollbackFor = BusinessRuleException.class)
    public CrawlSelectedResponse crawlSelectedItems(UUID sourceId, List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            throw new BusinessRuleException("Vui lòng chọn ít nhất một bài để crawl");
        }
        var source = getSource(sourceId);
        if (!source.isActive()) {
            throw new BusinessRuleException("Nguồn crawl đang bị tắt");
        }

        jdbc.update("update public.crawl_sources set last_status = 'running', last_crawled_at = now() where id = ?", sourceId);
        try {
            Set<String> knownSourceTestIds = loadKnownSourceTestIds(sourceId);
            CrawlBatchResult crawlResult = openSourceTestCrawler.crawlSelected(source, urls, knownSourceTestIds);
            if (crawlResult.documents().isEmpty()
                    && crawlResult.skippedKnownCount() == 0
                    && crawlResult.skippedIncompleteCount() > 0) {
                markCrawlFailed(sourceId);
                String detail = crawlResult.warnings().isEmpty()
                        ? "Không tìm thấy đề đủ nội dung"
                        : crawlResult.warnings().getFirst();
                throw new BusinessRuleException(detail);
            }

            int inserted = insertCrawledDocuments(sourceId, source, crawlResult.documents());
            jdbc.update("""
                    update public.crawl_sources
                    set total_crawled = total_crawled + ?, last_status = 'success', updated_at = now()
                    where id = ?
                    """, inserted, sourceId);

            return new CrawlSelectedResponse(
                    getSource(sourceId),
                    urls.size(),
                    inserted,
                    crawlResult.skippedKnownCount(),
                    crawlResult.skippedIncompleteCount(),
                    crawlResult.warnings()
            );
        } catch (BusinessRuleException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            markCrawlFailed(sourceId);
            throw new BusinessRuleException("Crawl các bài đã chọn thất bại: " + rootMessage(exception));
        }
    }

    @Transactional(noRollbackFor = BusinessRuleException.class)
    public CrawlSourceDto triggerCrawl(UUID sourceId) {
        var source = getSource(sourceId);
        if (!source.isActive()) {
            throw new BusinessRuleException("Nguồn crawl đang bị tắt");
        }

        jdbc.update("update public.crawl_sources set last_status = 'running', last_crawled_at = now() where id = ?", sourceId);
        try {
            Set<String> knownSourceTestIds = loadKnownSourceTestIds(sourceId);

            CrawlBatchResult crawlResult = openSourceTestCrawler.crawl(source, knownSourceTestIds);
            if (crawlResult.documents().isEmpty()
                    && crawlResult.skippedKnownCount() == 0
                    && crawlResult.skippedIncompleteCount() > 0) {
                markCrawlFailed(sourceId);
                String detail = crawlResult.warnings().isEmpty()
                        ? "Không tìm thấy đề đủ nội dung"
                        : crawlResult.warnings().getFirst();
                throw new BusinessRuleException(detail);
            }
            if (crawlResult.documents().isEmpty()
                    && crawlResult.skippedKnownCount() == 0
                    && crawlResult.discoveredCount() == 0) {
                markCrawlFailed(sourceId);
                throw new BusinessRuleException("Không phát hiện được liên kết đề chi tiết từ nguồn crawl");
            }

            int inserted = insertCrawledDocuments(sourceId, source, crawlResult.documents());

            jdbc.update("""
                    update public.crawl_sources
                    set total_crawled = total_crawled + ?, last_status = 'success', updated_at = now()
                    where id = ?
                    """, inserted, sourceId);
            return getSource(sourceId);
        } catch (BusinessRuleException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            markCrawlFailed(sourceId);
            throw new BusinessRuleException("Crawl nguồn thất bại: " + rootMessage(exception));
        }
    }

    private Set<String> loadKnownSourceTestIds(UUID sourceId) {
        return new HashSet<>(jdbc.queryForList("""
                select source_test_id
                from public.raw_crawled_tests
                where source_id = ? and source_test_id is not null
                """, String.class, sourceId));
    }

    private int insertCrawledDocuments(UUID sourceId, CrawlSourceDto source, List<CrawledTestDocument> documents) {
        int inserted = 0;
        for (CrawledTestDocument document : documents) {
            Map<String, Object> rawPayload = new LinkedHashMap<>();
            rawPayload.put("extracted_text", document.extractedText());
            rawPayload.put("html", document.html());
            rawPayload.put("canonical_url", document.sourceUrl());
            rawPayload.put("question_count", document.questionCount());
            rawPayload.put("content_hash", document.contentHash());
            rawPayload.put("metadata", document.metadata());
            rawPayload.put("crawled_at", OffsetDateTime.now().toString());
            rawPayload.put("crawler_type", source.crawlerType());

            inserted += jdbc.update("""
                    insert into public.raw_crawled_tests
                        (source_id, source_test_id, title, skill, source_url, raw_payload, status)
                    values (?, ?, ?, cast(? as public.skill_type), ?, cast(? as jsonb), 'pending')
                    on conflict (source_id, source_test_id) where source_test_id is not null do nothing
                    """,
                    sourceId,
                    document.sourceTestId(),
                    document.title(),
                    source.targetSkill().name(),
                    document.sourceUrl(),
                    json(rawPayload)
            );
        }
        return inserted;
    }

    private void markCrawlFailed(UUID sourceId) {
        jdbc.update("""
                update public.crawl_sources
                set last_status = 'failed', updated_at = now()
                where id = ?
                """, sourceId);
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    // -------------------------------------------------------------------------
    // RAW CRAWLED TESTS STAGING AREA
    // -------------------------------------------------------------------------

    public PageResponse<RawCrawledTestDto> listRawTests(String query, SkillType skill, String status, UUID sourceId, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);

        var where = new StringBuilder(" where 1=1");
        var args = new ArrayList<Object>();

        if (query != null && !query.isBlank()) {
            where.append(" and lower(r.title) like ?");
            args.add("%" + query.trim().toLowerCase(Locale.ROOT) + "%");
        }
        if (skill != null) {
            where.append(" and r.skill = cast(? as public.skill_type)");
            args.add(skill.name());
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            where.append(" and r.status = ?");
            args.add(status.trim().toLowerCase(Locale.ROOT));
        }
        if (sourceId != null) {
            where.append(" and r.source_id = ?");
            args.add(sourceId);
        }

        var countSql = "select count(*) from public.raw_crawled_tests r" + where;
        Long total = jdbc.queryForObject(countSql, Long.class, args.toArray());

        var selectSql = """
                select r.*, s.name as source_name
                from public.raw_crawled_tests r
                left join public.crawl_sources s on r.source_id = s.id
                """ + where + " order by r.crawled_at desc limit ? offset ?";

        var dataArgs = new ArrayList<>(args);
        dataArgs.add(safeSize);
        dataArgs.add(safePage * safeSize);

        List<RawCrawledTestDto> content = jdbc.query(selectSql, this::mapRawTest, dataArgs.toArray());
        long count = total == null ? 0 : total;
        int totalPages = (int) Math.ceil((double) count / safeSize);

        return new PageResponse<>(content, safePage, safeSize, count, totalPages, safePage == 0, safePage + 1 >= totalPages);
    }

    public Map<String, Long> getStagingStats() {
        var total = jdbc.queryForObject("select count(*) from public.raw_crawled_tests", Long.class);
        var reading = jdbc.queryForObject("select count(*) from public.raw_crawled_tests where skill = 'READING'", Long.class);
        var listening = jdbc.queryForObject("select count(*) from public.raw_crawled_tests where skill = 'LISTENING'", Long.class);
        var parsed = jdbc.queryForObject("select count(*) from public.raw_crawled_tests where status = 'parsed'", Long.class);
        var imported = jdbc.queryForObject("select count(*) from public.raw_crawled_tests where status = 'imported'", Long.class);
        var pending = jdbc.queryForObject("select count(*) from public.raw_crawled_tests where status = 'pending'", Long.class);

        return Map.of(
                "total", total != null ? total : 0L,
                "reading", reading != null ? reading : 0L,
                "listening", listening != null ? listening : 0L,
                "parsed", parsed != null ? parsed : 0L,
                "imported", imported != null ? imported : 0L,
                "pending", pending != null ? pending : 0L
        );
    }

    public RawCrawledTestDto getRawTest(UUID id) {
        var list = jdbc.query("""
                select r.*, s.name as source_name
                from public.raw_crawled_tests r
                left join public.crawl_sources s on r.source_id = s.id
                where r.id = ?
                """, this::mapRawTest, id);
        if (list.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy bài test thô");
        return list.getFirst();
    }

    @Transactional
    public RawCrawledTestDto parseRawTest(UUID id, AiParserProvider provider, String teacherInstructions) {
        return parseRawTest(id, provider, teacherInstructions, null);
    }

    @Transactional
    public RawCrawledTestDto parseRawTest(UUID id, AiParserProvider provider, String teacherInstructions, UUID actor) {
        var rawTest = getRawTest(id);
        String extractedText = "";

        if (rawTest.rawPayload() != null && rawTest.rawPayload().containsKey("extracted_text")) {
            extractedText = String.valueOf(rawTest.rawPayload().get("extracted_text"));
        } else if (rawTest.rawPayload() != null && rawTest.rawPayload().containsKey("html")) {
            extractedText = String.valueOf(rawTest.rawPayload().get("html"));
        } else {
            extractedText = rawTest.title();
        }

        String effectiveInstructions = (teacherInstructions != null && !teacherInstructions.isBlank())
                ? teacherInstructions
                : "Trích xuất đầy đủ passage, từng nhóm câu hỏi, đáp án đúng từ Answer Key, viết giải thích chi tiết bằng tiếng Việt và trích dẫn nguyên văn bằng chứng (evidenceQuote) từ passage cho mỗi câu hỏi.";

        AiTestParseRequest parseRequest = new AiTestParseRequest(
                extractedText,
                rawTest.skill(),
                "FULL_TEST",
                rawTest.title(),
                rawTest.sourceUrl(),
                provider != null ? provider : AiParserProvider.AUTO,
                effectiveInstructions
        );

        AiTestParseResponse parseResponse = actor != null
                ? aiParserService.parse(actor, parseRequest)
                : aiParserService.parse(parseRequest);
        requireCompleteQuestionSet(rawTest.skill(), rawTest.rawPayload(), parseResponse.questionCount());

        // Convert parsed structure to JSON map
        com.fasterxml.jackson.databind.node.ObjectNode parsedStructure = objectMapper.valueToTree(parseResponse);
        if (rawTest.rawPayload().get("html") instanceof String html && !html.isBlank()) {
            CrawlSourceFidelity.apply(parsedStructure, html, rawTest.sourceUrl());
        }

        jdbc.update("""
                update public.raw_crawled_tests
                set parsed_structure = cast(? as jsonb), status = 'parsed', error_message = null
                where id = ?
                """, json(parsedStructure), id);

        return getRawTest(id);
    }

    @Transactional
    public RawCrawledTestDto importRawTestToTestBank(UUID id, UUID actor) {
        var rawTest = getRawTest(id);
        if (rawTest.parsedStructure() == null || rawTest.parsedStructure().isEmpty()) {
            // Auto parse with AI (falls back to offline regex automatically if AI is unavailable)
            rawTest = parseRawTest(
                    id,
                    AiParserProvider.AUTO,
                    "Import tự động từ Crawl Hub: trích xuất đầy đủ passage, câu hỏi, đáp án đúng từ Answer Key, giải thích chi tiết bằng tiếng Việt và bằng chứng trích dẫn từ passage.",
                    actor
            );
        }
        Object parsedCount = rawTest.parsedStructure().get("questionCount");
        requireCompleteQuestionSet(rawTest.skill(), rawTest.rawPayload(),
                parsedCount instanceof Number number ? number.intValue() : 0);

        @SuppressWarnings("unchecked")
        Map<String, Object> builderContent = (Map<String, Object>) rawTest.parsedStructure().get("builderContent");
        if (builderContent == null) builderContent = Map.of();

        TestBankRequest createRequest = new TestBankRequest(
                rawTest.title(),
                "Nhập tự động từ kho Crawl Hub: " + (rawTest.sourceName() != null ? rawTest.sourceName() : "Nguồn Open Source"),
                rawTest.skill(),
                (rawTest.parsedStructure() != null && rawTest.parsedStructure().get("testType") instanceof String s && !s.isBlank()) ? s : "FULL_TEST",
                (rawTest.parsedStructure() != null && rawTest.parsedStructure().get("durationMinutes") instanceof Number n && n.intValue() > 0) ? n.intValue() : 60,
                "v1.0",
                List.of("CRAWLED", rawTest.skill().name()),
                builderContent,
                1
        );

        TestBankResponse createdTest = testBankService.create(createRequest, actor);

        jdbc.update("""
                update public.raw_crawled_tests
                set imported_test_id = ?, status = 'imported', imported_at = now()
                where id = ?
                """, createdTest.id(), id);

        return getRawTest(id);
    }

    static void requireCompleteQuestionSet(SkillType skill, Map<String, Object> rawPayload, int parsedCount) {
        if (skill != SkillType.READING && skill != SkillType.LISTENING) return;
        Object sourceCount = rawPayload == null ? null : rawPayload.get("question_count");
        if (!(sourceCount instanceof Number number) || number.intValue() <= 0) return;
        int expected = number.intValue();
        if (parsedCount != expected) {
            throw new BusinessRuleException("Bài nguồn có " + expected + " câu nhưng mới phân tách được "
                    + parsedCount + " câu. Hãy kiểm tra dữ liệu gốc và phân tách lại trước khi lưu bản nháp.");
        }
    }

    @Transactional
    public RawCrawledTestDto updateRawTestStatus(UUID id, String status) {
        getRawTest(id);
        jdbc.update("update public.raw_crawled_tests set status = ? where id = ?", status.trim().toLowerCase(Locale.ROOT), id);
        return getRawTest(id);
    }

    @Transactional
    public void deleteRawTest(UUID id) {
        jdbc.update("delete from public.raw_crawled_tests where id = ?", id);
    }

    // -------------------------------------------------------------------------
    // ROW MAPPERS & UTILS
    // -------------------------------------------------------------------------

    private CrawlSourceDto mapSource(ResultSet rs, int rowNum) throws SQLException {
        String skillStr = rs.getString("target_skill");
        return new CrawlSourceDto(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("source_url"),
                rs.getString("crawler_type"),
                skillStr != null ? SkillType.valueOf(skillStr.trim().toUpperCase(Locale.ROOT)) : SkillType.READING,
                jsonToMap(rs.getString("config")),
                rs.getString("schedule_cron"),
                rs.getBoolean("is_active"),
                rs.getObject("last_crawled_at", OffsetDateTime.class),
                rs.getString("last_status"),
                rs.getInt("total_crawled"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    private RawCrawledTestDto mapRawTest(ResultSet rs, int rowNum) throws SQLException {
        String skillStr = rs.getString("skill");
        return new RawCrawledTestDto(
                rs.getObject("id", UUID.class),
                rs.getObject("source_id", UUID.class),
                rs.getString("source_name"),
                rs.getString("source_test_id"),
                rs.getString("title"),
                skillStr != null ? SkillType.valueOf(skillStr.trim().toUpperCase(Locale.ROOT)) : SkillType.READING,
                rs.getString("source_url"),
                rs.getString("status"),
                rs.getObject("imported_test_id", UUID.class),
                rs.getString("error_message"),
                rs.getObject("crawled_at", OffsetDateTime.class),
                rs.getObject("imported_at", OffsetDateTime.class),
                jsonToMap(rs.getString("raw_payload")),
                jsonToMap(rs.getString("parsed_structure"))
        );
    }

    private Map<String, Object> jsonToMap(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(rawJson, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
