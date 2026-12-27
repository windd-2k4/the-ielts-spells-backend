# Audio audit: Session 1–2 Listening

## Result

All 16 published audio assets were downloaded from the current storage provider through the production signed-URL endpoint. All 16 have a decodable audio stream, match the database byte count and SHA-256 checksum, and can be accessed with an authenticated demo learner account. The learner-access check fetched the first 1,024 bytes of each file successfully.

The openings identify the same topic as the corresponding published test. The endings identify the close of that section (some also instruct listeners to turn to the next section). The recordings contain **one IELTS Listening section each**, with ten corresponding questions. **None is a complete four-part Listening recording.** Fifteen are Part/Section 2; Presentation on Foot Injuries among Sports Players is Section 3.

| Test | Section | Measured duration |
| --- | ---: | ---: |
| A tour guide from Travel-lite Travel Agency | 2 | 6:44 |
| Bankside Cultural Complex | 2 | 5:40 |
| Bibliostack | 2 | 5:58 |
| Forest Lake Campsite | 2 | 5:31 |
| Information Day: Training courses for workers in the hospitality industry | 2 | 6:44 |
| Information for Volunteers at Clifton Bird Park | 2 | 6:37 |
| Linwood Apartment Complex | 2 | 5:24 |
| Plan of Community Centre | 2 | 6:22 |
| Presentation on Foot Injuries among Sports Players | 3 | 6:54 |
| Queensland Festival | 2 | 7:16 |
| Rivermead School: facilities open to the public | 2 | 6:36 |
| Sports Information for Parents | 2 | 6:20 |
| Starting work at Hollies supermarket | 2 | 6:28 |
| Summer Sports Camp: talk to job applicants | 2 | 5:57 |
| The scholarships offered by the hospitality industry in Scotland | 2 | 7:07 |
| Vacuum cleaner | 2 | 7:15 |

The earlier full-recording ASR screen and this boundary screen both identify the expected test content. Queensland Festival's ending was confirmed on the second screen; the first ASR pass had omitted the final announcement. Rivermead's earlier transcript mismatch was corrected before this audit, and its asset checksum is unchanged.

## Metadata repair

Thirteen published tests had `audioDurationSeconds=0` despite valid audio. Their measured durations were added through the admin revision, validation and publish lifecycle. The other three durations were already accurate. A readback confirmed all 16 current published tests are in Intensive, have ten questions and store a duration within 0.1 seconds of the measured audio.

## Limits

Audio transcription is a content check, not a word-for-word certification or a manual timing map for each question. No question-level timestamps were changed.

The detailed byte, duration, checksum and opening/ending results are in `session-1-2-audio-file-audit-20261220.json`.
