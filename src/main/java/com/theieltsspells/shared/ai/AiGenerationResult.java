package com.theieltsspells.shared.ai;

public record AiGenerationResult(
        AiProvider provider,
        String model,
        String content,
        Long inputTokens,
        Long outputTokens
) {
    public AiGenerationResult(AiProvider provider, String model, String content) {
        this(provider,model,content,null,null);
    }

    public static Long tokens(Object usage, String key) {
        if (!(usage instanceof java.util.Map<?,?> map) || !(map.get(key) instanceof Number number)) return null;
        long value=number.longValue();return value<0?null:value;
    }
}
