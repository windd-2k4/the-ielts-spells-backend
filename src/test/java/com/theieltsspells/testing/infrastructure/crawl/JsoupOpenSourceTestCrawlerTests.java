package com.theieltsspells.testing.infrastructure.crawl;

import com.theieltsspells.shared.persistence.enums.SkillType;
import com.theieltsspells.testing.application.dto.CrawlSourceDto;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsoupOpenSourceTestCrawlerTests {

    @Test
    void discoversUniqueDetailPagesAndRejectsIncompleteTests() {
        URI listingUri = URI.create("https://mini-ielts.com/reading");
        URI completeUri = URI.create("https://mini-ielts.com/1518/reading/australian-artist-margaret-preston");
        URI incompleteUri = URI.create("https://mini-ielts.com/1519/reading/incomplete-test");
        Map<String, FetchedPage> pages = new HashMap<>();
        pages.put(listingUri.toString(), page(listingUri, """
                <html><body>
                  <a href="/1518/reading/australian-artist-margaret-preston">Test</a>
                  <a href="/1518/reading/australian-artist-margaret-preston?utm_source=duplicate">Duplicate card link</a>
                  <a href="/1518/reading/australian-artist-margaret-preston/solution">Solution</a>
                  <a href="/1519/reading/incomplete-test">Incomplete</a>
                </body></html>
                """));
        pages.put(completeUri.toString(), page(completeUri, completeTestHtml()));
        pages.put(incompleteUri.toString(), page(incompleteUri, """
                <div class="readingPassage"><h2>Incomplete test</h2><p>Short passage.</p></div>
                <div class="exam-content"><h2>Questions 1 - 2</h2><p>1 First?</p><p>2 Second?</p></div>
                """));

        JsoupOpenSourceTestCrawler crawler = new JsoupOpenSourceTestCrawler(uri -> {
            FetchedPage result = pages.get(uri.toString());
            if (result == null) {
                throw new IllegalArgumentException("Unexpected URI " + uri);
            }
            return result;
        });

        var result = crawler.crawl(source(Map.of(
                "maxListingPages", 1,
                "minTextLength", 500,
                "minQuestionCount", 3,
                "minQuestionTextLength", 50
        )), Set.of());

        assertThat(result.discoveredCount()).isEqualTo(2);
        assertThat(result.documents()).hasSize(1);
        assertThat(result.skippedIncompleteCount()).isEqualTo(1);
        assertThat(result.warnings()).singleElement().asString().contains("incomplete-test");
        assertThat(result.documents().getFirst().title()).isEqualTo("Australian artist Margaret Preston");
        assertThat(result.documents().getFirst().sourceUrl()).isEqualTo(completeUri.toString());
        assertThat(result.documents().getFirst().questionCount()).isEqualTo(3);
        assertThat(result.documents().getFirst().extractedText())
                .contains("Australian artist Margaret Preston", "Questions 1 - 3", "1 First question?");
        assertThat(result.documents().getFirst().html()).contains("readingPassage", "exam-content");
        assertThat(result.documents().getFirst().metadata()).containsEntry("complete", true);
    }

    @Test
    void skipsAlreadyKnownSourceTestIdInsteadOfFetchingItAgain() {
        URI listingUri = URI.create("https://mini-ielts.com/reading");
        URI detailUri = URI.create("https://mini-ielts.com/1518/reading/australian-artist-margaret-preston");
        Map<String, Integer> fetchCounts = new HashMap<>();
        CrawlPageFetcher fetcher = uri -> {
            fetchCounts.merge(uri.toString(), 1, Integer::sum);
            if (uri.equals(listingUri)) {
                return page(uri, "<a href=\"/1518/reading/australian-artist-margaret-preston\">Test</a>");
            }
            if (uri.equals(detailUri)) {
                return page(uri, completeTestHtml());
            }
            throw new IllegalArgumentException("Unexpected URI " + uri);
        };
        JsoupOpenSourceTestCrawler crawler = new JsoupOpenSourceTestCrawler(fetcher);
        CrawlSourceDto source = source(Map.of(
                "maxListingPages", 1,
                "minTextLength", 500,
                "minQuestionCount", 3,
                "minQuestionTextLength", 50
        ));

        var firstRun = crawler.crawl(source, Set.of());
        var secondRun = crawler.crawl(source, Set.of(firstRun.documents().getFirst().sourceTestId()));

        assertThat(secondRun.documents()).isEmpty();
        assertThat(secondRun.skippedKnownCount()).isEqualTo(1);
        assertThat(fetchCounts.get(detailUri.toString())).isEqualTo(1);
    }

    @Test
    void discoversListingItemsWithAlreadyCrawledFlagsAndCrawlsOnlySelectedUrls() {
        URI page1Uri = URI.create("https://mini-ielts.com/reading");
        URI page2Uri = URI.create("https://mini-ielts.com/reading?page=2");
        URI firstUri = URI.create("https://mini-ielts.com/1518/reading/australian-artist-margaret-preston");
        URI secondUri = URI.create("https://mini-ielts.com/1520/reading/urban-farming-future");
        Map<String, Integer> fetchCounts = new HashMap<>();

        JsoupOpenSourceTestCrawler crawler = new JsoupOpenSourceTestCrawler(uri -> {
            fetchCounts.merge(uri.toString(), 1, Integer::sum);
            if (uri.equals(page1Uri)) {
                return page(uri, """
                        <html><body>
                          <a href="/1518/reading/australian-artist-margaret-preston">Australian artist Margaret Preston</a>
                          <a href="/1520/reading/urban-farming-future">Test</a>
                          <a href="/reading?page=2">Next</a>
                        </body></html>
                        """);
            }
            if (uri.equals(page2Uri)) {
                return page(uri, """
                        <html><body>
                          <a href="/1521/reading/deep-sea-exploration">Deep Sea Exploration</a>
                        </body></html>
                        """);
            }
            if (uri.equals(secondUri)) {
                return page(uri, completeTestHtml());
            }
            throw new IllegalArgumentException("Unexpected URI " + uri);
        });

        CrawlSourceDto source = source(Map.of(
                "maxListingPages", 1,
                "minTextLength", 500,
                "minQuestionCount", 3,
                "minQuestionTextLength", 50
        ));

        var initialDiscover = crawler.discover(source, 1, Set.of());
        assertThat(initialDiscover.page()).isEqualTo(1);
        assertThat(initialDiscover.hasMorePages()).isTrue();
        assertThat(initialDiscover.items()).hasSize(2);
        assertThat(initialDiscover.items().get(0).title()).isEqualTo("Australian artist Margaret Preston");
        assertThat(initialDiscover.items().get(1).title()).isEqualTo("Urban farming future");
        assertThat(initialDiscover.items()).allMatch(item -> !item.alreadyCrawled());

        String knownId = initialDiscover.items().get(0).sourceTestId();
        var page2Discover = crawler.discover(source, 2, Set.of(knownId));
        assertThat(page2Discover.page()).isEqualTo(2);
        assertThat(page2Discover.items()).singleElement().satisfies(item -> {
            assertThat(item.title()).isEqualTo("Deep Sea Exploration");
            assertThat(item.alreadyCrawled()).isFalse();
        });

        var selectedResult = crawler.crawlSelected(source, java.util.List.of(secondUri.toString()), Set.of(knownId));
        assertThat(selectedResult.documents()).hasSize(1);
        assertThat(selectedResult.documents().getFirst().sourceUrl()).isEqualTo(secondUri.toString());
        assertThat(fetchCounts).doesNotContainKey(firstUri.toString());

        assertThatThrownBy(() -> crawler.crawlSelected(source, java.util.List.of("https://evil.example.com/1/reading/x"), Set.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cùng domain");
    }

    @Test
    void usesRenderedFetcherForPlaywrightSourcesAndMatchesNewMiniIeltsTestSlugs() {
        URI listingUri = URI.create("https://mini-ielts.com/reading");
        URI detailUri = URI.create("https://mini-ielts.com/beauty-in-engineering/test");
        URI solutionUri = URI.create("https://mini-ielts.com/beauty-in-engineering/solution");
        CrawlPageFetcher fetcher = new CrawlPageFetcher() {
            @Override
            public FetchedPage fetch(URI uri) {
                throw new AssertionError("Should use fetchRendered for playwright crawlerType, not fetch: " + uri);
            }

            @Override
            public FetchedPage fetchRendered(URI uri) {
                if (uri.equals(listingUri)) {
                    return page(uri, "<a href=\"/beauty-in-engineering/test\">Take test</a>");
                }
                if (uri.equals(solutionUri)) {
                    String passage = "Margaret Preston developed a distinctive Australian visual language through colour and form. ".repeat(12);
                    return page(uri, """
                            <html><head><title>Free IELTS Practice Tests | Mini-IELTS</title></head><body>
                              <main>
                                <h1>Solution</h1>
                                <p>Test name: Beauty in Engineering</p>
                                <h2>ANSWER KEY</h2>
                                <p>1</p><p>c</p>
                                <p>2</p><p>e</p>
                                <p>3</p><p>b</p>
                                <h2>EXAM REVIEW</h2>
                                <p>%s</p>
                                <h3>Questions 1-3</h3>
                                <p>1 First question?</p>
                                <p>2 Second question?</p>
                                <p>3 Third question?</p>
                                <h2>Other IELTS Reading Tests</h2>
                                <p>Noise footer</p>
                              </main>
                            </body></html>
                            """.formatted(passage));
                }
                throw new IllegalArgumentException("Unexpected URI " + uri);
            }
        };

        JsoupOpenSourceTestCrawler crawler = new JsoupOpenSourceTestCrawler(fetcher);
        OffsetDateTime now = OffsetDateTime.parse("2026-10-05T10:00:00+07:00");
        CrawlSourceDto playwrightSource = new CrawlSourceDto(
                UUID.randomUUID(),
                "Mini IELTS Reading",
                "https://mini-ielts.com/reading",
                "playwright",
                SkillType.READING,
                Map.of("minTextLength", 500, "minQuestionCount", 3, "minQuestionTextLength", 50),
                null,
                true,
                null,
                null,
                0,
                now,
                now
        );

        var discovered = crawler.discover(playwrightSource, 1, Set.of());
        assertThat(discovered.items()).singleElement().satisfies(item -> {
            assertThat(item.sourceUrl()).isEqualTo(detailUri.toString());
            assertThat(item.title()).isEqualTo("Beauty in engineering");
        });

        var crawled = crawler.crawlSelected(playwrightSource, java.util.List.of(detailUri.toString()), Set.of());
        assertThat(crawled.documents()).singleElement().satisfies(doc -> {
            assertThat(doc.sourceUrl()).isEqualTo(detailUri.toString());
            assertThat(doc.title()).isEqualTo("Beauty in Engineering");
            assertThat(doc.extractedText()).contains("Answer Key:", "1: c", "2: e", "3: b");
            assertThat(doc.extractedText()).doesNotContain("Other IELTS Reading Tests", "Noise footer");
        });
    }

    private static CrawlSourceDto source(Map<String, Object> config) {
        OffsetDateTime now = OffsetDateTime.parse("2026-10-05T10:00:00+07:00");
        return new CrawlSourceDto(
                UUID.randomUUID(),
                "mini ielts",
                "https://mini-ielts.com/reading",
                "OPEN_REF",
                SkillType.READING,
                config,
                null,
                true,
                null,
                null,
                0,
                now,
                now
        );
    }

    private static FetchedPage page(URI uri, String body) {
        return new FetchedPage(uri, "text/html", body);
    }

    private static String completeTestHtml() {
        String passage = "Margaret Preston developed a distinctive Australian visual language through colour and form. ".repeat(12);
        return """
                <html><head><title>Fallback title</title></head><body>
                  <div class="readingPassage">
                    <h2>Australian artist Margaret Preston</h2>
                    <p>%s</p>
                  </div>
                  <div class="exam-content">
                    <h2>Questions 1 - 3</h2>
                    <p>1 First question?</p>
                    <p>2 Second question?</p>
                    <p>3 Third question?</p>
                  </div>
                </body></html>
                """.formatted(passage);
    }
}
