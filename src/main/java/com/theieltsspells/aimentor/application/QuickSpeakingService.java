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
            // A1 (4 prompts)
            new SpeakingPromptDto(
                    "qs_a1_home", "A1", "A1 • Gia đình & Nơi ở",
                    "Tell me about your hometown or the place where you live now.",
                    45, List.of("peaceful", "friendly neighbors", "convenient", "local market")
            ),
            new SpeakingPromptDto(
                    "qs_a1_hobby", "A1", "A1 • Sở thích cuối tuần",
                    "What do you usually enjoy doing in your free time on weekends?",
                    45, List.of("relaxing", "hang out", "listen to music", "outdoor")
            ),
            new SpeakingPromptDto(
                    "qs_a1_food", "A1", "A1 • Ẩm thực yêu thích",
                    "Describe your favorite meal and who you usually eat it with.",
                    45, List.of("delicious", "homemade", "traditional dish", "share with family")
            ),
            new SpeakingPromptDto(
                    "qs_a1_friend", "A1", "A1 • Bạn thân",
                    "Tell me about a close friend of yours and how you first met.",
                    45, List.of("kind", "sense of humor", "helpful", "spend time together")
            ),
            // A2 (4 prompts)
            new SpeakingPromptDto(
                    "qs_a2_routine", "A2", "A2 • Đời sống hàng ngày",
                    "Describe your favorite time of day and what you usually do then.",
                    45, List.of("morning routine", "refreshing", "peaceful", "energized")
            ),
            new SpeakingPromptDto(
                    "qs_a2_weather", "A2", "A2 • Thời tiết & Mùa",
                    "Which season of the year do you like best and why?",
                    45, List.of("mild weather", "cool breeze", "pleasant", "outdoor activities")
            ),
            new SpeakingPromptDto(
                    "qs_a2_sport", "A2", "A2 • Sức khỏe & Vận động",
                    "What sport or exercise do you do to keep fit and healthy?",
                    45, List.of("keep fit", "regularly", "energetic", "stress relief")
            ),
            new SpeakingPromptDto(
                    "qs_a2_shopping", "A2", "A2 • Mua sắm & Thói quen",
                    "Do you prefer shopping online or visiting local stores? Why?",
                    45, List.of("convenient", "compare prices", "try on", "save time")
            ),
            // B1 (4 prompts)
            new SpeakingPromptDto(
                    "qs_b1_tech", "B1", "B1 • Công nghệ & Học tập",
                    "How has technology changed the way young people learn English today?",
                    45, List.of("interactive apps", "instant feedback", "accessible", "micro-learning")
            ),
            new SpeakingPromptDto(
                    "qs_b1_music", "B1", "B1 • Âm nhạc & Cảm xúc",
                    "How does listening to music help people concentrate or reduce stress?",
                    45, List.of("unwind", "uplifting", "focus better", "emotional balance")
            ),
            new SpeakingPromptDto(
                    "qs_b1_book", "B1", "B1 • Thói quen đọc sách",
                    "Describe a book or article that taught you something useful recently.",
                    45, List.of("eye-opening", "practical insight", "page-turner", "broaden mind")
            ),
            new SpeakingPromptDto(
                    "qs_b1_city", "B1", "B1 • Giao thông đô thị",
                    "What are the main advantages of using public transport in big cities?",
                    45, List.of("reduce congestion", "eco-friendly", "cost-effective", "commute")
            ),
            // B2 (4 prompts)
            new SpeakingPromptDto(
                    "qs_b2_travel", "B2", "B2 • Du lịch & Văn hóa",
                    "Do you prefer traveling alone or with friends? Explain your reasons.",
                    45, List.of("spontaneous", "broaden horizons", "shared memories", "flexibility")
            ),
            new SpeakingPromptDto(
                    "qs_b2_env", "B2", "B2 • Môi trường & Thói quen xanh",
                    "What small daily habits can individuals adopt to reduce plastic waste?",
                    45, List.of("reusable bags", "sustainable", "carbon footprint", "raise awareness")
            ),
            new SpeakingPromptDto(
                    "qs_b2_skill", "B2", "B2 • Kỹ năng tương lai",
                    "Which soft skill do you think will be most valuable in future workplaces?",
                    45, List.of("adaptability", "critical thinking", "collaboration", "indispensable")
            ),
            new SpeakingPromptDto(
                    "qs_b2_news", "B2", "B2 • Tin tức & Mạng xã hội",
                    "How should readers verify whether news on social media is reliable?",
                    45, List.of("cross-check", "credible sources", "misinformation", "fact-checking")
            ),
            // C1 (4 prompts)
            new SpeakingPromptDto(
                    "qs_c1_work", "C1", "C1 • Nghề nghiệp & Xã hội",
                    "Should companies prioritize remote work flexibility or in-person collaboration?",
                    45, List.of("work-life balance", "synergy", "autonomous", "hybrid model")
            ),
            new SpeakingPromptDto(
                    "qs_c1_ai", "C1", "C1 • Trí tuệ nhân tạo & Giáo dục",
                    "How can universities ensure AI tools enhance rather than replace genuine learning?",
                    45, List.of("critical inquiry", "academic integrity", "augment", "pedagogical")
            ),
            new SpeakingPromptDto(
                    "qs_c1_urban", "C1", "C1 • Quy hoạch đô thị bền vững",
                    "Why is preserving green public spaces vital in rapidly urbanizing cities?",
                    45, List.of("mitigate heat", "mental well-being", "social cohesion", "livability")
            ),
            new SpeakingPromptDto(
                    "qs_c1_culture", "C1", "C1 • Toàn cầu hóa & Bản sắc",
                    "To what extent does globalization threaten local languages and traditions?",
                    45, List.of("cultural homogenization", "heritage", "linguistic diversity", "coexist")
            ),
            // C2 (4 prompts)
            new SpeakingPromptDto(
                    "qs_c2_media", "C2", "C2 • Truyền thông & Tư duy phản biện",
                    "To what extent do short-form social media videos undermine sustained attention spans?",
                    45, List.of("cognitive fragmentation", "instant gratification", "deep reading", "mitigate")
            ),
            new SpeakingPromptDto(
                    "qs_c2_ethics", "C2", "C2 • Đạo đức công nghệ",
                    "Should algorithmic personalization be regulated to prevent ideological echo chambers?",
                    45, List.of("algorithmic bias", "pluralism", "regulatory oversight", "epistemic")
            ),
            new SpeakingPromptDto(
                    "qs_c2_econ", "C2", "C2 • Kinh tế & Bền vững",
                    "Is perpetual GDP growth compatible with long-term ecological preservation?",
                    45, List.of("circular economy", "resource depletion", "paradigm shift", "decouple")
            ),
            new SpeakingPromptDto(
                    "qs_c2_research", "C2", "C2 • Khoa học & Chính sách công",
                    "How should policymakers balance scientific uncertainty with urgent climate action?",
                    45, List.of("precautionary principle", "empirical consensus", "inertia", "irreversible")
            )
    );

    private final AiProviderRouter aiProviderRouter;
    private final ObjectMapper objectMapper;
    private final com.theieltsspells.shared.ai.AiBusinessAccess access;
    @org.springframework.beans.factory.annotation.Autowired
    public QuickSpeakingService(AiProviderRouter router,ObjectMapper mapper,com.theieltsspells.shared.ai.AiBusinessAccess access) {
        this.aiProviderRouter=router;this.objectMapper=mapper;this.access=access;
    }
    public QuickSpeakingService(AiProviderRouter router,ObjectMapper mapper) {this(router,mapper,null);}

    public SpeakingPromptDto getPrompt(String cefrLevel, String excludeId) {
        String level = cefrLevel == null ? "B1" : cefrLevel.trim().toUpperCase(Locale.ROOT);
        java.util.Set<String> excluded = new java.util.HashSet<>();
        if (excludeId != null && !excludeId.isBlank()) {
            for (String part : excludeId.split(",")) {
                String clean = part.trim();
                if (!clean.isEmpty()) excluded.add(clean);
            }
        }
        List<SpeakingPromptDto> sameLevel = PROMPT_BANK.stream()
                .filter(dto -> dto.cefrLevel().equals(level) && !excluded.contains(dto.id()))
                .toList();
        if (sameLevel.isEmpty()) {
            sameLevel = PROMPT_BANK.stream()
                    .filter(dto -> dto.cefrLevel().equals(level))
                    .toList();
        }
        if (!sameLevel.isEmpty()) {
            return sameLevel.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(sameLevel.size()));
        }
        List<SpeakingPromptDto> other = PROMPT_BANK.stream()
                .filter(dto -> !excluded.contains(dto.id()))
                .toList();
        if (!other.isEmpty()) {
            return other.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(other.size()));
        }
        return PROMPT_BANK.getFirst();
    }

    public Map<String, Object> evaluate(UUID studentId, QuickSpeakingEvaluateRequest req) {
        return evaluate(studentId,req,true);
    }
    public Map<String,Object> evaluate(UUID studentId,QuickSpeakingEvaluateRequest req,boolean student) {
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

            Map<String, Object> result = access!=null
                    ? access.execute(new com.theieltsspells.shared.ai.AiBusinessAccess.Call(studentId,student?com.theieltsspells.shared.ai.AiBusinessAccess.BusinessFeature.QUICK_SPEAKING:com.theieltsspells.shared.ai.AiBusinessAccess.BusinessFeature.OPERATIONS,
                            UUID.randomUUID(),AiTaskType.QUIZ,audioInputs.isEmpty()?null:List.of(AiProvider.GEMINI),java.util.Set.of(com.theieltsspells.shared.ai.AiBusinessAccess.Data.TRANSCRIPT)),
                            aiReq,res->decodeResponse(res.provider().name(),res.content(),speechText),(value,metadata)->{
                                var decorated=new java.util.LinkedHashMap<>(value);decorated.put("aiAccess",metadata);return decorated;
                            })
                    : !audioInputs.isEmpty()
                    ? aiProviderRouter.execute(AiTaskType.QUIZ, List.of(AiProvider.GEMINI), aiReq,
                            res -> decodeResponse(res.provider().name(), res.content(), speechText))
                    : aiProviderRouter.execute(AiTaskType.QUIZ, aiReq,
                            res -> decodeResponse(res.provider().name(), res.content(), speechText));

            if (result == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Dịch vụ AI chưa trả về kết quả đánh giá thực tế. Vui lòng thử lại.");
            }
            return result;
        } catch (com.theieltsspells.shared.application.CodedApiException ex) {
            throw ex;
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Quick Speaking AI evaluation failed for student {}", studentId);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Không thể chấm điểm bài nói từ âm thanh thực tế lúc này. Vui lòng kiểm tra kết nối rồi thử lại.");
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

        if(!root.path("pronunciationScore").isNumber()||!root.path("fluencyScore").isNumber()||!root.path("overallScore").isNumber())
            throw new IllegalArgumentException("Missing Quick Speaking scores");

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
