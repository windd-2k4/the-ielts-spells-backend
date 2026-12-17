package com.theieltsspells.shared.ai;

import java.util.Map;

/** Server-owned function declaration. Never constructed from model output. */
public record AiToolDefinition(String name, String description, Map<String, Object> parameters) {
    public AiToolDefinition { parameters = Map.copyOf(parameters); }
}
