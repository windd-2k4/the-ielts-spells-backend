# Session 1–2: Full Listening sections and QA

## Scope and corrections

Each Listening audio in Session 1–2 is a single IELTS section. The full section has ten questions. Nine previously published records contained only a selected question group; these were completed and republished through the normal revision, validation, and publish API flow:

| Test | Previous | Published | Added from source |
| --- | ---: | ---: | --- |
| A tour guide from Travel-lite Travel Agency | 4 | 10 | Q1–6, matching attractions |
| Bankside Cultural Complex | 6 | 10 | Q1–4, two select-two groups |
| Forest Lake Campsite | 6 | 10 | Q7–10, two select-two groups |
| Information for Volunteers at Clifton Bird Park | 5 | 10 | Q1–5, multiple choice |
| Linwood Apartment Complex | 6 | 10 | Q1–4, multiple choice |
| Presentation on Foot Injuries among Sports Players | 4 | 10 | Q1–6, multiple choice; corrected to Listening Part 3 |
| Sports Information for Parents | 6 | 10 | Q1–4, multiple choice |
| Starting work at Hollies supermarket | 6 | 10 | Q1–4, multiple choice |
| Vacuum cleaner | 5 | 10 | Q6–10, matching characteristics |

The other seven Listening records already had ten questions. All 16 are now published with ten questions, in the Intensive collection. All eight Reading records remain published with 13 questions each. No Session 1–2 record remains short of its source section's question count.

## Source comparison

- The linked REAL IELTS original pages in the Listening Google Doc were opened in Chrome and their full question groups compared with the imported drafts for Travel-lite, Bankside, Forest Lake, Clifton, Linwood, Sports Information, and Hollies.
- The Google Doc has no direct original-page link on the Foot Injuries or Vacuum cleaner headings. Their full question sets and keys were cross-checked against the source answer rows already saved locally and independent published versions of those IELTS sections.
- Existing full-recording ASR checks of all 16 audio files were reviewed. The new questions cover the portions already present in the corresponding audio/transcript. Rivermead's earlier transcript mismatch was fixed in a prior revision.

## Student flow after publication

- All 24 records appeared in the student Intensive catalog: 16 Listening and eight Reading.
- On the existing demo learner, each published version was started, answered, saved, reopened, submitted and graded via the real student API: **264/264 answers correct**.
- Every result returned an explanation. Every Reading result returned evidence, and direct evidence quotes were present in the delivered passage.
- Student delivery of the three less common question layouts was checked explicitly: Travel-lite matching (six questions, nine shared choices), Vacuum cleaner matching (five questions, seven shared choices), Foot Injuries Part 3 (six multiple-choice and four select-two questions).
- This test created 24 graded attempts in the demo learner history. It did not alter a learner's answer key or score rules.

## Verification limits

- Automated audio transcription screens for content consistency; it cannot certify exact question timestamps or word-for-word transcript fidelity. No new timed markers were added.
- The post-publication completion flow was exercised through the student API. A complete click-through of all 24 tests in the browser UI was not performed.

## Artifacts

- `session-1-2-full-listening-attempt-qa-20261220.json`: post-publication attempt results.
- `session-1-2-full-listening-prepared-20261220.json`: final prepared authoring content for the eight tests changed in the second application run; the Travel-lite record was applied in the first run.
- `session-1-2-audio-alignment-full-20261218.json`: full-audio ASR screening for 16 recordings.
