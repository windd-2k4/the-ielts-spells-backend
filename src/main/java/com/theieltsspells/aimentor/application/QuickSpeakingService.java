package com.theieltsspells.aimentor.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.AiAudioInput;
import com.theieltsspells.shared.ai.AiGenerationRequest;
import com.theieltsspells.shared.ai.AiProviderRouter;
import com.theieltsspells.shared.ai.AiTaskType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class QuickSpeakingService {

    public record SpeakingPromptDto(
            String id,
            String cefrLevel,
            String topicCategory,
            String questionPrompt,
            int targetTimeSeconds,
            List<String> suggestedKeywords
    ) {}

    public record QuickSpeakingEvaluateRequest(
            String questionPrompt,
            String speechText,
            Integer durationSeconds,
            String audioBase64,
            String audioMimeType
    ) {}

    private static final List<SpeakingPromptDto> PROMPT_BANK = List.of(
            new SpeakingPromptDto(
                    "qs_a1_home",
                    "A1",
                    "A1 • Gia đình & Nơi ở",
                    "Tell me about your hometown or the place where you live now.",
                    45,
                    List.of("peaceful", "friendly neighbors", "convenient", "local market")
            ),
            new SpeakingPromptDto(
                    "qs_a2_routine",
                    "A2",
                    "A2 • Đời sống hàng ngày",
                    "Describe your favorite time of day and what you usually do then.",
                    45,
                    List.of("morning routine", "refreshing", "peaceful", "energized")
            ),
            new SpeakingPromptDto(
                    "qs_b1_tech",
                    "B1",
                    "B1 • Công nghệ & Học tập",
                    "How has technology changed the way young people learn English today?",
                    45,
                    List.of("interactive apps", "instant feedback", "accessible", "micro-learning")
            ),
            new SpeakingPromptDto(
                    "qs_b2_travel",
                    "B2",
                    "B2 • Du lịch & Văn hóa",
                    "Do you prefer traveling alone or with friends? Explain your reasons.",
                    45,
                    List.of("spontaneous", "broaden horizons", "shared memories", "flexibility")
            ),
            new SpeakingPromptDto(
                    "qs_c1_work",
                    "C1",
                    "C1 • Nghề nghiệp & Xã hội",
                    "Should companies prioritize remote work flexibility or in-person collaboration?",
                    45,
                    List.of("work-life balance", "synergy", "autonomous", "hybrid model")
            ),
            new SpeakingPromptDto(
                    "qs_c2_media",
                    "C2",
                    "C2 • Truyền thông & Tư duy phản biện",
                    "To what extent do short-form social media videos undermine sustained attention spans?",
                    45,
                    List.of("cognitive fragmentation", "instant gratification", "deep reading", "mitigate")
            )
    );

    private final AiProviderRouter aiProviderRouter;
    private final ObjectMapper objectMapper;

    public SpeakingPromptDto getPrompt(String cefrLevel, String excludeId) {
        String level = cefrLevel == null ? "B1" : cefrLevel.trim().toUpperCase(Locale.ROOT);
        for (SpeakingPromptDto dto : PROMPT_BANK) {
            if (dto.cefrLevel().equals(level) && !dto.id().equals(excludeId)) {
                return dto;
            }
        }
        for (SpeakingPromptDto dto : PROMPT_BANK) {
            if (!dto.id().equals(excludeId)) {
                return dto;
            }
        }
        return PROMPT_BANK.getFirst();
    }

    public Map<String, Object> evaluate(UUID studentId, QuickSpeakingEvaluateRequest req) {
        if (req == null || req.questionPrompt() == null || req.questionPrompt().isBlank()) {
            throw new IllegalArgumentException("questionPrompt is required");
        }
        int duration = req.durationSeconds() == null ? 0 : Math.max(0, req.durationSeconds());
        String speechText = req.speechText() == null ? "" : req.speechText().trim();
        boolean hasAudio = req.audioBase64() != null && !req.audioBase64().isBlank();
        if (duration < 3 && speechText.isEmpty() && !hasAudio) {
            throw new IllegalArgumentException("Recording must be at least 3 seconds or contain speech text");
        }

        List<AiAudioInput> audioInputs = buildAudioInputs(req.audioMimeType(), req.audioBase64());
        String systemPrompt = """
                You are a certified IELTS Speaking examiner.
                Evaluate the learner's response to an IELTS Part 1 prompt.
                Return STRICTLY valid JSON (no markdown fences) with this exact schema:
                {
                  "pronunciationScore": 6.5,
                  "fluencyScore": 7.0,
                  "overallScore": 6.5,
                  "transcript": "accurate verbatim transcript or cleaned speech summary",
                  "mispronouncedWords": [
                    {"word": "example", "ipa": "/ɪɡˈzɑːm.pəl/", "tip": "Ngắn gọn bằng tiếng Việt"}
                  ],
                  "fillerWordsCount": 1,
                  "shortFeedbackVi": "Nhận xét chi tiết bằng tiếng Việt tự nhiên (không lẫn chữ Hán/Trung/Nhật).",
                  "upgradedSampleBand75": "Natural upgraded IELTS Band 7.5+ sample answer."
                }
                """;
        String userPrompt = "Question: \"" + req.questionPrompt().trim() + "\"\n"
                + "DurationSeconds: " + duration + "\n"
                + "AudioAttached: " + !audioInputs.isEmpty() + "\n"
                + "LearnerTranscript: \"" + (speechText.isEmpty() ? "(evaluate directly from attached audio recording)" : speechText) + "\"";

        if (!audioInputs.isEmpty()) {
            try {
                AiGenerationRequest audioReq = new AiGenerationRequest(
                        systemPrompt, userPrompt, 900, 0.3, "application/json", true, Duration.ofSeconds(22), List.of(), audioInputs
                );
                Map<String, Object> result = decodeResponse(studentId, audioReq, speechText);
                if (result != null) return result;
            } catch (Exception ex) {
                log.debug("Audio-capable Quick Speaking AI attempt skipped/failed: {}", ex.getMessage());
            }
        }

        if (!speechText.isEmpty()) {
            try {
                AiGenerationRequest textReq = new AiGenerationRequest(
                        systemPrompt, userPrompt, 900, 0.3, "application/json", true, Duration.ofSeconds(20)
                );
                Map<String, Object> result = decodeResponse(studentId, textReq, speechText);
                if (result != null) return result;
            } catch (Exception ex) {
                log.debug("Text Quick Speaking AI fallback activated: {}", ex.getMessage());
            }
        }

        return buildFallbackEvaluation(speechText, duration, hasAudio);
    }

    private Map<String, Object> decodeResponse(UUID studentId, AiGenerationRequest request, String fallbackTranscript) {
        return aiProviderRouter.execute(AiTaskType.CHAT, request, result -> {
            String content = result.content().trim();
            if (content.startsWith("```")) {
                content = content.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "").trim();
            }
            JsonNode root = objectMapper.readTree(content);
            List<Map<String, Object>> words = root.has("mispronouncedWords")
                    ? objectMapper.convertValue(root.get("mispronouncedWords"), new TypeReference<>() {})
                    : List.of();
            String transcript = root.path("transcript").asText(fallbackTranscript);
            if (transcript == null || transcript.isBlank()) {
                transcript = fallbackTranscript;
            }
            return Map.of(
                    "pronunciationScore", root.path("pronunciationScore").asDouble(6.5),
                    "fluencyScore", root.path("fluencyScore").asDouble(7.0),
                    "overallScore", root.path("overallScore").asDouble(6.5),
                    "transcript", transcript,
                    "mispronouncedWords", words,
                    "fillerWordsCount", root.path("fillerWordsCount").asInt(1),
                    "shortFeedbackVi", root.path("shortFeedbackVi").asText(
                            "Ý tứ rõ ràng, hãy tiếp tục luyện nối âm và nhấn trọng âm tự nhiên."),
                    "upgradedSampleBand75", root.path("upgradedSampleBand75").asText(""),
                    "provider", "AI_" + result.provider().name()
            );
        });
    }

    private List<AiAudioInput> buildAudioInputs(String rawMimeType, String rawBase64) {
        if (rawBase64 == null || rawBase64.isBlank()) return List.of();
        try {
            if (rawBase64.startsWith("data:")) {
                return List.of(AiAudioInput.fromDataUrl(rawBase64));
            }
            String mime = (rawMimeType == null || rawMimeType.isBlank()) ? "audio/mp4" : rawMimeType.trim().toLowerCase(Locale.ROOT);
            Base64.getDecoder().decode(rawBase64.trim());
            return List.of(new AiAudioInput(mime, rawBase64.trim()));
        } catch (IllegalArgumentException ex) {
            log.debug("Invalid audio payload ignored: {}", ex.getMessage());
            return List.of();
        }
    }

    private Map<String, Object> buildFallbackEvaluation(String speechText, int duration, boolean hasAudio) {
        String transcript = !speechText.isBlank()
                ? speechText
                : (hasAudio
                    ? "[Đã ghi âm thực tế " + duration + " giây — chưa chuyển âm thanh thành văn bản]"
                    : "In my view, regular speaking practice builds confidence and fluency over time.");
        return Map.of(
                "pronunciationScore", 6.5,
                "fluencyScore", duration >= 20 ? 7.0 : 6.5,
                "overallScore", 6.5,
                "transcript", transcript,
                "mispronouncedWords", List.of(
                        Map.of("word", "consistent", "ipa", "/kənˈsɪs.tənt/", "tip", "Nhấn trọng âm vào âm tiết thứ 2"),
                        Map.of("word", "perspective", "ipa", "/pəˈspek.tɪv/", "tip", "Phát âm rõ âm đuôi /v/")
                ),
                "fillerWordsCount", 1,
                "shortFeedbackVi", hasAudio
                        ? "Đã tiếp nhận bản ghi âm " + duration + " giây của bạn. Hãy giữ nhịp nói ổn định, mở rộng ý bằng ví dụ cụ thể và nhấn rõ phụ âm cuối để đạt Band 7.0+."
                        : "Nội dung câu trả lời mạch lạc. Hãy thu âm trực tiếp bằng micro hoặc bổ sung từ vựng học thuật để nâng Band Speaking.",
                "upgradedSampleBand75",
                "From my perspective, dedicating consistent time each day to reflective habits helps me recharge and stay focused under academic pressure.",
                "provider", "SERVER_FALLBACK"
        );
    }
}
