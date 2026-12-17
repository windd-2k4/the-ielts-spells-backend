package com.theieltsspells.shared.ai;

import java.time.Duration;
import java.util.List;

/** Trusted system instruction is separate from persisted untrusted conversation turns. */
public record AiChatRequest(String systemInstruction, List<Turn> turns, int maxOutputTokens, Duration timeout,
                            List<AiToolDefinition> tools) {
    public AiChatRequest(String systemInstruction,List<Turn> turns,int maxOutputTokens,Duration timeout) {
        this(systemInstruction,turns,maxOutputTokens,timeout,List.of());
    }
    public record Turn(String role,String content) {
        public Turn {
            if(!"user".equals(role)&&!"assistant".equals(role)) throw new IllegalArgumentException("Invalid conversation role");
            if(content==null) throw new IllegalArgumentException("Missing turn content");
        }
    }
    public AiChatRequest { turns=List.copyOf(turns);tools=List.copyOf(tools);if(tools.size()>16)throw new IllegalArgumentException("Too many tool declarations"); }
    public int inputBytes() {
        return systemInstruction.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                +turns.stream().mapToInt(t->t.content().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum()+toolBytes();
    }
    private int toolBytes() {if(tools.isEmpty())return 0;try{return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(tools).length;}catch(Exception invalid){throw new IllegalStateException("Cannot encode tool declarations",invalid);}}
    @Override public String toString() { return "AiChatRequest[content omitted]"; }
}
