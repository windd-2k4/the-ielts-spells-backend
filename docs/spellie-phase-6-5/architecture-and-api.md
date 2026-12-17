# Unified access, policy and API contracts

## Architecture and ownership

`AiCredentialResolver` implements the shared `AiBusinessAccess` port. Business modules depend on this port instead of another module's repositories. There is one resolver and one `AiProviderRouter`; adapters, settings, source policy, encryption, reservations and credential circuits are reused. Testing implements `AiAssessmentJobs` and classifies persisted attempts. Student Portal implements `OfficialAiAssessmentBoundary` for its own placement references and durable AI source bindings.

Before migration: business caller → legacy task router → configured System adapter. Background evaluation used the same route without per-inference Hybrid accounting.

After rollout: business owner → authenticated owner / persisted origin → server-authored feature → source policy and explicit account preference → fresh credential and data checks → per-attempt quota reservation → existing router/decoder → usage reconciliation → owner revalidation and conditional business save. With rollout off, existing System execution remains available within feature policy; a Personal choice is blocked rather than changed to System.

```mermaid
sequenceDiagram
  participant O as Business owner
  participant C as Persisted source classifier
  participant R as Existing credential resolver
  participant Q as Usage and quota
  participant P as Existing provider router
  O->>C: Verify owner and official/self origin
  C-->>O: Server-authored execution context
  O->>R: Task, typed data classes, original decoder
  R->>R: Policy, selected source, approval, consent, credential pin
  loop Each actual attempt / bounded retry
    R->>C: Recheck access and context
    R->>Q: Reserve one inference
    Q-->>R: Reservation or typed rejection
    R->>P: Execute pinned source with existing operating policy
    P-->>Q: Tokens or unknown, outcome, duration, retry index
  end
  R-->>O: Validated result and safe provenance
  O->>C: Recheck under owner transaction before saving
  O->>O: Conditional lease save; original scores/publication
```

No provider I/O is added inside an evaluation database transaction. The existing processing-token predicates, rubric decoders, band calculations, teacher review, publication and notifications remain the business owner's responsibility. A short Writing response handled by the original rule engine has no provider inference and is not reported as generated AI output.

## Feature access policy matrix

| Persisted business context | Feature | Source | Additional requirements |
|---|---|---|---|
| Student Mentor, separate from Tutor history | MENTOR | explicit permitted System or Personal | CHAT approval and separate provider-specific consent for Personal |
| Private Speaking vocabulary lookup | DICTIONARY_SELF | explicit permitted System or Personal | LEARNING_TEXT capability; no write to a shared dictionary |
| Writing self-practice | WRITING_SELF | explicit permitted System or Personal | ESSAY; IMAGE added automatically when a chart is attached |
| Speaking self-practice | SPEAKING_SELF | explicit permitted System or Personal | TRANSCRIPT and AUDIO; actual recording required by original evaluator |
| Self-practice Examiner follow-up | EXAMINER_SELF | explicit permitted System or Personal | session owner/state/version and TRANSCRIPT |
| Student Quick Speaking | QUICK_SPEAKING | explicit permitted System or Personal | TRANSCRIPT; AUDIO added automatically, existing Gemini audio order retained |
| Assigned or otherwise non-self attempt | ASSIGNMENT_EVALUATION | SYSTEM_ONLY | persisted assignment/origin, fresh scope before save |
| Placement link, durable binding or placement metadata | OFFICIAL_PLACEMENT | SYSTEM_ONLY | backend-owned marker survives removal of visible placement association |
| Staff Writing retry | ASSIGNMENT_EVALUATION or OFFICIAL_PLACEMENT | SYSTEM_ONLY | server-authored force-System job context |
| Management import | MANAGEMENT_IMPORT | SYSTEM_ONLY | LEARNING_TEXT; draft parsing does not create/publish a test |
| Staff Mentor/Quick/vocabulary; synthetic admin probes/trial | OPERATIONS | SYSTEM_ONLY | real staff profile accounting; synthetic probes cannot carry student documents |
| Shared/public dictionary and translation | existing public APIs | legacy System | no Personal eligibility; guest quota/accounting remains a disclosed review gap |

The four policy codes remain unchanged. `SYSTEM_ONLY` and `PERSONAL_ONLY` restrict the admissible source. The existing `AiSourcePolicy` checks preferred policies and consent. New business integrations pin the explicitly selected admissible source for an invocation: automatic cross-source fallback is disabled, including for preferred policies. Existing Tutor source behavior is preserved. A change to policy does not authorize spending from a different source. Users can explicitly choose System in settings when recovering from a blocked Personal choice.

System can continue through configured System routes under the existing operating fallback switches, only after approval/data checks at each route. Personal is pinned to one owner connection, version, provider and task-configured approved model. A 429 terminates the chain and blocks new governed calls to the same credential during its `Retry-After` period; it does not rotate keys or change source. A changed credential/configuration or revoked data consent stops subsequent attempts. An already transmitted request cannot be recalled.

## Provider / model capability matrix

This matrix describes the repository's adapters, not vendor guarantees or a new commercial model certification.

| Adapter | Explicit key / text | Text streaming | Image | Audio | Model approval |
|---|---|---|---|---|---|
| Gemini | supported | existing support | adapter supports | adapter supports | each model/task/data class must be reviewed separately |
| NVIDIA | supported | existing support | unsupported by current adapter | unsupported | text model/task/data allowlist required |
| OpenAI | supported | existing support | unsupported by current adapter | unsupported | text model/task/data allowlist required |
| Anthropic | supported | existing support | unsupported by current adapter | unsupported | text model/task/data allowlist required |
| OpenRouter | supported | existing support | unsupported by current adapter | unsupported | text model/task/data allowlist required |
| Custom compatible System providers | existing System routes/probes | no new Personal streaming claim | unsupported | unsupported | student-data approval is not available in current approval schema |
| Speaches STT/TTS | separate speech configuration | not an LLM stream | not applicable | existing separate speech API | not migrated to a Gemini/NVIDIA key |
| LibreTranslate, ML Kit, OS/browser speech | separate service/device controls | not applicable | not applicable | platform dependent | outside Personal LLM model allowlist |

No capability rows are seeded as approved. Effective access requires adapter support, the existing task route, provider model allowlist, an enabled exact model/task/data-class review and valid owner consent where Personal is used. Unknown combinations fail before provider I/O. A catalog/authentication success alone is not evidence of inference or media compatibility. This phase makes no claims about commercial model scoring quality, calibrated confidence, or vendor throughput.

## Consent and data handling

New data consent uses `learning-ai-v2`, scoped by owner, feature, provider and data class, with a 30-day maximum. It is bound to the current provider approval revision and credential version. Ordinary `personal-ai-v1` source consent remains necessary and does not grant essay, transcript, audio or image access. Provider learning-data review and age/profile eligibility are checked separately. Changing data capability review revokes affected consent; key replacement/toggle/rotation cannot preserve stale authorization silently.

Obvious email/contact numbers, API credentials, bearer tokens and account-secret assignments are rejected by a shared disclosure guard rather than rewriting assessed evidence. This is a deterministic input filter, not a guarantee of complete PII detection. No new profile/contact/financial fields are added to prompts. Public dictionary/translation input uses the same guard, while its legacy accounting/anonymous consent scope remains explicitly outside the governed coverage claim.

Usage/audit contain identifiers, source, provider/model, outcome, tokens when measured, retry index and duration. They do not store decrypted credentials, essays, audio or chat content. Business histories remain in their existing owner stores. Unknown token or historical retry data stays unknown.

## Quota allocation and reconciliation

Owner locking, per-account/day/token/feature/concurrency controls and existing owner official reserves are reused. New business attempts reserve separately and carry `business_request_id`, `inference_sequence` and `retry_index`. Business requests and provider attempts are therefore different counters. A failed/invalid provider response still consumes an actual attempt. No reservation is created for a rejected preflight. Successful measured token counts reconcile the reservation; unknown usage retains its conservative estimate.

The optional System pool serializes reservations across owners, limits aggregate System requests/tokens/concurrency and protects a separate allocation for ASSIGNMENT_EVALUATION and OFFICIAL_PLACEMENT. Operational probes/imports cannot consume that reserved allocation. Personal usage does not consume the System pool. Leases cover the bounded invocation budget plus a completion margin. The pool defaults disabled; new feature rollouts default disabled. These are internal controls over tracked paths, not a promise of provider quota or protection against uninstrumented legacy traffic.

## Database changes

All changes are forward-only; V137–143 and previous migrations remain unchanged.

| Migration | Purpose |
|---|---|
| V144 | per-feature rollout, exact model/data reviews, expiring data consents, business grouping; AI usage owner FKs support real staff profiles while connections remain student-only |
| V145 | durable assessment job owner/attempt/feature/business ID, no credentials; preserve original evaluator output budgets |
| V146 | nullable AI execution provenance on Writing/Speaking results; no grade backfill |
| V147 | optional shared System pool; preserve import and official evaluation output budgets |
| V148 | nullable historical retry index, captured for new attempts |
| V149 | backend-only durable official AI placement binding; conservative backfill of existing owner-matched references, independent of Adaptive/mastery algorithms |
| V150 | indexes for System daily/active reservation queries |

New tables enable RLS and revoke direct `anon`/`authenticated` access. No fake student/system profile is created for operational accounting. No financial table, calculation, integration or migration is changed.

## API additions and compatibility

Existing business payloads stay compatible; Mentor/private vocabulary/Quick Speaking add optional secret-free `aiAccess` provenance. Mentor accepts optional `X-AI-Request-ID` for duplicate suppression; absent headers receive a server-generated ID. Business source/feature is never accepted as an execution override.

| Method/path under `/api/v1` | Contract / permission |
|---|---|
| GET `/student/ai/migration` | rollout rows: feature/enabled/revision/implemented; student |
| GET `/student/ai/status/{feature}` | resolver metadata for an implemented self-study feature; no provider call; student |
| GET `/student/ai/data-consents` | current valid own consent metadata only; student |
| PUT `/student/ai/data-consents` | `{feature,provider,dataClasses,consentVersion:"learning-ai-v2"}`; 204; student |
| DELETE `/student/ai/data-consents/{feature}/{provider}` | revoke own data consent; 204; student |
| GET `/student/writing/attempts/{id}/ai-access` | owned persisted attempt classification and next-request status |
| GET `/student/speaking/attempts/{id}/ai-access` | owned evaluation status/classification |
| GET `/student/speaking/attempts/{id}/examiner-ai-access` | owned follow-up context; official origin remains System-only |
| PUT `/admin/settings/ai/access/migration/{feature}`; GET `/admin/settings/ai/access/migration` | optimistic `{enabled,revision}` and rollout list; admin only |
| GET/PUT `/admin/settings/ai/access/data-capabilities` | exact model/task/data review and evidence HTTPS URL; admin only |
| GET `/admin/settings/ai/access/inference-statistics` | 7-day source/feature/provider/model/outcome/attempt/business/retry/unknown counters; admin only |
| GET/PUT `/admin/settings/ai/access/system-pool` | internal pool limits, protected assessment reserve, optimistic revision; admin only |
| GET `/admin/settings/ai/access/system-pool/usage` | today's tracked System allocation by feature; admin only |

Errors use the existing coded envelope. 403 denies authority/eligibility/consent; 404 hides other owners; 409 denotes duplicate or changed context/configuration; 422 rejects data/model/input shape; 429 returns internal/provider limits and `Retry-After`; 503/504 identify unavailable/timed-out execution. Provider messages and keys are not echoed. Provider failures no longer become fabricated Mentor/vocabulary success. Existing official scoring decoders and teacher publication semantics are retained.

## UI and rollback

Main reuses AI Connections, adds separate data consent and current status next to migrated activities. Official assessment notices are classified on the server and do not offer a Personal selector. Management extends the existing AI settings panel with rollout, data review, actual inference/error statistics and shared System pool. Mobile reads the same account endpoints, displays provenance/quota and links to Main; it never stores or calls a personal provider key. Production Mobile builds set `MAIN_WEB_BASE_URL` to the approved Main origin; local API hosts can link to port 3000. No account token is transferred in the URL.

Rollback is a control change, not destructive SQL: disable the affected rollout and/or capability, retain usage/consents/history/receipts, and inspect pending jobs. Personal preferences remain visible and blocked until an explicit admissible source choice. Existing System paths may continue only within feature policy. Disabling a feature stops it; disabling Personal does not authorize an alternative paid source. Do not drop migrations or downgrade a database containing these tables. Interrupted jobs retain the existing explicit-retry/manual-review recovery. Migration rollback and production restart/kill testing are not represented as performed by local fixture tests.
