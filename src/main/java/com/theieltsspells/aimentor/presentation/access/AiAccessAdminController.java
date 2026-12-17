package com.theieltsspells.aimentor.presentation.access;

import com.theieltsspells.aimentor.application.access.*;
import com.theieltsspells.shared.ai.AiProvider;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

@RestController
@RequestMapping("/api/v1/admin/settings/ai/access")
@PreAuthorize("hasAuthority('admin')")
@RequiredArgsConstructor
@Validated
@Tag(name="AI Administration - Hybrid access")
public class AiAccessAdminController {
    private final AiAccessAdminService service;
    private final AiMigrationService migration;
    @GetMapping("/system-pool") public AiMigrationTypes.SystemPool systemPool() {return migration.systemPool();}
    @GetMapping("/system-pool/usage") public java.util.List<java.util.Map<String,Object>> systemPoolUsage() {return migration.systemPoolUsage();}
    @PutMapping("/system-pool") public AiMigrationTypes.SystemPool systemPool(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody AiMigrationTypes.SystemPool input) {
        return migration.systemPool(UUID.fromString(jwt.getSubject()),input);
    }
    @GetMapping("/migration") public java.util.List<AiMigrationTypes.Rollout> rollouts() {return migration.rollouts();}
    @PutMapping("/migration/{feature}") public java.util.List<AiMigrationTypes.Rollout> rollout(@AuthenticationPrincipal Jwt jwt,@PathVariable Feature feature,
            @Valid @RequestBody AiMigrationTypes.RolloutUpdate input) {return migration.rollout(UUID.fromString(jwt.getSubject()),feature,input);}
    @GetMapping("/data-capabilities") public java.util.List<java.util.Map<String,Object>> capabilities() {return migration.capabilities();}
    @GetMapping("/inference-statistics") public java.util.List<java.util.Map<String,Object>> inferenceStatistics() {return migration.inferenceStatistics();}
    @PutMapping("/data-capabilities") public void capability(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody AiMigrationTypes.Capability input) {
        migration.capability(UUID.fromString(jwt.getSubject()),input);
    }
    @GetMapping public AdminAccess get() { return service.get(); }
    @PutMapping public AdminAccess configure(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody ConfigurationUpdate input) {
        return service.configure(UUID.fromString(jwt.getSubject()),input);
    }
    @PutMapping("/providers/{provider}") public AdminAccess approve(@AuthenticationPrincipal Jwt jwt,@PathVariable AiProvider provider,@Valid @RequestBody ApprovalUpdate input) {
        return service.approve(UUID.fromString(jwt.getSubject()),provider,input);
    }
    @PutMapping("/policies/{feature}") public AdminAccess policy(@AuthenticationPrincipal Jwt jwt,@PathVariable Feature feature,@Valid @RequestBody PolicyUpdate input) {
        return service.policy(UUID.fromString(jwt.getSubject()),feature,input);
    }
    @GetMapping("/usage") public java.util.List<UsageGroup> usage(@RequestParam(defaultValue="7") @Min(1) @Max(90) int days) { return service.usage(days); }
    @GetMapping("/personal-connection-statistics") public java.util.List<java.util.Map<String,Object>> statistics() { return service.statistics(); }
    @GetMapping("/audit") public java.util.List<java.util.Map<String,Object>> audit() { return service.audit(); }
}
