package com.theieltsspells.studentportal.presentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.theieltsspells.studentportal.application.StudentPlacementService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Validated
@RequiredArgsConstructor
@RequestMapping("/api/v1/student/placement-tests")
public class StudentPlacementController {
    private final StudentPlacementService placement;
    private final com.theieltsspells.studentportal.application.StudentLearningGapService learningGap;

    @GetMapping("/goal-gap")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    public com.theieltsspells.studentportal.application.StudentLearningGapService.Gap gap(@AuthenticationPrincipal Jwt jwt) {
        return learningGap.get(UUID.fromString(jwt.getSubject()));
    }

    public record LinkAttemptRequest(@NotBlank String part, @NotNull UUID attemptId) { }

    @GetMapping("/current")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    public StudentPlacementService.PlacementView current(@AuthenticationPrincipal Jwt jwt) {
        return placement.current(UUID.fromString(jwt.getSubject()));
    }

    @PostMapping
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    public StudentPlacementService.PlacementView start(@RequestBody StudentPlacementService.Survey survey,
                                                       @AuthenticationPrincipal Jwt jwt) {
        return placement.start(UUID.fromString(jwt.getSubject()), survey);
    }

    @PostMapping("/{placementId}/attempts")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    public ResponseEntity<Void> link(@PathVariable UUID placementId,
                                     @Valid @RequestBody LinkAttemptRequest request,
                                     @AuthenticationPrincipal Jwt jwt) {
        placement.link(placementId, UUID.fromString(jwt.getSubject()), request.part(), request.attemptId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{placementId}/complete")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    public StudentPlacementService.Completion complete(@PathVariable UUID placementId,
                                                       @RequestBody(required = false) JsonNode request,
                                                       @AuthenticationPrincipal Jwt jwt) {
        return placement.complete(placementId, UUID.fromString(jwt.getSubject()),
                request == null ? null : request.path("detailedReport"));
    }
}
