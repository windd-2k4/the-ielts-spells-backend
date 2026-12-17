# Phase 3 — Learning Context design and audit

Development/test, 15/12/2026. No production rollout, commercial keys or financial changes. Master Prompt and Phase 0–2 handovers are the baseline. Dirty source hashes/status were captured before code changes in [baseline.json](baseline.json).

## Data mapping and visibility

| Context | Actual source and reuse | Allowed projection | Missing/limited |
| --- | --- | --- | --- |
| GENERAL | Phase 2 Conversation Engine | ordinary user/assistant turns | no implicit retrieval |
| READING_QUESTION | Testing.StudentReadingDeliveryService, version-pinned sections/questions/solutions/evidence and attempt responses | owned submitted/released result, one selected question, relevant passage paragraphs, student-visible solution | no teacher-only solution, no answer-bank mutation |
| LISTENING_QUESTION | same Reading delivery for LISTENING + ListeningReviewMetadata | released selected question/transcript source and review metadata | no STT/alignment; timestamps only when valid source duration/config exist |
| WRITING_SUBMISSION | Testing.StudentWritingDeliveryService.getResult | attempt task, submitted text, existing AI feedback and published teacher projection | standalone course submission evaluation is not mapped through this attempt API; no second scoring engine |
| SPEAKING_SESSION | Testing.StudentSpeakingDeliveryService.getResult | selected question, stored transcript, existing/published feedback | text only; no audio upload or new pronunciation inference |
| MISTAKE_ITEM | selected owned wrong Reading answer, rechecked through Testing facade | answer comparison/explanation from original attempt | no classification/mastery changes; notebook launch uses existing attempt/question identity |
| VOCABULARY_ITEM | Progress.StudentVocabularyApplicationService.notebook | owned term/meaning/example/part of speech | no AI save; existing Flashcards UI performs manual writes |

Public read-only facades `testing.TutorLearningSources` and `progress.TutorVocabularySource` own business data access. AI module does not directly query Testing/Progress tables. Student result APIs are reused, never admin/teacher evaluation endpoints. Context discovery is bounded to 60 recent released attempts and 100 vocabulary cards; item selection resolves actual version questions/tasks. No vector database or embeddings.

Question context also preserves the selected group's student-visible instructions, shared option bank and gap-fill template. Only named numeric word/selection limits are projected from answerConfig; arbitrary/private config fields are not forwarded. This supports headings/distractor/gap-fill interpretation when the individual question prompt is intentionally short or empty.

The initial header-only gate checks JWT owner, submitted non-active status, result publication, non-archived assignment, published test, matching skill/version and active course enrollment (or system assignment audience). An active attempt using the same test, including another version, blocks older context access. Source resolution repeats the business service's own authorization. Answer/solution/transcript/builder reads occur after the gate. Client owner/mode/role/publication flags do not participate in authorization.

## Architecture

```mermaid
flowchart LR
    Review[Review / Notebook / Workspace] --> API[Existing Tutor conversation API]
    API --> Registry[LearningContextService registry]
    Registry --> Testing[Public Testing query facade]
    Registry --> Progress[Public Progress query facade]
    Testing --> Gate[Header authorization and student delivery]
    Progress --> Owned[Owned vocabulary query]
    Registry --> Pin[Reference + source fingerprint + consent]
    Pin --> Engine[Phase 2 generation lifecycle]
    Engine --> Hybrid[Phase 1 resolver / quota / router]
    Engine --> Validate[Source and evidence validation]
    Validate --> UI[Safe Markdown + trusted metadata cards]
```

## Resolution and pinning

```mermaid
sequenceDiagram
    participant U as Learner
    participant C as Conversation API
    participant R as Context resolver
    participant B as Business facade
    participant P as Approved provider
    U->>C: Select type + resource + question IDs
    C->>R: Authenticated owner, not client identity
    R->>B: Header gate then student-safe source
    B-->>U: Actual context + curated explanation + limitations
    U->>C: Explicit learning-data consent for selected provider + Send
    C->>C: Lock conversation, pin reference/fingerprint/consent
    C->>R: Reauthorize pinned reference
    R->>P: Bounded untrusted source data through existing resolver
    P-->>C: Actual streamed text
    C->>R: Recheck before delta and completion
    R-->>U: Validated source metadata after completion
```

Changing context requires conversation lock and no active generation. Regenerate pins/revalidates the original generation reference, not the newly selected conversation context. Every generation keeps its own metadata. Only matching-context prior turns may enter subsequent prompts; GENERAL excludes context-bound turns. Fingerprints preserve reproducibility without copying the whole source into conversation storage. Changed/deleted/revoked source hides saved contextual text and blocks event replay/regeneration. The current context can be removed explicitly; no silent fallback to a different attempt.

Context data is a typed user turn, never system instructions. Trusted instructions explain provenance, uncertainty, no tools/grade writes, no pronunciation claims from text and prompt injection boundaries. Provider/key/source selection remains server-controlled. No credential/profile/email field is added to the projection. User-authored free text remains untrusted and may itself contain personal information; provider consent is explicit, distinct from ordinary chat and Personal Key consent.

## Exam integrity flow

```mermaid
flowchart TD
    A[Resource references + authenticated owner] --> B{Owned attempt / vocabulary?}
    B -->|no| D[404, no source fetch]
    B -->|yes| C{Submitted, released, published, enrollment valid?}
    C -->|no| D
    C -->|yes| E{Active attempt of same version?}
    E -->|yes| D
    E -->|no| F{Question and version match?}
    F -->|no| D
    F -->|yes| G[Student-safe source projection]
    G --> H[Consent / provider approvals / quota]
    H --> I[Pin and stream]
    I --> J[Recheck source before replay/delta/regeneration]
```

This controls internal retrieval. It does not prevent external AI use or a learner manually copying text. No change is made to general test-taking delivery, grading, publication, enrollment or financial behavior.

## Evidence validation and structured output

```mermaid
flowchart TD
    A[Curated source span / optional LLM reference] --> B[Resolve authorized original source]
    B --> C{Quote exists and offsets match exactly?}
    C -->|no| X[Discard reference + limitation notice]
    C -->|yes| D{Timestamp present?}
    D -->|yes| E{Source timestamp and duration valid?}
    E -->|no| F[No timestamp; open source transcript/audio]
    E -->|yes| G[Attach source timestamp]
    D -->|no| F
    G --> H[Backend-built evidence card + controlled route]
    F --> H
```

Raw provider Markdown streams immediately and is labeled AI-generated. Optional bounded JSON references are checked after completion; malformed output keeps text and adds a limitation. No second LLM format-repair call. Curated explanation and validated source quote blocks are built by backend, not trusted from LLM. Offsets reuse the existing `ReadingEvidenceOffsets.passageText` browser-textContent/UTF-16 extractor, including multi-paragraph sources, rather than Jsoup's inserted block spaces. Paragraph keys are retained when present; invalid author offsets are discarded, not silently repaired by Tutor. Unsupported proposed blocks remain text rather than official scores/records. Navigation routes are generated by the source facade; LLM links cannot create internal actions. Source Reading/Listening routes use the existing explanation screen and selected-question evidence highlighter.

Input/output/event/quota limits remain Phase 1–2 limits. Backend derives MISTAKE_EXPLANATION for Reading/Listening/wrong-answer contexts, TUTOR for GENERAL/Writing/Speaking/vocabulary. Each uses its own policy, preference, Personal consent and usage allocation; the client cannot override the feature. Relevant paragraphs replace full passage when exact evidence supports narrowing. Oversized context fails honestly before provider invocation instead of cutting critical evidence or silently invoking a summary LLM. No cross-user shared cache is introduced. Database-first curated explanation is visible without AI invocation or quota usage.

## Migration and API

V139, selected after inspecting V137/V138 and current migration directory, is additive: conversation `context_reference` JSONB; `ai_generation_contexts` references, fingerprint, per-request provider/data-consent version, validated blocks. FK cascade, reference index, RLS/revoke. V140 separately adds provider `learning_context_enabled`, default false; admin explicitly reviews learning-data use alongside terms/data policy, distinct from ordinary chat approval. V139 was already exercised on a disposable test database when this requirement was tightened; a forward migration was added rather than rewriting the applied migration. No passage/transcript/essay snapshot stored in these columns, no finance schema changes. Existing user/AI message persistence remains Phase 2. Rollback: disable Tutor/global access, revert application code, preserve additive schema and data; no migration repair/drop. Production migration is not run.

Existing prefix `/api/v1/student/ai`, student authority + JWT owner:

| API | Contract |
| --- | --- |
| GET `/tutor/contexts` | real owned resource options |
| POST `/tutor/contexts/items` | `{type,resourceId,testVersionId?}` → allowed questions/tasks |
| POST `/tutor/contexts/resolve` | `{type,resourceId,questionKey?,testVersionId?}` → authorized source metadata/data/evidence |
| PUT `/conversations/{id}/context` | same reference, GENERAL removes; 409 while active |
| POST existing `/conversations/{id}/messages` | existing fields + `learningConsentVersion`, `learningConsentProvider` for contextual use |
| POST existing `/generations/{id}/regenerate` | existing fields + renewed contextual consent |
| Existing history/generation | active context and pinned generation context/validated blocks, or redacted unavailable state |
| Existing SSE replay | reauthorization before returning persisted events |

401/403/404/409/422 and provider/quota errors use existing error envelope. Context-specific consent/budget errors are explicit; no silent success/fake source. There are no new production environment variables or dependencies. Optional QA harness uses existing separate Maven/Next output directories.

## Security matrix

| Situation | Source resolve | Provider | History/events/regenerate |
| --- | --- | --- | --- |
| Own released attempt, correct question/version | allowed | consent + approvals/quota | recheck |
| Other owner / other course without enrollment | denied | none | denied/redacted |
| In-progress or unpublished result | denied before source read | none | denied/redacted |
| Old allowed attempt + active attempt same version | denied | none | denied/redacted |
| Forged client mode/role/answer/publication | ignored | no privilege gain | unchanged |
| Deleted/unpublished/changed source | denied or fingerprint mismatch | none | redacted; no replay |
| Context switch during stream | 409 | original pin | original pin |
| Missing transcript/evidence/timestamp | explicit availability/limit | permitted subset only | no invented source |
| Malformed LLM JSON / invalid excerpt | safe text only | one call | invalid reference discarded |

Verification outcomes and screenshots belong in the final handover; this design is not runtime evidence or commercial/human IELTS evaluation.
