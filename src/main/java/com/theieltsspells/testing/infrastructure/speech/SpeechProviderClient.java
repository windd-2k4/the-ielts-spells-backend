package com.theieltsspells.testing.infrastructure.speech;

/** Provider-neutral speech operations used by the Speaking Examiner. */
public interface SpeechProviderClient {
    SpeachesSpeechClient.Transcription transcribe(byte[] audio);

    SpeachesSpeechClient.SpeechAudio synthesize(String text);

    record Word(String word, long startMs, long endMs) {}
}
