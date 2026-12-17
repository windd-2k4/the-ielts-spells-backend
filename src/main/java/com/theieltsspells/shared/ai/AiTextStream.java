package com.theieltsspells.shared.ai;

public interface AiTextStream {
    void delta(String text);
    default void usage(Long inputTokens,Long outputTokens) { }
    default void toolCall(AiToolCall call) { }
}
