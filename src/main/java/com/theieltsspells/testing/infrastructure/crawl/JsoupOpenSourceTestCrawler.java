package com.theieltsspells.testing.infrastructure.crawl;

import com.theieltsspells.testing.application.crawl.CrawlBatchResult;
import com.theieltsspells.testing.application.crawl.CrawlDiscoverBatchResult;
import com.theieltsspells.testing.application.crawl.CrawledTestDocument;
import com.theieltsspells.testing.application.crawl.DiscoveredCrawlCandidate;
import com.theieltsspells.testing.application.crawl.OpenSourceTestCrawler;
import com.theieltsspells.testing.application.dto.CrawlSourceDto;
import com.theieltsspells.shared.persistence.enums.SkillType;
import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class JsoupOpenSourceTestCrawler implements OpenSourceTestCrawler {

    private static final Pattern QUESTION_RANGE = Pattern.compile("(?i)questions?\\s+(\\d{1,3})\\s*[-–—]\\s*(\\d{1,3})");
    private static final Pattern NUMBERED_QUESTION = Pattern.compile("(?m)^\\s*(\\d{1,3})[.)]\\s+\\S+");
    private static final String REMOVE_SELECTOR = String.join(", ",
            "script", "style", "noscript", "svg", "canvas", "nav", "footer",
            ".ads", ".formatbar", ".workspace", ".splitter", ".splitter-horizontal",
            "button", "input", "select", "textarea");

    private static final Set<String> GENERIC_LINK_LABELS = Set.of(
            "test", "practice", "start", "start test", "take test", "do test", "read more", "view", "open", "reading", "listening"
    );

    private final CrawlPageFetcher pageFetcher;

    @Override
    public CrawlBatchResult crawl(CrawlSourceDto source, Set<String> knownSourceTestIds) {
        URI sourceUri = parseUri(source.sourceUrl());
        CrawlConfiguration configuration = CrawlConfiguration.from(source, sourceUri);
        Set<String> knownIds = knownSourceTestIds == null ? Set.of() : knownSourceTestIds;

        LinkedHashMap<String, URI> candidates = new LinkedHashMap<>();
        Set<String> discoveredIds = new HashSet<>();
        int skippedKnown = 0;

        if (configuration.detailUrlPattern().matcher(sourceUri.getPath()).matches()) {
            String sourceTestId = stableId(canonicalize(sourceUri).toString());
            discoveredIds.add(sourceTestId);
            if (knownIds.contains(sourceTestId)) {
                skippedKnown++;
            } else {
                candidates.put(sourceTestId, canonicalize(sourceUri));
            }
        } else {
            int startPage = 1;
            for (int pageOffset = 0;
                 pageOffset < configuration.maxListingPages() && candidates.size() < configuration.maxItemsPerRun();
                 pageOffset++) {
                URI listingUri = pageOffset == 0 && startPage == 1
                        ? sourceUri
                        : withPage(sourceUri, configuration.pageParameter(), startPage + pageOffset);
                FetchedPage listingPage = fetchPage(listingUri, source);
                Document listing = Jsoup.parse(listingPage.body(), listingPage.uri().toString());
                for (Element link : listing.select(configuration.detailLinkSelector())) {
                    URI detailUri = resolveMatchingDetailUri(link, sourceUri, configuration);
                    if (detailUri == null) {
                        continue;
                    }
                    String sourceTestId = stableId(detailUri.toString());
                    if (!discoveredIds.add(sourceTestId)) {
                        continue;
                    }
                    if (knownIds.contains(sourceTestId)) {
                        skippedKnown++;
                        continue;
                    }
                    candidates.put(sourceTestId, detailUri);
                    if (candidates.size() >= configuration.maxItemsPerRun()) {
                        break;
                    }
                }
            }
        }

        return extractDocuments(source, candidates, configuration, discoveredIds.size(), skippedKnown);
    }

    @Override
    public CrawlDiscoverBatchResult discover(CrawlSourceDto source, int page, Set<String> knownSourceTestIds) {
        int safePage = Math.max(1, page);
        URI sourceUri = parseUri(source.sourceUrl());
        CrawlConfiguration configuration = CrawlConfiguration.from(source, sourceUri);
        Set<String> knownIds = knownSourceTestIds == null ? Set.of() : knownSourceTestIds;

        if (configuration.detailUrlPattern().matcher(sourceUri.getPath()).matches()) {
            URI canonical = canonicalize(sourceUri);
            String sourceTestId = stableId(canonical.toString());
            String title = source.name() != null && !source.name().isBlank()
                    ? source.name().trim()
                    : humanizeSlug(canonical.getPath());
            return new CrawlDiscoverBatchResult(
                    1,
                    false,
                    List.of(new DiscoveredCrawlCandidate(sourceTestId, title, canonical.toString(), knownIds.contains(sourceTestId)))
            );
        }

        URI listingUri = safePage == 1 || configuration.pageParameter() == null
                ? sourceUri
                : withPage(sourceUri, configuration.pageParameter(), safePage);
        FetchedPage listingPage = fetchPage(listingUri, source);
        Document listing = Jsoup.parse(listingPage.body(), listingPage.uri().toString());

        Map<String, DiscoveredCrawlCandidate> candidates = new LinkedHashMap<>();
        for (Element link : listing.select(configuration.detailLinkSelector())) {
            URI detailUri = resolveMatchingDetailUri(link, sourceUri, configuration);
            if (detailUri == null) {
                continue;
            }
            String sourceTestId = stableId(detailUri.toString());
            String title = extractCandidateTitle(link, detailUri);
            DiscoveredCrawlCandidate existing = candidates.get(sourceTestId);
            if (existing == null || (isFallbackTitle(existing.title(), detailUri) && !isFallbackTitle(title, detailUri))) {
                candidates.put(sourceTestId, new DiscoveredCrawlCandidate(
                        sourceTestId,
                        title,
                        detailUri.toString(),
                        knownIds.contains(sourceTestId)
                ));
            }
        }

        boolean hasMorePages = configuration.pageParameter() != null
                && !candidates.isEmpty()
                && (hasNextPageLink(listing, configuration.pageParameter(), safePage + 1)
                || safePage < configuration.maxListingPages());

        return new CrawlDiscoverBatchResult(safePage, hasMorePages, List.copyOf(candidates.values()));
    }

    @Override
    public CrawlBatchResult crawlSelected(CrawlSourceDto source, List<String> selectedUrls, Set<String> knownSourceTestIds) {
        if (selectedUrls == null || selectedUrls.isEmpty()) {
            return new CrawlBatchResult(List.of(), 0, 0, 0, List.of());
        }
        URI sourceUri = parseUri(source.sourceUrl());
        CrawlConfiguration configuration = CrawlConfiguration.from(source, sourceUri);
        Set<String> knownIds = knownSourceTestIds == null ? Set.of() : knownSourceTestIds;

        LinkedHashMap<String, URI> candidates = new LinkedHashMap<>();
        Set<String> discoveredIds = new HashSet<>();
        int skippedKnown = 0;

        for (String rawUrl : selectedUrls) {
            if (rawUrl == null || rawUrl.isBlank()) {
                continue;
            }
            URI detailUri = parseUri(rawUrl);
            if (!sameHost(sourceUri, detailUri)) {
                throw new IllegalArgumentException("URL bài viết không thuộc cùng domain với nguồn crawl: " + detailUri.getHost());
            }
            String sourceTestId = stableId(detailUri.toString());
            if (!discoveredIds.add(sourceTestId)) {
                continue;
            }
            if (knownIds.contains(sourceTestId)) {
                skippedKnown++;
                continue;
            }
            candidates.put(sourceTestId, detailUri);
        }

        return extractDocuments(source, candidates, configuration, discoveredIds.size(), skippedKnown);
    }

    private FetchedPage fetchPage(URI uri, CrawlSourceDto source) {
        if (source != null && "playwright".equalsIgnoreCase(source.crawlerType())) {
            return pageFetcher.fetchRendered(uri);
        }
        return pageFetcher.fetch(uri);
    }

    private CrawlBatchResult extractDocuments(
            CrawlSourceDto source,
            Map<String, URI> candidates,
            CrawlConfiguration configuration,
            int discoveredCount,
            int skippedKnown
    ) {
        List<CrawledTestDocument> documents = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int skippedIncomplete = 0;

        for (Map.Entry<String, URI> candidate : candidates.entrySet()) {
            try {
                CrawledTestDocument document = extract(source, candidate.getKey(), candidate.getValue(), configuration);
                if (document.extractedText().length() < configuration.minTextLength()
                        || document.questionCount() < configuration.minQuestionCount()) {
                    skippedIncomplete++;
                    warnings.add("Bỏ qua đề chưa đủ nội dung: " + candidate.getValue()
                            + " (" + document.questionCount() + " câu, " + document.extractedText().length() + " ký tự)");
                    continue;
                }
                documents.add(document);
            } catch (RuntimeException exception) {
                skippedIncomplete++;
                warnings.add("Không đọc được đề " + candidate.getValue() + ": " + rootMessage(exception));
            }
        }

        return new CrawlBatchResult(
                documents,
                discoveredCount,
                skippedKnown,
                skippedIncomplete,
                warnings
        );
    }

    private URI resolveMatchingDetailUri(Element link, URI sourceUri, CrawlConfiguration configuration) {
        String href = link.attr("abs:href");
        if (href.isBlank()) {
            return null;
        }
        URI detailUri;
        try {
            detailUri = canonicalize(URI.create(href));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        if (!sameHost(sourceUri, detailUri)
                || !configuration.detailUrlPattern().matcher(detailUri.getPath()).matches()) {
            return null;
        }
        return detailUri;
    }

    private String extractCandidateTitle(Element link, URI detailUri) {
        String text = link.text().replaceAll("\\s+", " ").trim();
        if (!text.isBlank() && !GENERIC_LINK_LABELS.contains(text.toLowerCase(Locale.ROOT))) {
            return text;
        }
        String attrTitle = link.attr("title").replaceAll("\\s+", " ").trim();
        if (!attrTitle.isBlank() && !GENERIC_LINK_LABELS.contains(attrTitle.toLowerCase(Locale.ROOT))) {
            return attrTitle;
        }
        return humanizeSlug(detailUri.getPath());
    }

    private boolean isFallbackTitle(String title, URI detailUri) {
        return title.equals(humanizeSlug(detailUri.getPath()));
    }

    private String humanizeSlug(String path) {
        if (path == null || path.isBlank()) {
            return "Untitled test";
        }
        String normalized = path.endsWith("/test") ? path.substring(0, path.length() - "/test".length()) : path;
        String slug = normalized.replaceAll(".*/", "").replace('-', ' ').trim();
        if (slug.isBlank()) {
            return "Untitled test";
        }
        return Character.toUpperCase(slug.charAt(0)) + slug.substring(1);
    }

    private boolean hasNextPageLink(Document listing, String pageParameter, int nextPage) {
        String encodedParam = URLEncoder.encode(pageParameter, StandardCharsets.UTF_8);
        String needle = encodedParam + "=" + nextPage;
        for (Element link : listing.select("a[href]")) {
            String href = link.attr("href");
            if (href.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private CrawledTestDocument extract(CrawlSourceDto source, String sourceTestId, URI detailUri, CrawlConfiguration configuration) {
        URI fetchUri = resolveExtractUri(detailUri);
        FetchedPage page = fetchPage(fetchUri, source);
        Document document = Jsoup.parse(page.body(), page.uri().toString());
        document.select(".login-wrapper").remove();
        Elements selectedRoots = document.select(configuration.contentSelector());
        List<Element> roots = selectedRoots.stream()
                .filter(element -> element.parents().stream().noneMatch(selectedRoots::contains))
                .toList();
        if (roots.isEmpty()) {
            throw new IllegalStateException("Không tìm thấy vùng nội dung bằng selector " + configuration.contentSelector());
        }

        int questionTextLength = 0;
        if (configuration.questionSelector() != null) {
            Elements questionRoots = document.select(configuration.questionSelector());
            if (questionRoots.isEmpty()) {
                throw new IllegalStateException("Không tìm thấy phần câu hỏi bằng selector " + configuration.questionSelector());
            }
            questionTextLength = questionRoots.stream()
                    .map(Element::clone)
                    .peek(element -> element.select(REMOVE_SELECTOR).remove())
                    .map(this::structuredText)
                    .map(this::normalizeLines)
                    .mapToInt(String::length)
                    .sum();
            if (questionTextLength < configuration.minQuestionTextLength()) {
                throw new IllegalStateException("Phần câu hỏi quá ngắn: " + questionTextLength + " ký tự");
            }
        }

        StringBuilder text = new StringBuilder();
        StringBuilder html = new StringBuilder();
        for (Element root : roots) {
            Element cleanRoot = root.clone();
            cleanRoot.select(REMOVE_SELECTOR).remove();
            String structured = structuredText(cleanRoot);
            if (!structured.isBlank()) {
                if (!text.isEmpty()) {
                    text.append("\n\n");
                    html.append("\n");
                }
                text.append(structured);
                html.append(cleanRoot.outerHtml());
            }
        }

        // Listening players may be siblings of the selected exam content.
        for (Element player : document.select("audio, [data-audio-url]")) {
            if (roots.stream().noneMatch(root -> root == player || player.parents().contains(root))) {
                html.append(player.outerHtml());
            }
        }
        String extractedText = normalizeLines(text.toString());
        if (isMiniIeltsHost(page.uri()) && page.uri().getPath() != null && page.uri().getPath().endsWith("/solution")) {
            extractedText = cleanMiniIeltsSolutionText(extractedText);
        }
        int questionCount = detectQuestionCount(extractedText);
        String title = extractTitle(document, configuration.titleSelector(), detailUri, extractedText);
        String canonicalUrl = canonicalize(detailUri).toString();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("question_count", questionCount);
        metadata.put("question_text_length", questionTextLength);
        metadata.put("text_length", extractedText.length());
        metadata.put("content_selector", configuration.contentSelector());
        metadata.put("canonical_url", canonicalUrl);
        metadata.put("complete", extractedText.length() >= configuration.minTextLength()
                && questionCount >= configuration.minQuestionCount());

        return new CrawledTestDocument(
                sourceTestId,
                title,
                canonicalUrl,
                extractedText,
                html.toString(),
                questionCount,
                stableId(extractedText),
                metadata
        );
    }

    private URI resolveExtractUri(URI detailUri) {
        if (isMiniIeltsHost(detailUri) && detailUri.getPath() != null && detailUri.getPath().endsWith("/test")) {
            String solutionPath = detailUri.getPath().substring(0, detailUri.getPath().length() - "/test".length()) + "/solution";
            try {
                return new URI(detailUri.getScheme(), null, detailUri.getHost(), detailUri.getPort(),
                        solutionPath, detailUri.getRawQuery(), null);
            } catch (Exception ignored) {
                return detailUri;
            }
        }
        return detailUri;
    }

    private static boolean isMiniIeltsHost(URI uri) {
        if (uri == null || uri.getHost() == null) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return host.equals("mini-ielts.com") || host.endsWith(".mini-ielts.com");
    }

    private String cleanMiniIeltsSolutionText(String rawText) {
        List<String> lines = Arrays.asList(rawText.split("\\R"));
        List<String> out = new ArrayList<>();
        boolean inAnswerKey = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.equalsIgnoreCase("Other IELTS Reading Tests")
                    || line.equalsIgnoreCase("Other IELTS Listening Tests")
                    || line.equalsIgnoreCase("Login to Mini-IELTS")) {
                break;
            }
            if (line.equalsIgnoreCase("Share:") || line.equalsIgnoreCase("Copy URL")) {
                continue;
            }
            if (line.equalsIgnoreCase("ANSWER KEY")) {
                inAnswerKey = true;
                out.add("Answer Key:");
                continue;
            }
            if (line.equalsIgnoreCase("EXAM REVIEW")) {
                inAnswerKey = false;
                continue;
            }
            if (inAnswerKey && line.matches("\\d{1,2}") && i + 1 < lines.size()) {
                String answer = lines.get(++i).trim();
                out.add(line + ": " + answer);
                continue;
            }
            out.add(line);
        }
        return String.join("\n", out);
    }

    private String extractTitle(Document document, String titleSelector, URI detailUri, String extractedText) {
        if (extractedText != null) {
            for (String line : extractedText.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.regionMatches(true, 0, "Test name:", 0, "Test name:".length())) {
                    String parsed = trimmed.substring("Test name:".length()).trim();
                    if (!parsed.isBlank()) {
                        return parsed;
                    }
                }
            }
        }
        Element titleElement = document.selectFirst(titleSelector);
        String title = titleElement == null ? "" : titleElement.text().trim();
        if (title.isBlank() || title.equalsIgnoreCase("Solution") || title.equalsIgnoreCase("ANSWER KEY")) {
            Element openGraphTitle = document.selectFirst("meta[property=og:title]");
            title = openGraphTitle == null ? document.title() : openGraphTitle.attr("content").trim();
        }
        if (title.isBlank() || title.toLowerCase(Locale.ROOT).contains("free ielts practice tests")) {
            title = humanizeSlug(detailUri.getPath());
        }
        return title.replaceFirst("(?i)\\s*[-|]\\s*(IELTS|mini IELTS).*$", "").trim();
    }

    private int detectQuestionCount(String text) {
        Set<Integer> questionNumbers = new HashSet<>();
        Matcher rangeMatcher = QUESTION_RANGE.matcher(text);
        while (rangeMatcher.find()) {
            int first = Integer.parseInt(rangeMatcher.group(1));
            int last = Integer.parseInt(rangeMatcher.group(2));
            if (first > 0 && last >= first && last - first < 100) {
                for (int number = first; number <= last; number++) {
                    questionNumbers.add(number);
                }
            }
        }
        Matcher numberedMatcher = NUMBERED_QUESTION.matcher(text);
        while (numberedMatcher.find()) {
            questionNumbers.add(Integer.parseInt(numberedMatcher.group(1)));
        }
        return questionNumbers.size();
    }

    private String structuredText(Element root) {
        StringBuilder output = new StringBuilder();
        NodeTraversor.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof Element element) {
                    if ("br".equals(element.normalName()) || element.tag().isBlock()) {
                        appendLineBreak(output);
                    }
                } else if (node instanceof TextNode textNode) {
                    String value = textNode.text().replaceAll("\\s+", " ").trim();
                    if (!value.isBlank()) {
                        if (!output.isEmpty() && !Character.isWhitespace(output.charAt(output.length() - 1))) {
                            output.append(' ');
                        }
                        output.append(value);
                    }
                }
            }

            @Override
            public void tail(Node node, int depth) {
                if (node instanceof Element element && element.tag().isBlock()) {
                    appendLineBreak(output);
                }
            }
        }, root);
        return output.toString();
    }

    private void appendLineBreak(StringBuilder output) {
        if (!output.isEmpty() && output.charAt(output.length() - 1) != '\n') {
            output.append('\n');
        }
    }

    private String normalizeLines(String value) {
        return Arrays.stream(value.replace('\u00a0', ' ').split("\\R"))
                .map(line -> line.replaceAll("\\s+", " ").trim())
                .filter(line -> !line.isBlank())
                .reduce((left, right) -> left + "\n" + right)
                .orElse("");
    }

    private URI parseUri(String value) {
        try {
            URI uri = URI.create(value.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw new IllegalArgumentException();
            }
            return canonicalize(uri);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("URL nguồn crawl không hợp lệ: " + value, exception);
        }
    }

    private URI canonicalize(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null || uri.getPath().isBlank() ? "/" : uri.getPath();
        if (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        String query = cleanQuery(uri.getRawQuery());
        try {
            return new URI(scheme, null, host, uri.getPort(), path, query, null);
        } catch (Exception exception) {
            throw new IllegalArgumentException("Không thể chuẩn hóa URL: " + uri, exception);
        }
    }

    private String cleanQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        String cleaned = Arrays.stream(rawQuery.split("&"))
                .filter(part -> {
                    String key = part.split("=", 2)[0].toLowerCase(Locale.ROOT);
                    return !key.startsWith("utm_") && !key.equals("fbclid") && !key.equals("gclid");
                })
                .reduce((left, right) -> left + "&" + right)
                .orElse("");
        return cleaned.isBlank() ? null : cleaned;
    }

    private URI withPage(URI sourceUri, String pageParameter, int page) {
        if (pageParameter == null || pageParameter.isBlank()) {
            return sourceUri;
        }
        String encodedName = URLEncoder.encode(pageParameter, StandardCharsets.UTF_8);
        List<String> parts = new ArrayList<>();
        if (sourceUri.getRawQuery() != null && !sourceUri.getRawQuery().isBlank()) {
            for (String part : sourceUri.getRawQuery().split("&")) {
                if (!part.split("=", 2)[0].equals(encodedName)) {
                    parts.add(part);
                }
            }
        }
        parts.add(encodedName + "=" + page);
        try {
            return new URI(sourceUri.getScheme(), null, sourceUri.getHost(), sourceUri.getPort(),
                    sourceUri.getPath(), String.join("&", parts), null);
        } catch (Exception exception) {
            throw new IllegalArgumentException("Không thể tạo URL phân trang", exception);
        }
    }

    private boolean sameHost(URI left, URI right) {
        return left.getHost() != null && right.getHost() != null && left.getHost().equalsIgnoreCase(right.getHost());
    }

    private String stableId(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 không khả dụng", exception);
        }
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    private record CrawlConfiguration(
            int maxItemsPerRun,
            int maxListingPages,
            int minQuestionCount,
            int minTextLength,
            int minQuestionTextLength,
            String detailLinkSelector,
            Pattern detailUrlPattern,
            String contentSelector,
            String questionSelector,
            String titleSelector,
            String pageParameter
    ) {
        private static CrawlConfiguration from(CrawlSourceDto source, URI sourceUri) {
            Map<String, Object> config = source.config() == null ? Map.of() : source.config();
            boolean miniIelts = sourceUri.getHost().equalsIgnoreCase("mini-ielts.com")
                    || sourceUri.getHost().toLowerCase(Locale.ROOT).endsWith(".mini-ielts.com");
            String skill = source.targetSkill().name().toLowerCase(Locale.ROOT);
            boolean miniIeltsReading = miniIelts && source.targetSkill() == SkillType.READING;
            String defaultDetailPattern = miniIelts
                    ? "^/(?:\\d+/" + Pattern.quote(skill) + "/[^/?#]+|[^/?#]+/test)$"
                    : "(?i)^/.*/?" + Pattern.quote(skill) + "/[^/?#]+$";
            String defaultContentSelector = miniIeltsReading
                    ? ".readingPassage, .exam-content, main, article"
                    : "article, main, .entry-content, .post-content, .test-container";
            String defaultQuestionSelector = null;
            String defaultTitleSelector = miniIeltsReading ? ".readingPassage h2, h1, main h2" : "h1, article h2, main h2";
            return new CrawlConfiguration(
                    integer(config, "maxItemsPerRun", 10, 1, 25),
                    integer(config, "maxListingPages", miniIelts ? 5 : 1, 1, 10),
                    integer(config, "minQuestionCount", 10, 1, 100),
                    integer(config, "minTextLength", 1500, 500, 100_000),
                    integer(config, "minQuestionTextLength", 200, 50, 20_000),
                    string(config, "detailLinkSelector", "a[href]"),
                    Pattern.compile(string(config, "detailUrlRegex", defaultDetailPattern)),
                    string(config, "contentSelector", defaultContentSelector),
                    string(config, "questionSelector", defaultQuestionSelector),
                    string(config, "titleSelector", defaultTitleSelector),
                    string(config, "pageParameter", miniIelts ? "page" : null)
            );
        }

        private static int integer(Map<String, Object> config, String key, int fallback, int min, int max) {
            Object value = config.get(key);
            int parsed = value instanceof Number number ? number.intValue() : fallback;
            return Math.max(min, Math.min(parsed, max));
        }

        private static String string(Map<String, Object> config, String key, String fallback) {
            Object value = config.get(key);
            if (value == null || String.valueOf(value).isBlank()) {
                return fallback;
            }
            return String.valueOf(value).trim();
        }
    }
}
