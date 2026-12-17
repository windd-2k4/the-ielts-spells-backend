package com.theieltsspells.testing.application;

import com.theieltsspells.testing.application.dto.SpeakingExaminerTurnSubmissionResponse;
import com.theieltsspells.testing.application.dto.SpeakingExaminerSessionResponse;
import com.theieltsspells.testing.application.dto.SpeakingSupportPromptRequest;
import com.theieltsspells.testing.application.dto.SpeakingSupportPromptType;
import com.theieltsspells.testing.application.dto.SubmitSpeakingExaminerTurnRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Orchestrates turn submission without holding a DB transaction or row lock across STT, LLM, or TTS calls.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SpeakingTurnService {
    private static final String UNCLEAR_RETRY_PROMPT =
            "I couldn't hear that clearly. Please answer the question again when you're ready.";
    private final SpeakingExamSessionService sessions;
    private final SpeakingExaminerSpeechService speechService;
    private final SpeakingAdaptiveFollowUpService adaptiveFollowUpService;

    public SpeakingExaminerTurnSubmissionResponse submit(UUID sessionId,
                                                         SubmitSpeakingExaminerTurnRequest request,
                                                         UUID studentId) {
        SpeakingExamSessionService.TurnPreparation prepared = sessions.prepareTurn(sessionId, request, studentId);
        if (prepared.alreadyAccepted() != null) {
            return prepared.alreadyAccepted();
        }
        long turnStarted = System.nanoTime();
        if (prepared.transcriptionMode() != SpeakingExamSessionService.TranscriptionMode.SYNCHRONOUS) {
            return sessions.commitTurn(
                    sessionId,
                    request,
                    studentId,
                    prepared.durationMs(),
                    null,
                    prepared.transcriptionMode(),
                    0L,
                    0L,
                    0L,
                    0L,
                    turnStarted,
                    null,
                    null);
        }

        var timedTranscription = speechService.transcribeTimed(request.storageKey());
        String transcript = timedTranscription.transcription().text().trim();

        if (prepared.supportAvailable() && transcript.isBlank()) {
            return supportAnswer(sessionId, request, studentId, prepared.durationMs(), transcript,
                    SpeakingSupportPromptType.UNCLEAR_RETRY, UNCLEAR_RETRY_PROMPT);
        }
        if (prepared.supportAvailable() && isRepeatRequest(transcript)) {
            return supportAnswer(sessionId, request, studentId, prepared.durationMs(), transcript,
                    SpeakingSupportPromptType.REPEAT_REQUEST, prepared.adaptiveContext().currentQuestion());
        }

        String adaptivePrompt = null;
        String adaptiveAudioCacheKey = null;
        long followUpGenerationMs = 0L;
        long ttsProcessingMs = 0L;

        if (prepared.adaptiveContext() != null && !isDontKnow(transcript)) {
            long followUpStarted = System.nanoTime();
            var context = prepared.adaptiveContext().withStudentTranscript(transcript);
            var proposal = adaptiveFollowUpService.propose(context,sessions.aiCall(sessionId,request,studentId));
            followUpGenerationMs = (System.nanoTime() - followUpStarted) / 1_000_000;
            if (proposal.isPresent()) {
                if (proposal.get().type() == SpeakingAdaptiveFollowUpService.ProposalType.REDIRECT
                        && prepared.supportAvailable()) {
                    return supportAnswer(sessionId, request, studentId, prepared.durationMs(), transcript,
                            SpeakingSupportPromptType.OFF_TOPIC_REDIRECT, proposal.get().questionText());
                }
                adaptivePrompt = proposal.get().questionText();
                long ttsStarted = System.nanoTime();
                try {
                    adaptiveAudioCacheKey = speechService.promptAudio(adaptivePrompt).cacheKey();
                } catch (RuntimeException ex) {
                    log.warn("Adaptive follow-up TTS failed; falling back to banked route: {}", ex.getMessage());
                    adaptivePrompt = null;
                    adaptiveAudioCacheKey = null;
                } finally {
                    ttsProcessingMs = (System.nanoTime() - ttsStarted) / 1_000_000;
                }
            }
        }

        return sessions.commitTurn(
                sessionId,
                request,
                studentId,
                prepared.durationMs(),
                transcript,
                SpeakingExamSessionService.TranscriptionMode.SYNCHRONOUS,
                timedTranscription.storageReadMs(),
                timedTranscription.sttProcessingMs(),
                followUpGenerationMs,
                ttsProcessingMs,
                turnStarted,
                adaptivePrompt,
                adaptiveAudioCacheKey);
    }

    public SpeakingExaminerSessionResponse requestSupport(UUID sessionId,
                                                           SpeakingSupportPromptRequest request,
                                                           UUID studentId) {
        var prepared = sessions.prepareSupport(sessionId, request, studentId);
        if (prepared.alreadyAccepted() != null) return prepared.alreadyAccepted();
        var audio = speechService.promptAudio(prepared.promptText());
        return sessions.commitRequestedSupport(sessionId, request, studentId,
                prepared.promptText(), audio.cacheKey());
    }

    private SpeakingExaminerTurnSubmissionResponse supportAnswer(UUID sessionId,
                                                                  SubmitSpeakingExaminerTurnRequest request,
                                                                  UUID studentId,
                                                                  int durationMs,
                                                                  String transcript,
                                                                  SpeakingSupportPromptType type,
                                                                  String promptText) {
        var audio = speechService.promptAudio(promptText);
        return sessions.commitAnswerSupport(sessionId, request, studentId, durationMs, transcript,
                type, promptText, audio.cacheKey());
    }

    private boolean isRepeatRequest(String transcript) {
        String normalized = normalize(transcript);
        return normalized.matches(".*\\b(?:could|can|would) you (?:please )?repeat (?:the|that) question\\b.*")
                || normalized.matches(".*\\b(?:please )?(?:repeat|say) (?:that|the question) again\\b.*");
    }

    private boolean isDontKnow(String transcript) {
        String normalized = normalize(transcript);
        return normalized.matches("^(?:i )?(?:do not|don't|dont) know(?:\\s+.*)?$")
                || normalized.matches("^(?:i am|i'm|im) not sure(?:\\s+.*)?$");
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT)
                .replace('’', '\'').replaceAll("[^a-z0-9'\\s]", " ")
                .replaceAll("\\s+", " ").trim();
    }
}
