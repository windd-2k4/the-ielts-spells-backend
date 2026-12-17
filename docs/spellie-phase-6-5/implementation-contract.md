# Phase 6.5 implementation contract

Development/test only. No provider activation, production migration, financial changes, new Tutor tools, scoring changes or thesis edits are authorized.

## Execution contract

Business owners continue to build prompts, validate structured results and save business records. The existing `AiCredentialResolver` resolves credentials; `AiProviderRouter` remains the only generation engine. A public module API exposes synchronous execution without exporting repositories. The router reports each actual attempt, including retries and invalid structured responses, to a reservation lifecycle. Policy/consent/quota failures occur before network execution and are never converted into generated content.

New integrations are rolled out independently. Their rollout defaults to disabled, preserving existing System execution. A Personal preference with a disabled rollout fails closed instead of switching cost source. Turning off rollout does not delete connections, preferences, usage, conversations or receipts. Existing Tutor execution remains unchanged.

Personal selection is explicit and pinned for a business invocation: a provider outage, 401, 429 or decoder failure cannot change to System. System execution uses the existing task routes, model order, decoder and operating policy. Each retry rechecks access, provider approval and credential version. Unknown usage remains null. A business request identifier groups separately reserved inference attempts.

## Identity and classification

Authenticated identity comes from the JWT. A private student Mentor request uses MENTOR; staff requests use OPERATIONS. Shared dictionary cache generation, management import, provider probes and operational material generation are System-only. Writing/Speaking ownership and official origin must be read from persisted attempts, assignments and placement links, never request mode. Background jobs must resolve fresh access when executed. Media services keep their existing credentials; unsupported data/model combinations must fail before network.

## API compatibility

Existing business request/response schemas and scoring decoders are preserved. Additional access metadata is additive. Existing `/api/v1/student/ai` and `/api/v1/admin/settings/ai/access` resources own migration settings, consent and aggregate usage. No client receives decrypted keys. Consent to ordinary chat does not grant access to essays, transcripts, recordings or images. Learning data requires separate provider-specific, expiring consent and operator approval; unknown model capability fails closed.

## Verification and preservation

Migrate A (Mentor), then B (personal content), C (evaluation), D (Examiner/Quick Speaking), E (official/management), with a recorded regression between groups. Use real Spring/PostgreSQL owner services with local fake provider transports. Keep all existing assertions. The authorized GoalGap fixture constructor correction is isolated from production Adaptive code. All-source compilation must have no exclusions. Snapshot hashes in `baseline.json` distinguish Phase 6.5 edits from existing dirty work.

No completion percentage is inferred from endpoint or class counts. Inventory rows represent execution sites; code integration, enabled rollout, BYOK eligibility, tested paths and runtime accounting are reported separately. Any legacy or unsupported site remains visible in handover.
