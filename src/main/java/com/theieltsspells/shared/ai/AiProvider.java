package com.theieltsspells.shared.ai;

/** Stable wire identity; custom providers use server-generated UUIDs. */
public final class AiProvider {
    public static final AiProvider NVIDIA = new AiProvider("NVIDIA");
    public static final AiProvider GEMINI = new AiProvider("GEMINI");
    public static final AiProvider OPENAI = new AiProvider("OPENAI");
    public static final AiProvider ANTHROPIC = new AiProvider("ANTHROPIC");
    public static final AiProvider OPENROUTER = new AiProvider("OPENROUTER");
    public static final AiProvider BEEKNOEE = new AiProvider("BEEKNOEE");
    private final String name;
    private AiProvider(String name) { this.name = name; }
    public static AiProvider[] values() { return new AiProvider[]{NVIDIA, GEMINI, OPENAI, ANTHROPIC, OPENROUTER, BEEKNOEE}; }
    @com.fasterxml.jackson.annotation.JsonCreator(mode = com.fasterxml.jackson.annotation.JsonCreator.Mode.DELEGATING)
    public static AiProvider valueOf(String value) {
        for (var provider : values()) if (provider.name.equals(value)) return provider;
        if (value != null && value.matches("CUSTOM_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) return new AiProvider(value);
        throw new IllegalArgumentException("Invalid AI provider identifier");
    }
    public boolean custom() { return name.startsWith("CUSTOM_"); }
    @com.fasterxml.jackson.annotation.JsonValue public String name() { return name; }
    @Override public String toString() { return name; }
    @Override public boolean equals(Object other) { return other instanceof AiProvider p && name.equals(p.name); }
    @Override public int hashCode() { return name.hashCode(); }
}
