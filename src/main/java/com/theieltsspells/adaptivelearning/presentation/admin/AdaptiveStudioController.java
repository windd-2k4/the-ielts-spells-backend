package com.theieltsspells.adaptivelearning.presentation.admin;

import com.theieltsspells.adaptivelearning.application.AdaptiveStudioService;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.*;
import com.theieltsspells.shared.web.PageResponse;
import com.theieltsspells.testing.AdaptiveReadingPractice;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/adaptive-learning/studio")
@RequiredArgsConstructor
@Validated
@Tag(name = "Admin - Adaptive Learning Studio")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("@permissionPolicy.has(authentication, 'student.profile.read')")
public class AdaptiveStudioController {
    private static final String MANAGE = "@permissionPolicy.has(authentication, 'adaptive_learning.manage')";
    private final AdaptiveStudioService service;
    private final com.theieltsspells.adaptivelearning.application.RecommendationPolicies recommendationPolicies;
    private final com.theieltsspells.adaptivelearning.application.AdaptiveRecommendationEngine engine;
    @GetMapping("/recommendation-policy") @PreAuthorize(MANAGE)
    public Map<String,Object> recommendationPolicy() {
        return Map.of("version",recommendationPolicies.version(),"parameters",recommendationPolicies.active(),"overrideMaximumDays",engine.overrideMaximumDays());
    }


    @GetMapping("/policy") public Policy policy() { return service.policy(); }

    @PostMapping("/components") @PreAuthorize(MANAGE)
    public Map<String, String> create(@Valid @RequestBody ComponentWrite request, @AuthenticationPrincipal Jwt jwt) {
        return Map.of("code", service.createComponent(request, actor(jwt)));
    }

    @PutMapping("/components/{code}") @PreAuthorize(MANAGE) @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void update(@PathVariable String code, @Valid @RequestBody ComponentWrite request, @AuthenticationPrincipal Jwt jwt) {
        service.updateComponent(code, request, actor(jwt));
    }

    @PostMapping("/relations") @PreAuthorize(MANAGE) @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void relation(@Valid @RequestBody RelationWrite request, @AuthenticationPrincipal Jwt jwt) { service.createRelation(request, actor(jwt)); }

    @DeleteMapping("/relations") @PreAuthorize(MANAGE) @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void remove(@Valid @RequestBody RelationWrite request, @AuthenticationPrincipal Jwt jwt) { service.removeRelation(request, actor(jwt)); }

    @GetMapping("/tests") @PreAuthorize(MANAGE)
    public List<AdaptiveReadingPractice.TestOption> tests(@AuthenticationPrincipal Jwt jwt) { return service.tests(actor(jwt)); }

    @GetMapping("/questions") @PreAuthorize(MANAGE)
    public PageResponse<Question> questions(@RequestParam UUID testVersionId, @RequestParam(required = false) String q,
                                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.questions(testVersionId, q, page, size);
    }

    @PutMapping("/question-mappings") @PreAuthorize(MANAGE) @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void map(@RequestParam UUID testVersionId, @RequestParam @Size(max = 500) String questionKey,
                    @Valid @RequestBody MappingWrite request, @AuthenticationPrincipal Jwt jwt) {
        service.mapQuestion(testVersionId, questionKey, request, actor(jwt));
    }

    @GetMapping("/activities") @PreAuthorize(MANAGE)
    public PageResponse<Activity> activities(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String q,
                                             @RequestParam(required = false) String component,
                                             @RequestParam(required = false) String status,
                                             @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.activities(actor(jwt), q, component, status, page, size);
    }

    @GetMapping("/matrix")
    public List<MatrixState> matrix(@RequestParam @Size(max = 50) List<UUID> learnerIds) { return service.matrix(learnerIds); }

    @GetMapping("/learners/{learnerId}/evidence")
    public PageResponse<Evidence> evidence(@PathVariable UUID learnerId, @RequestParam(required = false) String component,
                                           @RequestParam(required = false) Boolean correct,
                                           @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.evidence(learnerId, component, correct, page, size);
    }

    @GetMapping("/learners/{learnerId}/decisions")
    public PageResponse<Decision> decisions(@PathVariable UUID learnerId, @RequestParam(required = false) String status,
                                             @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.decisions(learnerId, status, page, size);
    }

    @PostMapping("/simulate") @PreAuthorize(MANAGE)
    public Simulation simulate(@Valid @RequestBody SimulationRequest request) { return service.simulate(request); }

    @GetMapping("/audit") @PreAuthorize(MANAGE)
    public PageResponse<Audit> audit(@RequestParam(required = false) String type,
                                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.auditHistory(type, page, size);
    }

    private UUID actor(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
