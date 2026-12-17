package com.theieltsspells.adaptivelearning.presentation.admin;

import com.theieltsspells.adaptivelearning.application.AdaptiveRecommendationEngine;
import com.theieltsspells.academic.application.AcademicMembershipService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.time.OffsetDateTime;
import java.util.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/admin/courses/{courseId}/adaptive-learning/learners/{learnerId}/overrides")
@PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'test.assignment.manage')")
public class AdaptiveOverrideController {
    private final AdaptiveRecommendationEngine engine;
    private final AcademicMembershipService memberships;
    private final com.theieltsspells.adaptivelearning.application.AdaptiveLearningApplicationService adaptive;
    public record Create(@NotNull UUID contentMappingId,@NotBlank @Size(max=1000) String reason,
                         @NotNull @Future OffsetDateTime lockedUntil) { }
    public record Cancel(@NotBlank @Size(max=1000) String reason) { }
    private void enrolled(UUID course,UUID learner) {
        if(!memberships.hasActiveEnrollment(course,learner)) throw new AccessDeniedException("Học viên không thuộc khóa học đang hoạt động");
    }
    @GetMapping("/context") public Map<String,Object> context(@PathVariable UUID courseId,@PathVariable UUID learnerId) {
        enrolled(courseId,learnerId);
        return Map.of("profile",adaptive.learnerProfile(learnerId),"mappings",adaptive.contentMappings().mappings(),"overrideMaximumDays",engine.overrideMaximumDays());
    }
    @GetMapping public List<Map<String,Object>> list(@PathVariable UUID courseId,@PathVariable UUID learnerId) {
        enrolled(courseId,learnerId); return engine.overrides(learnerId,courseId);
    }
    @PostMapping public Map<String,UUID> create(@PathVariable UUID courseId,@PathVariable UUID learnerId,@Valid @RequestBody Create request,@AuthenticationPrincipal Jwt jwt) {
        enrolled(courseId,learnerId);
        return Map.of("id",engine.override(learnerId,request.contentMappingId(),courseId,UUID.fromString(jwt.getSubject()),request.reason(),request.lockedUntil()));
    }
    @PostMapping("/{id}/cancel") public Map<String,Boolean> cancel(@PathVariable UUID courseId,@PathVariable UUID learnerId,@PathVariable UUID id,@Valid @RequestBody Cancel request,@AuthenticationPrincipal Jwt jwt) {
        enrolled(courseId,learnerId); engine.cancel(learnerId,courseId,id,UUID.fromString(jwt.getSubject()),request.reason());
        return Map.of("cancelled",true);
    }
}
