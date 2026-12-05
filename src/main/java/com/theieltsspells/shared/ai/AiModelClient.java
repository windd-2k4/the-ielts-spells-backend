package com.theieltsspells.shared.ai;

public interface AiModelClient {
    AiProvider provider();

    boolean isConfigured();

    // Catalog access is not proof of inference permission; some provider catalogs are public.
    default java.util.List<String> listModels(String apiKey) {
        throw new UnsupportedOperationException("Model listing is not supported by this adapter");
    }

    default boolean supportsImages() {
        return false;
    }

    default boolean supportsAudio() {
        return false;
    }

    AiGenerationResult generate(String model, AiGenerationRequest request);

    default AiGenerationResult generate(String model, AiGenerationRequest request, String apiKey) {
        return generate(model, request);
    }
}
