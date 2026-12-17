# Migration coverage and security matrix

## Independent coverage dimensions

| Dimension | Scope / denominator | Interpretation |
|---|---|---|
| Server LLM code integration | 11 of 13 execution sites | L01–L09, L12–L13 use the existing resolver; L10–L11 remain public legacy gaps |
| Previously integrated code | 2 sites | Connection check and pinned Tutor stream, including existing tool rounds |
| Newly integrated code | 9 sites | Mentor, private vocabulary, Writing, Speaking, Examiner follow-up, Quick Speaking, import, admin trial and probe |
| Business eligibility for Personal | 8 of 13 sites | Includes synthetic own connection test and existing Tutor; six new private study callers have conditional eligibility |
| Personal enabled by migration | 0 new features by default | New rollout defaults off; no key/provider/model approval is activated by SQL |
| Runtime usage coverage | tracked invocations only | Production traffic was not measured; disabled rollouts use legacy System or block Personal according to policy |
| Separate media/translation/device scope | 17 additional execution sites | 3 server services + 2 offline script sites + 12 device/browser sites; not counted as governed LLM calls |
| Commercial model quality | not measured | Fake local provider transport validates software behavior, not IELTS assessment quality |

Business/request and inference counts are separate. Coverage is not inferred from file, controller or endpoint counts. Source integration is not proof that a deployment has enabled the flag. The full inventory records callers without a private owner context, separate credentials and unresolved data-review requirements.

## Security and behavior matrix

| Condition | Enforced result | Evidence scope |
|---|---|---|
| Client submits owner, feature, source or mode hints | JWT and persisted source determine actual business context; display-only metadata cannot override execution | controller/owner/placement integration cases |
| Other owner reads connection or assessment status | hidden connection or 404; no key or other owner's result | existing Hybrid and new source-scope tests |
| Admin tries Personal for official/import/operations | policy rejected; actual source remains System | locked-policy and real official/management tests |
| Placement display link is removed | backend-only AI binding retains official classification | real Portal link, actual Testing classifier and Writing worker test |
| Job context changes after queue | stop before inference, or reject under owner lock before save | origin-change and lease/current-scope tests |
| Data consent expired/revoked or key version changed | no inference; no implicit System spend | private Mentor and worker cases |
| Plain chat consent with essay/transcript/audio/image | insufficient; exact data class and provider review required | vocabulary, Writing, Speaking and Quick tests |
| Audio/image omitted from caller's declared classes | resolver derives the extra class from the actual typed request | multimodal approval tests |
| Unsupported adapter/model capability | reject before provider network | unknown model/audio approval cases |
| Student age or birth date does not satisfy approval | governed student learning inference blocked | age/profile cases; staff synthetic probe is separately classified |
| Provider 401 / invalid personal key | credential/version-specific state and circuit; no Personal→System fallback | existing Hybrid isolation and new business source tests |
| Provider 429 | `Retry-After`, no alternate credential/source, credential cooldown across new governed calls | local HTTP 429 and repeated-call tests |
| Transient retry | new quota reservation and attempt metadata for every actual inference | bounded retry and per-retry quota tests |
| Pool/concurrency exhausted | 429 before network; another owner's private key is never borrowed | shared System pool and concurrent owner test |
| General System demand reaches reserved allocation | self/operational demand blocked; official assessment can use its protected allocation | two-owner pool allocation test |
| Invalid structured result | error/failed evaluation; no fabricated success/grade | JSON/rubric/translation validation and unchanged original scoring tests |
| Duplicate business request | no duplicate inference; existing business receipt/lease remains authoritative | Mentor request ID, existing Examiner/Tutor replay and conditional worker save tests |
| Provider omits token usage | null and unknown counter; no fake zero usage | actual Gemini-shaped fake response test |
| Rollout disabled with saved Personal | saved preference/history retained, next Personal invocation blocked | rollback API test and browser scenario |
| Mobile account switches during a request | existing session-generation guard cancels stale metadata | Flutter account-switch test |
| Obvious contact/secret input | deterministic rejection without rewriting assessment evidence | shared input guard and Mentor input test |
| Public dictionary/translation, offline publishing and browser/device speech | explicitly outside full Hybrid quota/consent claim | source inventory; separate review required |

## Preservation boundaries

The migration does not add scoring formulas, submit answers for the learner, publish teacher results, modify FSRS/mastery algorithms, register new Tutor tools or implement P1 actions. Existing real finance, invoices, payments, SePay and their configuration/migrations are outside the edit scope. Tests use disposable data; no live financial transaction or commercial provider activation is part of verification.

Concurrent Flashcard/SRS changes observed during web verification are preserved and reported separately in source-preservation evidence. A whole-checkout result describes its captured source state and must not be interpreted as ownership of unrelated edits.

## Review gaps and final-QA preparation

Public guest dictionary/translation needs a real anonymous/system quota identity and data-disclosure/consent design before claiming governance. No fake student profile is introduced to hide this gap. The publishing script's external translation endpoint and content licensing require their own review. Browser/OS recognition and synthesis can use platform services whose transport and retention differ by platform.

Production provider contracts, exact commercial model quality, guardian/region/retention review, physical device testing, production restart/kill recovery and load/SLA measurements remain operational acceptance work. Existing Tutor P1 deferrals remain unchanged. Preparing these checkpoints is not execution of Phase 7 or production rollout.
