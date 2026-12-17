package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.shared.ai.AiProvider;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AiAccessTypes {
    private AiAccessTypes() { }
    public static final String CONSENT_VERSION = "personal-ai-v1";
    public enum Source { SYSTEM, PERSONAL }
    public enum Policy { SYSTEM_ONLY, PERSONAL_ONLY, SYSTEM_PREFERRED, PERSONAL_PREFERRED }
    public enum Feature {
        CONNECTION_TEST, TUTOR, MISTAKE_EXPLANATION, MENTOR, QUICK_SPEAKING, WRITING_SELF,
        SPEAKING_SELF, EXAMINER_SELF, DICTIONARY_SELF,
        MANAGEMENT_IMPORT, MATERIAL_GENERATION, ASSIGNMENT_EVALUATION, OFFICIAL_PLACEMENT, OPERATIONS;
        public boolean official() { return ordinal() >= MANAGEMENT_IMPORT.ordinal(); }
        public boolean configurable() { return switch(this) {
            case TUTOR,MISTAKE_EXPLANATION,MENTOR,QUICK_SPEAKING,WRITING_SELF,SPEAKING_SELF,EXAMINER_SELF,DICTIONARY_SELF -> true;
            default -> false;
        }; }
        public boolean integrated() { return this==CONNECTION_TEST||configurable()||switch(this) {
            case MANAGEMENT_IMPORT,ASSIGNMENT_EVALUATION,OFFICIAL_PLACEMENT,OPERATIONS -> true;
            default -> false;
        }; }
    }
    public record Configuration(boolean enabled, int dailyRequests, long dailyTokens, int concurrentRequests,
                                long revision, boolean encryptionReady, String consentVersion, int officialReservedRequests, long officialReservedTokens) { }
    public record ConfigurationUpdate(boolean enabled, @Min(1) @Max(10000) int dailyRequests,
            @Min(128) @Max(100000000) long dailyTokens, @Min(1) @Max(10) int concurrentRequests,
            @PositiveOrZero long revision, @Min(0) int officialReservedRequests, @Min(0) long officialReservedTokens) { }
    public record ProviderApproval(AiProvider provider, boolean enabled, int minimumAge, List<String> models,
            String termsUrl, String dataPolicy, Instant reviewedAt, long revision, boolean learningContextEnabled) { }
    public record ApprovalUpdate(boolean enabled, @Min(18) @Max(100) int minimumAge,
            @NotNull @Size(max=100) List<@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/:-]{0,159}") String> models,
            @NotNull @Size(max=500) String termsUrl, @NotNull @Size(max=2000) String dataPolicy,
            @PositiveOrZero long revision, boolean learningContextEnabled) {
        public ApprovalUpdate(boolean enabled,int minimumAge,List<String> models,String termsUrl,String dataPolicy,long revision) {this(enabled,minimumAge,models,termsUrl,dataPolicy,revision,false);}
    }
    public record FeaturePolicy(Feature feature, Policy policy, boolean enabled, boolean official,
            int dailyRequests, int maxInputChars, int maxOutputTokens, long revision, boolean integrated) { }
    public record PolicyUpdate(@NotNull Policy policy, boolean enabled, @Min(1) @Max(10000) int dailyRequests,
            @Min(1) @Max(100000) int maxInputChars, @Min(1) @Max(32000) int maxOutputTokens,
            @PositiveOrZero long revision) { }
    public record Connection(UUID id, AiProvider provider, String maskedKey, boolean enabled, String state,
            Instant checkedAt, Instant lastUsedAt, String lastError, long revision) { }
    public record SaveConnection(@NotBlank @Size(min=8,max=4096) String apiKey, @PositiveOrZero long revision) {
        @Override public String toString() { return "SaveConnection[redacted]"; }
    }
    public record ToggleConnection(boolean enabled, @PositiveOrZero long revision) { }
    public record Preference(Feature feature, Source source, AiProvider provider, String consentVersion, Instant consentAt) { }
    public record PreferenceUpdate(@NotNull Feature feature, @NotNull Source source, AiProvider provider,
                                   @Size(max=80) String consentVersion) { }
    public record ConnectionTest(@NotNull UUID clientRequestId,
            @NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/:-]{0,159}") String model,
            @NotBlank @Size(max=80) String consentVersion) { }
    public record TestResult(boolean success, Source source, AiProvider provider, String model,
            Instant checkedAt, UUID requestId, boolean usageKnown, Long inputTokens, Long outputTokens) { }
    public record StudentAccess(Configuration configuration, List<ProviderApproval> providers,
            List<FeaturePolicy> policies, List<Connection> connections, List<Preference> preferences) { }
    public record Usage(long requestsToday, long reservedTokensToday, long activeRequests,
            int dailyRequestLimit, long dailyTokenLimit, int concurrencyLimit, String dayTimezone,
            List<UsageGroup> groups) { }
    public record UsageGroup(String feature, String provider, String model, String source,
            long attempts, Long inputTokens, Long outputTokens, long unknownUsageAttempts) { }
    public record AdminAccess(Configuration configuration, List<ProviderApproval> providers,
            List<FeaturePolicy> policies) { }
}
