package com.theieltsspells.testing.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.persistence.enums.SkillType;
import com.theieltsspells.testing.application.crawl.CrawlDiscoverBatchResult;
import com.theieltsspells.testing.application.crawl.DiscoveredCrawlCandidate;
import com.theieltsspells.testing.application.crawl.OpenSourceTestCrawler;
import com.theieltsspells.testing.application.dto.SaveCrawlSourceRequest;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CrawlHubApplicationServiceTests {

    @Test
    void refusesToImportWhenParserOmitsQuestionsFoundInSource() {
        Map<String, Object> source = Map.of("question_count", 14);

        assertThatThrownBy(() -> CrawlHubApplicationService.requireCompleteQuestionSet(
                SkillType.READING, source, 11))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("14 câu")
                .hasMessageContaining("11 câu");

        CrawlHubApplicationService.requireCompleteQuestionSet(SkillType.READING, source, 14);
        CrawlHubApplicationService.requireCompleteQuestionSet(SkillType.WRITING, source, 1);
    }

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AiTestParserService aiParserService = mock(AiTestParserService.class);
    private final TestBankApplicationService testBankService = mock(TestBankApplicationService.class);
    private final OpenSourceTestCrawler crawler = mock(OpenSourceTestCrawler.class);

    private final CrawlHubApplicationService service = new CrawlHubApplicationService(
            jdbc, objectMapper, aiParserService, testBankService, crawler
    );

    @Test
    void rejectsInvalidUrlEngineOrRegexWhenCreatingSource() {
        assertThatThrownBy(() -> service.createSource(new SaveCrawlSourceRequest(
                "Bad URL",
                "mini-ielts.com/reading",
                "api",
                SkillType.READING,
                Map.of(),
                null,
                true
        )))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("http://");

        assertThatThrownBy(() -> service.createSource(new SaveCrawlSourceRequest(
                "Bad Engine",
                "https://mini-ielts.com/reading",
                "unknown-engine",
                SkillType.READING,
                Map.of(),
                null,
                true
        )))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("engine");

        assertThatThrownBy(() -> service.createSource(new SaveCrawlSourceRequest(
                "Bad Regex",
                "https://mini-ielts.com/reading",
                "api",
                SkillType.READING,
                Map.of("detailUrlRegex", "[unclosed"),
                null,
                true
        )))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Regex");

        verifyNoInteractions(jdbc);
    }

    @Test
    void previewsDiscoveredItemsWithoutPersistingSource() {
        when(crawler.discover(any(), eq(1), eq(Set.of()))).thenReturn(new CrawlDiscoverBatchResult(
                1,
                true,
                List.of(new DiscoveredCrawlCandidate(
                        "id-1",
                        "Sample Reading Test",
                        "https://example.com/reading/sample-test",
                        false
                ))
        ));

        var response = service.previewDiscoverSource(new SaveCrawlSourceRequest(
                "  Example Reading  ",
                " https://example.com/reading ",
                "API",
                SkillType.READING,
                Map.of("detailLinkSelector", "a.test-link", "blankKey", "   "),
                null,
                true
        ), 1);

        assertThat(response.sourceId()).isNull();
        assertThat(response.sourceName()).isEqualTo("Example Reading");
        assertThat(response.hasMorePages()).isTrue();
        assertThat(response.items()).singleElement().satisfies(item -> {
            assertThat(item.title()).isEqualTo("Sample Reading Test");
            assertThat(item.alreadyCrawled()).isFalse();
        });
        verifyNoInteractions(jdbc);
    }
}
