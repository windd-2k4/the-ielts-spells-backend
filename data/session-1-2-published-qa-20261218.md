# Session 1–2 publication and student flow QA (18 Dec 2026)

## Published set

- 24/24 tests are `PUBLISHED` in the `INTENSIVE` collection: 16 Listening and 8 Reading.
- The Rivermead School transcript was corrected from the supplied audio transcript and republished as v2.0. The previous v1.0 remains in version history.
- All other tests retain the published versions exercised in the full QA run.

## Student API flow

- With the existing demo learner, all 24 tests appeared in the Intensive catalog. Each was started, answered with its known key, saved, reopened, submitted and graded through the real student API.
- 222/222 submitted responses were marked correct. Every result returned an explanation. Every Reading result returned evidence; direct quotes were present in the passage delivered to the learner.
- After the Rivermead correction, that test was started and completed again against v2.0: 10/10 correct.
- The graded Rivermead student attempt delivers the corrected transcript ending “the museum is facing you”; the old incorrect ending is absent.
- These checks created 25 graded attempts in the demo learner's history. A separate UI inspection also started one incomplete Reading attempt in the actual signed-in account; that attempt was not submitted.

## Content and media

- All 16 Listening audio files and 10 diagram images were available through student-facing authenticated media URLs (26/26 HTTP 200 or 206, nonempty response).
- Full-recording ASR spot checks were run on all 16 Listening recordings. The Rivermead mismatch was found and fixed; its audio/transcript fuzzy similarity rose from 74.4 to 95.9. ASR scores are a screening aid, not proof of word-for-word accuracy.
- The prior Reading comparison found 104/104 answers matching the Session 1–2 keys. All 8 Reading passages were delivered in the real attempt flow, and all direct evidence quotes matched the delivered passages.
- The Rivermead question prompts, key, explanations and map locations were checked against the corrected transcript and supplied campus map. They required no changes.

## Limits

- The full post-publication answer flow was exercised via the student API. The learner web page was observed showing the 8 Reading cards; a complete browser-driven attempt was not completed because the Chrome extension was unavailable during that step.
- The ASR audit cannot certify exact timing for every question or catch every subtle transcript error. It did confirm that the audio files are playable and broadly correspond to their stored transcripts, and it surfaced the corrected Rivermead defect.

## Evidence files

- `session-1-2-published-attempt-qa-20261218.json`
- `session-1-2-rivermead-revision-qa-20261218.json`
- `session-1-2-audio-alignment-full-20261218.json`
- `session-1-2-rivermead-audio-20261218.json`
