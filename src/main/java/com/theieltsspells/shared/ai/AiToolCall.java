package com.theieltsspells.shared.ai;

import com.fasterxml.jackson.databind.JsonNode;

/** Complete native function metadata; arguments still require application authorization and validation. */
public record AiToolCall(String id, String name, JsonNode arguments) {
    public AiToolCall { arguments = arguments.deepCopy(); }
    @Override public String toString() { return "AiToolCall[arguments omitted]"; }
}
