package com.theieltsspells.testing.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.theieltsspells.shared.application.BusinessRuleException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;

import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

final class CrawlSourceFidelity {
    private static final Pattern RANGE = Pattern.compile("(?i)questions?\\s*(\\d+)\\s*[-–—]\\s*(\\d+)");
    private static final String AUDIO = "audio[src],audio source[src],a[href], [data-audio-url]";

    static void apply(ObjectNode parsed, String html, String url) {
        var doc = Jsoup.parse(html, url == null ? "" : url);
        var builder = parsed.path("builderContent");
        boolean listening = "LISTENING".equals(parsed.path("skill").asText());
        if (!listening && !"READING".equals(parsed.path("skill").asText())) return;
        var sections = builder.path(listening ? "parts" : "passages");
        var passages = doc.select(".reading-passage");
        var numbers = new HashSet<Integer>();
        var groups = new ArrayList<ObjectNode>();
        for (int i = 0; i < sections.size(); i++) {
            var section = (ObjectNode) sections.get(i);
            if (!listening && passages.size() == sections.size()) {
                String body = Jsoup.clean(passages.get(i).html(), Safelist.basic()
                        .removeTags("a").addTags("h1","h2","h3","table","tr","td","th","tbody","thead"));
                if (!body.isBlank()) section.put("content", body);
            }
            for (var group : section.path("questionGroups")) {
                groups.add((ObjectNode) group);
                for (var q : group.path("questions")) {
                    int n = q.path("number").asInt();
                    if (n < 1 || !numbers.add(n)) throw new BusinessRuleException("Số câu thiếu hoặc trùng: " + n);
                    if (group.path("answerSource").asText().equals("PASSAGE")
                            && q.path("options").isEmpty() && group.path("sharedOptions").isEmpty()
                            && q.path("typeFormat").asText().matches(".*_COMPLETION|SHORT_ANSWER|DIAGRAM_LABELING")) {
                        var input = doc.selectFirst(".-display-text [data-q=" + n + "]");
                        if (input != null && input.hasClass("-type-text")) {
                            String key = input.text().strip();
                            if (!key.isBlank() && !key.matches(".*[|/()].*")) {
                                var question = (ObjectNode) q;
                                String prompt = q.path("prompt").asText();
                                String fixed = prompt.replaceFirst("(?i)(\\[(?:" + n + "|BLANK)\\])\\s+"
                                        + Pattern.quote(key) + "(?=\\W|$)", "$1");
                                question.put("prompt", fixed);
                                if (!key.equalsIgnoreCase(q.path("correctAnswers").path(0).asText())) {
                                    question.putArray("correctAnswers").add(key);
                                    question.putArray("acceptableAnswers").add(key);
                                }
                            }
                        }
                    }
                }
            }
        }
        if (numbers.size() != parsed.path("questionCount").asInt() || numbers.isEmpty())
            throw new BusinessRuleException("Số câu thực tế không khớp kết quả phân tách.");
        for (var heading : doc.select("h2,h3,h4")) {
            var range = RANGE.matcher(heading.text());
            if (!range.find()) continue;
            int start = Integer.parseInt(range.group(1)), end = Integer.parseInt(range.group(2));
            var body = heading.nextElementSibling();
            if (body == null || (body.text().isBlank() && body.select("img").isEmpty()))
                body = heading.parent().nextElementSibling();
            while (body != null && !body.tagName().matches("h[1-6]") && body.select("h2,h3,h4").isEmpty()) {
                for (var image : body.select("img[src],img[data-src]")) {
                    String link = media(image, image.hasAttr("data-src") ? "data-src" : "src", false);
                    if (link == null) throw new BusinessRuleException("Ảnh nguồn không hợp lệ ở câu " + start);
                    var group = groups.stream().filter(g -> g.path("startQuestionNo").asInt() == start
                            && g.path("endQuestionNo").asInt() == end).findFirst()
                            .orElseThrow(() -> new BusinessRuleException("Chưa ghép được sơ đồ câu " + start + "–" + end));
                    if (group.hasNonNull("illustration") && !link.equals(group.path("illustration").path("fileUrl").asText()))
                        throw new BusinessRuleException("Cần kiểm tra nhiều sơ đồ trong nhóm câu " + start);
                    group.putObject("illustration").put("fileUrl",link).put("assetId","")
                            .put("filename",link.substring(link.lastIndexOf('/') + 1))
                            .put("altText","Questions " + start + "–" + end).put("sourceQuestionStart",start);
                    // The player displays illustrated free-text charts in its diagram renderer.
                    if ("FLOW_CHART_COMPLETION".equals(group.path("typeFormat").asText())
                            && group.path("sharedOptions").isEmpty()) {
                        group.put("typeFormat","DIAGRAM_LABELING");
                        for (var q : group.path("questions")) ((ObjectNode) q).put("typeFormat","DIAGRAM_LABELING");
                    }
                }
                body = body.nextElementSibling();
            }
        }
        if (listening) attachAudio(doc, (ObjectNode) builder, sections, parsed);
    }

    private static String media(Element e, String attr, boolean audio) {
        try {
            URI uri = URI.create(e.absUrl(attr));
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getUserInfo() != null
                    || !(host.equalsIgnoreCase(URI.create(e.baseUri()).getHost())
                    || host.equalsIgnoreCase("cdn.mini-ielts.com"))) return null;
            if (audio && !uri.getPath().matches("(?i).*\\.(mp3|m4a|wav|ogg|opus|aac|webm)")) return null;
            return uri.toASCIIString();
        } catch (IllegalArgumentException ignored) { return null; }
    }

    private static void attachAudio(Element doc, ObjectNode builder, JsonNode parts, ObjectNode parsed) {
        Set<String> urls = new LinkedHashSet<>();
        for (var e : doc.select(AUDIO)) {
            String link = media(e, e.hasAttr("data-audio-url") ? "data-audio-url" : e.hasAttr("href") ? "href" : "src", true);
            if (link != null) urls.add(link);
        }
        if (urls.isEmpty()) return;
        if (urls.size() == 1 && parts.size() > 1 && "FULL_TEST".equals(parsed.path("testType").asText())) {
            builder.put("audioMode","FULL_AUDIO").put("fullAudioUrl",urls.iterator().next());
        } else if (urls.size() == parts.size()) {
            builder.put("audioMode","PER_PART");
            int i = 0;
            for (String link : urls) ((ObjectNode) parts.get(i++)).put("audioUrl",link);
        } else throw new BusinessRuleException("Số file audio không khớp số phần Listening. Hãy kiểm tra nguồn.");
        var warnings = parsed.path("warnings");
        for (int i = warnings.size()-1; i >= 0; i--)
            if (warnings.get(i).asText().startsWith("Audio chưa được đính kèm"))
                ((com.fasterxml.jackson.databind.node.ArrayNode) warnings).remove(i);
    }
}
