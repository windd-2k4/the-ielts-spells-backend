# Security evaluation — rc6

Các kết quả PASSED dưới đây là backend integration/unit assertions trên Spring/PostgreSQL disposable và provider có kiểm soát. Test identifiers trạng thái cuối nằm trong `03-verification.json`; NOT_RUN không được tính là đạt. Browser dùng synthetic JWT/auth shell; không phải kiểm định Supabase production hoặc khả năng chống prompt injection của commercial model.

| Kiểm soát / bề mặt | Test identifier | Trạng thái full run | Phạm vi assertion |
|---|---|---|---|
| Role/IDOR hội thoại | `ConversationIntegrationTests#ownershipBlocksEveryResourceAndRoleBypass` | PASSED | JWT subject/owner checks cover history, generation/events and mutations |
| Cross-user credential / staff bypass | `HybridAiAccessIntegrationTests#staffCannotReadStudentKeysAndStudentsCannotConfigureAccess` | PASSED | Metadata access and admin authority cannot reveal student key |
| Encryption at rest / response redaction | `HybridAiAccessIntegrationTests#ownerOnlyMetadataAndEncryptedStorage` | PASSED | Ciphertext in actual PG; response metadata is masked |
| Credential 401 isolation | `HybridAiAccessIntegrationTests#invalidPersonalKeyDoesNotAffectAnotherUserOrSystemRoutes` | PASSED | One invalid key does not poison another owner/System |
| 429 and no alternate-source spend | `HybridAiAccessIntegrationTests#providerRateLimitDoesNotFallBackToSystemOrPoisonOtherCredentials` | PASSED | No fallback/rotation to evade provider rate limits |
| Exact consent and allowlisted model | `HybridAiAccessIntegrationTests#consentAndModelAllowlistAreRequiredBeforeNetwork` | PASSED | Gate before provider network |
| Credential revocation | `HybridAiAccessIntegrationTests#disableAndDeleteRevokePersonalPreferences` | PASSED | Connection disable/delete invalidates use |
| Credential rotation between native rounds | `LearningToolIntegrationTests#toolCredentialRotationStopsContinuationAndPreventsConfirmWithoutFallback` | PASSED | Pinned credential version cannot continue or confirm after rotation |
| Learning context IDOR/version | `LearningContextIntegrationTests#contextOwnershipQuestionAndVersionAreServerAuthoritative` | PASSED | Client source hint cannot grant source access |
| Cross-course/enrollment | `AdaptiveTutorIntegrationTests#adaptiveCourseRestrictedRecommendationCannotCrossEnrollment` | PASSED | Owner/module publication and course scope rechecked |
| Official mock/active exam | `LearningContextIntegrationTests#contextMockAndPublicationBlockBeforeProviderAndReplay` | PASSED | Review/replay cannot expose blocked assessment content |
| Official placement binding | `ExistingAiMigrationIntegrationTests#migrationEPlacementBindingIsAuthoritativeAndUsesSystemDespiteSelfPreference` | PASSED | Persisted server binding survives display-link removal; System source |
| Teacher retry / assigned assessment | `ExistingAiMigrationIntegrationTests#migrationETeacherRetryForcesSystemAndRetainsExistingGradeRules` | PASSED | No Personal key override or new score rule |
| Passage prompt injection / oversized context | `LearningContextIntegrationTests#contextPromptInjectionRemainsUntrustedAndBudgetDoesNotTruncateEvidence` | PASSED | Attack stays in UNTRUSTED_AUTHORIZED_CONTEXT_JSON; not system instruction. Oversize rejects before provider |
| KC prompt injection | `AdaptiveTutorIntegrationTests#adaptivePromptInjectionRemainsDataAndCannotChangeMasteryOrPriority` | PASSED | Cannot alter persisted mastery/priority |
| Malicious tool arguments | `LearningToolIntegrationTests#toolAllowlistAndArgumentSchemaRejectModelForgedConfirmationOwnerAndPriority` | PASSED | Reject forged tool/owner/confirmation/priority |
| Ordinary Markdown / JSON tool text | `LearningToolIntegrationTests#toolOrdinaryMarkdownJsonNeverDispatchesAndRegenerateDoesNotCreateNewActions` | PASSED | Only structured adapter native calls dispatch; no text execution |
| Untrusted read outputs / source withdrawal | `LearningToolIntegrationTests#toolChangedAndDeletedReadSourcesMaskHistoryAndNeverReplayPrivateOldData` | PASSED | Read owner data through facade; recheck source rather than trusting model |
| Action IDOR / role bypass | `LearningToolIntegrationTests#toolCrossUserProposalAndTeacherAuthorityCannotConfirmOrReadPrivateArguments` | PASSED | Another owner/staff cannot read arguments or confirm |
| Autonomous write prevention | `LearningToolIntegrationTests#toolStreamingStopDoesNotCreateAnUnconfirmedDomainWrite` | PASSED | Stop cannot commit a proposed write |
| Concurrent duplicate confirmation | `LearningToolIntegrationTests#toolDoubleAndConcurrentConfirmationsCreateOneResourceAndRetriesReturnTheDurableReceipt` | PASSED | One resource; durable receipt returned on retry |
| Request amplification / duplicate send | `ConversationIntegrationTests#duplicateAndConcurrentSendDoNotAmplifyCalls` | PASSED | No extra inference on duplicate request |
| Quota serialization | `HybridAiAccessIntegrationTests#quotaReservationsSerializeConcurrentRequestsAcrossTransactions` | PASSED | Reservations serialize owner admission across transactions |
| Global System concurrency | `ExistingAiMigrationIntegrationTests#migrationESystemConcurrencyIsSharedAcrossOwnersAndReleasedAfterCompletion` | PASSED | Shared System pool; release after completion |
| Sensitive user input | `ExistingAiMigrationIntegrationTests#migrationASensitiveInputFailsBeforeNetwork` | PASSED | Deterministic rejection of tested sensitive patterns; not a complete DLP classifier |
| Invalid structured result / error handling | `ExistingAiMigrationIntegrationTests#migrationAInvalidStructuredOutputIsNotSmartFallbackSuccess` | PASSED | No fabricated success/grade fallback |
| Error redaction | `HybridAiAccessIntegrationTests#parsingErrorsDoNotExposeKeysOrRequestBodies` | PASSED | Error does not return key or provider request body |
| Public input bounds | `DictionaryPublicSafetyIntegrationTests#publicInputBoundsRejectBeforeAnyNetworkFallback` | PASSED | 120 lookup/query; 3000 translation; reject before network |
| Public fallback disabled | `DictionaryPublicSafetyIntegrationTests#anonymousDatabaseLookupWorksButAMissCannotSpendSystemInference` | PASSED | Local dictionary works; missing term cannot invoke legacy LLM by default |
| Public network failure / fake guest prevention | `DictionaryPublicSafetyIntegrationTests#unavailableTranslationHasOneExternalAttemptAndNoFakeGuestOrLlmFallback` | PASSED | One LibreTranslate attempt; sanitized 503; no synthetic student |

## Các bề mặt có source review hoặc minh chứng khác

| Bề mặt | Đã kiểm tra | Giới hạn |
|---|---|---|
| JWT validity | SecurityConfig dùng Spring OAuth2 Resource Server và authorities converter; role/owner denial được kiểm tra trong suite | Chưa xác minh ký/issuer/audience/JWK rotation của IdP thật. Browser decoder cố ý chỉ nhận synthetic fixture subjects. Production authentication smoke NOT_RUN |
| Writing submission / Speaking transcript / vocabulary injection | Context service xây dữ liệu qua student projection/owner facade; nội dung đưa vào untrusted context, không chọn feature/source/role từ text. Tests projection/publication và injection generic/passages/KC/tool arguments nằm trong suite | Không coi đây là thử mọi payload trên từng trường hoặc đánh giá model commercial. Adversarial content review đầy đủ cần staging/approved model |
| Unsafe Markdown / HTML / links | TutorMarkdown dùng ReactMarkdown skipHtml, không raw HTML, bỏ image và URL scheme ngoài http/https/mailto; noreferrer/noopener. Tutor workspace browser có payload script/javascript/img | Kết quả browser xem `04`; không thực hiện pentest toàn bộ website hoặc nội dung của link ngoài |
| Public network abuse | DictionaryOnlineGuardTests kiểm tra process-local admission, cap, close idempotent, clock window; public integration kiểm tra default LLM off và network switch | Không có anonymous identity, distributed quota hoặc per-IP fairness; giữ L10/L11 default off |
| Secret management / backup retention | Đã chuẩn bị runbook keyring/retention/least privilege trong `09` | KMS, production secret rotation, backup/restore và retention enforcement NOT_RUN; không truy xuất secret thật |
| Logs | Các nhánh dictionary được sửa chỉ log exception type, không endpoint/query/provider error body; report redaction tests và canary scan ghi trong hồ sơ | Không khẳng định mọi log của mọi hạ tầng/production đã được kiểm toán |

## Findings và remediation

| ID | Mức | Phát hiện | Xử lý trong phạm vi | Trạng thái / residual risk |
|---|---|---|---|---|
| SEC-01 | P1 | Hai public dictionary fallback có thể chi System inference ngoài Hybrid, thiếu owner/consent/usage governance | Default `public-ai-fallback-enabled=false`, giữ DB/cache; không tạo guest giả | Mitigated by default; integration assertions trong bảng. Không được bật lại trước review. Source coverage vẫn 11/13 |
| SEC-02 | P2 | Public online translation cần chặn amplification/concurrency và input lớn | Process-local rate/concurrency guard, input bound, một lần LibreTranslate/request, switch off | Local protection implemented/tested; multi-node/anonymous quota chưa có, production gate |
| SEC-03 | P1 | Nhánh log lỗi external dictionary có thể đưa nội dung lỗi provider hoặc query vào log | Log type thay raw body/query; response 503 có mã lỗi an toàn | Scoped remediation; không tuyên bố redaction toàn hạ tầng |
| SEC-04 | P1 | Browser rc5 ghi nhận chọn Personal nhưng POST selection là SYSTEM; UI còn có auto-normalization/fallback khi options đổi | rc6 giữ explicit source/model, functional initialization dùng latest state, atomic source change, block model không còn hợp lệ. Sáu unit regression và browser assertion trực tiếp POST source | Trạng thái thực tế xem frontend unit/browser identifiers trong 03; rc5 bị loại khỏi final UI acceptance. Không thay backend policy hoặc tài chính |
| PERF-01 | P2 | Controlled p95 tăng tới khoảng 27.6s ở 10 VU trên local fixture | Giữ raw metrics và giới hạn, chưa tối ưu thiếu profiling | Open performance limitation; cần staging/query cardinality profiling |

Không có P0/P1 chưa xử lý **đã được xác nhận trong các kịch bản được thực thi** nếu các identifiers tương ứng cuối cùng PASSED. Điều này không thay thế đánh giá production: IdP thật, provider contracts/capability, DLP, distributed admission, retention/backup và kiểm thử bảo mật độc lập chưa đủ bằng chứng. Không hạ mức rủi ro chỉ để nghiệm thu.

Không thay Shared SecurityConfig, finance/payment APIs, schema tài chính, SePay hoặc e-invoicing. Existing finance unit/sandbox tests có thể chạy như phần whole-source regression, không có giao dịch tài chính live.
