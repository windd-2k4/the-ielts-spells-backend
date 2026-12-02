package com.theieltsspells.aimentor.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.AiAudioInput;
import com.theieltsspells.shared.ai.AiGenerationRequest;
import com.theieltsspells.shared.ai.AiProvider;
import com.theieltsspells.shared.ai.AiProviderRouter;
import com.theieltsspells.shared.ai.AiTaskType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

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
            throw new IllegalArgumentException("Thiếu câu hỏi đề bài (questionPrompt).");
        }
        int duration = req.durationSeconds() == null ? 0 : Math.max(0, req.durationSeconds());
        String speechText = req.speechText() == null ? "" : req.speechText().trim();
        List<AiAudioInput> audioInputs = buildAudioInputs(req.audioMimeType(), req.audioBase64());
        if (audioInputs.isEmpty() && speechText.isEmpty()) {
            throw new IllegalArgumentException(
                    "Không nhận được dữ liệu âm thanh hoặc nội dung bài nói thực tế. Vui lòng bật Micro và nói vào bài thi.");
        }

        String systemPrompt = """
                You are an official IELTS Speaking examiner evaluating a learner's real spoken response.
                CRITICAL ANTI-HALLUCINATION RULES:
                1. If audio is attached, listen directly to the ACTUAL audio recording and transcribe 100% VERBATIM what the speaker really said (including grammar slips or pauses).
                2. NEVER invent, fabricate, or copy template IELTS sentences if the audio is silent, static noise, or unintelligible. Instead set "noSpeechDetected": true and "transcript": "".
                3. Evaluate STRICTLY based on the real words, pronunciation, fluency, and grammar present in the recording/transcript.
                4. For "mispronouncedWords", ONLY include words the speaker ACTUALLY attempted and mispronounced (or leave empty [] if none). Never invent random words not spoken by the learner.
                5. For "upgradedSampleBand75", rewrite the learner's ACTUAL ideas into natural Band 7.5+ English.
                6. Write "shortFeedbackVi" and tips in 100% natural Vietnamese (no Chinese/Japanese/Korean characters).
                Return STRICTLY valid JSON (no markdown fences):
                {
                  "noSpeechDetected": false,
                  "pronunciationScore": 6.0,
                  "fluencyScore": 6.5,
                  "overallScore": 6.5,
                  "transcript": "exact verbatim words spoken by learner",
                  "mispronouncedWords": [
                    {"word": "spoken_word", "ipa": "/standard_ipa/", "tip": "Nhận xét cụ thể bằng tiếng Việt"}
                  ],
                  "fillerWordsCount": 0,
                  "shortFeedbackVi": "Nhận xét cụ thể bám sát nội dung và phát âm thực tế của học viên.",
                  "upgradedSampleBand75": "Band 7.5+ upgrade of what the learner actually said."
                }
                """;
        String userPrompt = "Question: \"" + req.questionPrompt().trim() + "\"\n"
                + "DurationSeconds: " + duration + "\n"
                + "AudioAttached: " + !audioInputs.isEmpty() + "\n"
                + (speechText.isEmpty()
                        ? "LearnerTypedNotes: (none — transcribe and evaluate strictly from the attached audio)"
                        : "LearnerTranscriptOrNotes: \"" + speechText + "\"");

        try {
            AiGenerationRequest aiReq = !audioInputs.isEmpty()
                    ? new AiGenerationRequest(
                            systemPrompt, userPrompt, 2048, 0.2, "application/json", true,
                            Duration.ofSeconds(20), List.of(), audioInputs)
                    : new AiGenerationRequest(
                            systemPrompt, userPrompt, 2048, 0.2, "application/json", true,
                            Duration.ofSeconds(20));

            Map<String, Object> result = !audioInputs.isEmpty()
                    ? aiProviderRouter.execute(AiTaskType.QUIZ, List.of(AiProvider.GEMINI), aiReq,
                            res -> decodeResponse(res.provider().name(), res.content(), speechText))
                    : aiProviderRouter.execute(AiTaskType.QUIZ, aiReq,
                            res -> decodeResponse(res.provider().name(), res.content(), speechText));

            if (result == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Dịch vụ AI chưa trả về kết quả đánh giá thực tế. Vui lòng thử lại.");
            }
            return result;
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Quick Speaking AI evaluation failed for student {}: {}", studentId, ex.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Không thể chấm điểm bài nói từ âm thanh thực tế lúc này (" + ex.getMessage() + "). Vui lòng thử lại.");
        }
    }

    private Map<String, Object> decodeResponse(String providerName, String rawContent, String typedText)
            throws Exception {
        String content = rawContent == null ? "" : rawContent.trim();
        if (content.startsWith("```")) {
            content = content.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "").trim();
        }
        JsonNode root = objectMapper.readTree(content);
        boolean noSpeech = root.path("noSpeechDetected").asBoolean(false);
        String transcript = root.path("transcript").asText("").trim();
        if (transcript.isEmpty() && typedText != null && !typedText.isBlank()) {
            transcript = typedText.trim();
        }
        if (noSpeech || transcript.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Không nghe thấy giọng nói rõ ràng trong bản ghi âm. Vui lòng kiểm tra Micro và nói rõ hơn.");
        }

        List<Map<String, Object>> words = root.has("mispronouncedWords") && root.get("mispronouncedWords").isArray()
                ? objectMapper.convertValue(root.get("mispronouncedWords"), new TypeReference<>() {})
                : List.of();
        return Map.of(
                "pronunciationScore", clampBand(root.path("pronunciationScore").asDouble(5.5)),
                "fluencyScore", clampBand(root.path("fluencyScore").asDouble(5.5)),
                "overallScore", clampBand(root.path("overallScore").asDouble(5.5)),
                "transcript", transcript,
                "mispronouncedWords", words,
                "fillerWordsCount", Math.max(0, root.path("fillerWordsCount").asInt(0)),
                "shortFeedbackVi", root.path("shortFeedbackVi").asText(""),
                "upgradedSampleBand75", root.path("upgradedSampleBand75").asText(""),
                "provider", "AI_" + providerName
        );
    }

    private static double clampBand(double raw) {
        double clamped = Math.max(0.0, Math.min(9.0, raw));
        return Math.round(clamped * 2.0) / 2.0;
    }

    private List<AiAudioInput> buildAudioInputs(String rawMimeType, String rawBase64) {
        if (rawBase64 == null || rawBase64.isBlank()) return List.of();
        try {
            if (rawBase64.startsWith("data:")) {
                return List.of(AiAudioInput.fromDataUrl(rawBase64));
            }
            String mime = (rawMimeType == null || rawMimeType.isBlank())
                    ? "audio/mp4"
                    : rawMimeType.split(";")[0].trim().toLowerCase(Locale.ROOT);
            byte[] decoded = Base64.getDecoder().decode(rawBase64.trim());
            if (decoded.length < 128) {
                return List.of();
            }
            return List.of(new AiAudioInput(mime, rawBase64.trim()));
        } catch (IllegalArgumentException ex) {
            log.debug("Invalid audio payload ignored: {}", ex.getMessage());
            return List.of();
        }
    }
}
