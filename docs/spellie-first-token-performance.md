# Spellie: preparation latency before the first token

## Scope

This change reduces database round trips before the provider starts streaming. It changes no HTTP endpoint, request/response DTO, environment variable, migration, provider, model or timeout. The frontend remains compatible without changes.

`ConversationRepository.generationHistory(owner, generation)` reads at most 40 prior eligible messages and their linked generation/context metadata in one PostgreSQL statement. It enforces conversation ownership in the query. The message cutoff, ordering, latest completed assistant selection and latest linked regeneration behavior match the previous implementation. Context references are decoded into the same typed `Ref` before comparison.

The old path used one history statement plus a generation lookup and reference lookup for each linked row: up to 81 statements for 40 rows. The new path uses one statement for that projection. This count excludes the existing live context/tool authorization queries, which still run after metadata retrieval. Data is not cached between requests.

`AiCredentialResolver.tutorRequestLimits` reads current policy sizing directly, avoiding a full provider/credential/eligibility enumeration solely to obtain input/output limits. The streaming resolver still independently reads current policy, verifies active-account eligibility, source consent, provider/model availability and current credentials, and reserves quota before contacting the provider. Request limits and rejection behavior are unchanged. An unused contextual message lookup was also removed.

## Preserved behavior

- English/IELTS scope instructions in general, contextual and native-tool conversations.
- Authentication, ownership, HTTPS production rules and localhost exception.
- Context reference matching, current source authorization, freshness/digest checks and per-delta revocation checks.
- Personal consent, credential version pinning, quotas, cancellation, recovery and durable partial replies.
- Existing no-age requirement and default system AI access.
- Financial workflows, shared finance behavior, configuration, database structures and data.

## Verification

`TutorRequestLimitsTests` covers unchanged caps, fresh policy reads, lower policy limits and unsupported feature rejection. The PostgreSQL test `batchedHistoryPreservesBoundedOrderedRegenerationContextAndOwnerIsolation` compares the new projection against the former query sequence on a 40-row window, including failed regeneration metadata, typed context, tool mode, future message exclusion, wrong owner and unknown generation. It also verifies one JDBC query for the batch. It reports local query timing as diagnostic data only; there is no timing threshold dependent on machine load.

Existing conversation/context/adaptive/native-tool tests exercise actual HTTP streaming through a local fake provider, including partial replies, interrupted streams, access denials, source revocation, prompt scope propagation and bounded multi-step tools.

Task evidence: `D:/KLTN/.qa/spellie-ttft-20261217`. Final full `mvn verify` completed successfully on 2026-12-18: 1,514 tests detected, 1,019 passed, 495 skipped, zero failures/errors. The 25 focused tests also passed. Source and frozen-input drift checks were empty. All skipped cases are recorded in the reports; the six added skips are the new inherited history case in opt-in browser suites. Builds use an isolated frozen source copy and output directory, not the running IDE backend output. Paid provider tests and financial mutating integrations are disabled.

## Measurement limits

Reducing database round trips addresses application preparation, especially with remote PostgreSQL and long conversations. Provider queueing, model computation, transport and client rendering still contribute to the first visible text. Query-count reduction is not an end-to-end speedup percentage. No live commercial AI inference or before/after browser first-token benchmark is claimed by this change.
