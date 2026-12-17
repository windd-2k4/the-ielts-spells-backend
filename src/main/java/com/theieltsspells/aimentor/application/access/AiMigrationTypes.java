package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.shared.ai.AiProvider;
import com.theieltsspells.shared.ai.AiTaskType;
import jakarta.validation.constraints.*;
import java.util.List;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

public final class AiMigrationTypes {
    private AiMigrationTypes() { }
    public static final String DATA_CONSENT_VERSION="learning-ai-v2";
    public enum DataClass { CHAT, LEARNING_TEXT, ESSAY, TRANSCRIPT, AUDIO, IMAGE }
    public record Rollout(Feature feature,boolean enabled,long revision,boolean implemented) { }
    public record RolloutUpdate(boolean enabled,@PositiveOrZero long revision) { }
    public record SystemPool(boolean enabled,@Min(1) @Max(1000000) int dailyRequests,
            @Min(128) @Max(1000000000) long dailyTokens,@Min(1) @Max(100) int concurrentRequests,
            @Min(0) int assessmentReservedRequests,@Min(0) long assessmentReservedTokens,@PositiveOrZero long revision) { }
    public record Capability(@NotNull AiProvider provider,@NotBlank @Size(max=160) String model,
            @NotNull AiTaskType task,@NotNull DataClass dataClass,boolean enabled,
            @NotBlank @Size(max=500) String evidenceUrl) { }
    public record DataConsent(@NotNull Feature feature,@NotNull AiProvider provider,
            @NotEmpty @Size(max=6) List<@NotNull DataClass> dataClasses,@NotBlank String consentVersion) { }
}
