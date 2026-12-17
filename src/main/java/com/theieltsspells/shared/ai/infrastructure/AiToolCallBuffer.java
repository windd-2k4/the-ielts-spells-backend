package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.AiProviderException;
import com.theieltsspells.shared.ai.AiToolCall;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded assembly only; no application dispatch or side effects in the provider transport. */
final class AiToolCallBuffer {
    private static final int LIMIT = 6;
    private final ObjectMapper json;
    private final boolean enabled;
    private final Map<Integer, Part> parts = new TreeMap<>();
    private int geminiIndex;
    private static final class Part {
        String id = "", name = "";
        final StringBuilder arguments = new StringBuilder();
    }
    AiToolCallBuffer(ObjectMapper json, boolean enabled) {
        this.json = enabled?json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION):json;
        if(enabled)this.json.getFactory().setStreamReadConstraints(com.fasterxml.jackson.core.StreamReadConstraints.builder().maxNestingDepth(16).maxStringLength(8192).build());
        this.enabled = enabled;
    }
    private Part part(int index) {
        if (!enabled || index < 0 || index >= LIMIT) throw invalid();
        return parts.computeIfAbsent(index, ignored -> new Part());
    }
    void openAi(JsonNode delta) {
        for (var call : delta.path("tool_calls")) {
            if (!call.path("index").isIntegralNumber() || !call.path("index").canConvertToInt()) throw invalid();
            var p = part(call.path("index").asInt());
            if (call.hasNonNull("id")) {
                String id = call.path("id").asText();
                if (!p.id.isEmpty() && !p.id.equals(id)) throw invalid();
                p.id = id;
            }
            var function = call.path("function");
            if (function.hasNonNull("name")) p.name += function.path("name").asText();
            if (function.hasNonNull("arguments")) {if(!function.path("arguments").isTextual())throw invalid();p.arguments.append(function.path("arguments").asText());}
            bounded(p);
        }
    }
    void gemini(JsonNode call) {
        var p = part(geminiIndex++);
        p.id = call.path("id").asText("gemini-" + geminiIndex);
        p.name = call.path("name").asText();
        if (!call.path("args").isObject() || call.has("partialArgs") || call.path("willContinue").asBoolean(false)) throw invalid();
        p.arguments.append(call.path("args"));
        bounded(p);
    }
    void anthropic(JsonNode event) {
        String type = event.path("type").asText();
        if (type.equals("content_block_start") && event.path("content_block").path("type").asText().equals("tool_use")) {
            var p = part(event.path("index").asInt(-1));
            p.id = event.path("content_block").path("id").asText();
            p.name = event.path("content_block").path("name").asText();
            var input = event.path("content_block").path("input");
            if (input.isObject() && !input.isEmpty()) p.arguments.append(input);
            bounded(p);
        }
        if (type.equals("content_block_delta") && event.path("delta").path("type").asText().equals("input_json_delta")) {
            var p = part(event.path("index").asInt(-1));
            if(!event.path("delta").path("partial_json").isTextual())throw invalid();
            p.arguments.append(event.path("delta").path("partial_json").asText());
            bounded(p);
        }
    }
    private void bounded(Part p) {
        if (p.id.length() > 128 || p.name.length() > 80 || p.arguments.length() > 8192) throw invalid();
    }
    List<AiToolCall> complete() {
        var calls = new ArrayList<AiToolCall>();
        var ids = new HashSet<String>();
        for (var p : parts.values()) {
            if (!p.id.matches("[A-Za-z0-9_-]{1,128}") || !p.name.matches("[a-z][a-z0-9_]{0,79}") || !ids.add(p.id)
                    || p.arguments.toString().getBytes(StandardCharsets.UTF_8).length > 8192) throw invalid();
            try {
                var parser = json.createParser(p.arguments.isEmpty() ? "{}" : p.arguments.toString());
                JsonNode args = json.readTree(parser);
                if (!args.isObject() || parser.nextToken() != null || depth(args) > 8) throw invalid();
                calls.add(new AiToolCall(p.id, p.name, args));
            } catch (java.io.IOException invalid) { throw invalid(); }
        }
        return List.copyOf(calls);
    }
    private int depth(JsonNode node) {
        if (!node.isContainerNode()) return 0;
        int max = 0;
        for (var child : node) max = Math.max(max, depth(child));
        return 1 + max;
    }
    private static AiProviderException invalid() {
        return new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE, "Invalid native tool response");
    }
}
