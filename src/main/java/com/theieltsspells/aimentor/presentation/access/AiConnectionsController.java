package com.theieltsspells.aimentor.presentation.access;

import com.theieltsspells.aimentor.application.access.*;
import com.theieltsspells.shared.ai.AiProvider;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

@RestController
@RequestMapping("/api/v1/student/ai")
@PreAuthorize("hasAuthority('student')")
@RequiredArgsConstructor
@Tag(name="Student - Hybrid AI connections")
public class AiConnectionsController {
    private final AiConnectionsService service;
    private final AiCredentialResolver resolver;
    private final AiUsageService usage;
    private final AiMigrationService migration;
    @GetMapping("/migration") public java.util.List<AiMigrationTypes.Rollout> migration() { return migration.rollouts(); }
    @GetMapping("/status/{feature}") public com.theieltsspells.shared.ai.AiBusinessAccess.Status status(@AuthenticationPrincipal Jwt jwt,@PathVariable Feature feature) {
        if(!migration.implemented(feature)||feature.official())throw AiAccessException.denied();
        var task=switch(feature) {case WRITING_SELF->com.theieltsspells.shared.ai.AiTaskType.WRITING;case SPEAKING_SELF->com.theieltsspells.shared.ai.AiTaskType.SPEAKING;
            case DICTIONARY_SELF->com.theieltsspells.shared.ai.AiTaskType.DICTIONARY;case QUICK_SPEAKING->com.theieltsspells.shared.ai.AiTaskType.QUIZ;
            case EXAMINER_SELF->com.theieltsspells.shared.ai.AiTaskType.SPEAKING_FOLLOW_UP;default->com.theieltsspells.shared.ai.AiTaskType.CHAT;};
        var data=switch(feature) {case WRITING_SELF->java.util.Set.of(com.theieltsspells.shared.ai.AiBusinessAccess.Data.ESSAY);
            case SPEAKING_SELF->java.util.Set.of(com.theieltsspells.shared.ai.AiBusinessAccess.Data.TRANSCRIPT,com.theieltsspells.shared.ai.AiBusinessAccess.Data.AUDIO);
            case QUICK_SPEAKING,EXAMINER_SELF->java.util.Set.of(com.theieltsspells.shared.ai.AiBusinessAccess.Data.TRANSCRIPT);
            case DICTIONARY_SELF->java.util.Set.of(com.theieltsspells.shared.ai.AiBusinessAccess.Data.LEARNING_TEXT);
            default->java.util.Set.of(com.theieltsspells.shared.ai.AiBusinessAccess.Data.CHAT);};
        return resolver.status(owner(jwt),com.theieltsspells.shared.ai.AiBusinessAccess.BusinessFeature.valueOf(feature.name()),task,data);
    }
    @GetMapping("/data-consents") public java.util.List<java.util.Map<String,Object>> consents(@AuthenticationPrincipal Jwt jwt) { return migration.consents(owner(jwt)); }
    @PutMapping("/data-consents") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void consent(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody AiMigrationTypes.DataConsent input) {migration.consent(owner(jwt),input);}
    @DeleteMapping("/data-consents/{feature}/{provider}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal Jwt jwt,@PathVariable Feature feature,@PathVariable AiProvider provider) {migration.revoke(owner(jwt),feature,provider);}
    @GetMapping("/connections") public StudentAccess get(@AuthenticationPrincipal Jwt jwt) { return service.get(owner(jwt)); }
    @PutMapping("/connections/{provider}") public Connection save(@AuthenticationPrincipal Jwt jwt,@PathVariable AiProvider provider,@Valid @RequestBody SaveConnection input) {
        return service.save(owner(jwt),provider,input);
    }
    @PatchMapping("/connections/{id}") public Connection toggle(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ToggleConnection input) {
        return service.toggle(owner(jwt),id,input);
    }
    @DeleteMapping("/connections/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) { service.delete(owner(jwt),id); }
    @PostMapping("/connections/{id}/rotate-encryption") public Connection rotate(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) { return service.rotate(owner(jwt),id); }
    @PostMapping("/connections/{id}/test") public TestResult test(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody ConnectionTest input) {
        return resolver.test(owner(jwt),id,input);
    }
    @GetMapping("/preferences") public java.util.List<Preference> preferences(@AuthenticationPrincipal Jwt jwt) { return service.get(owner(jwt)).preferences(); }
    @PutMapping("/preferences") public Preference preference(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody PreferenceUpdate input) { return service.preference(owner(jwt),input); }
    @GetMapping("/usage") public Usage usage(@AuthenticationPrincipal Jwt jwt) { return usage.usage(owner(jwt)); }
    private UUID owner(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
