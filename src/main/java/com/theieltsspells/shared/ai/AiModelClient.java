package com.theieltsspells.shared.ai;

public interface AiModelClient {
    AiProvider provider();

    boolean isConfigured();

    default boolean supportsExplicitCredentials() { return false; }

    default boolean supportsTextStreaming() { return false; }

    default AiGenerationResult stream(String model,AiChatRequest request,String apiKey,AiCancellation cancellation,AiTextStream listener) {
        throw new AiProviderException(AiProviderException.Kind.MODEL_UNAVAILABLE,"Streaming is not supported by this adapter");
    }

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
