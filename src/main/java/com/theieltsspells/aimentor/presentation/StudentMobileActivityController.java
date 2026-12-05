package com.theieltsspells.aimentor.presentation;

import com.theieltsspells.aimentor.application.StudentMobileActivityService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/student/portal")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class StudentMobileActivityController {
    private final StudentMobileActivityService service;

    @PostMapping("/activity")
    public StudentMobileActivityService.ActivityReceipt record(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody StudentMobileActivityService.ActivityRequest request) {
        return service.record(UUID.fromString(jwt.getSubject()), request);
    }

    @GetMapping("/mobile-activity-summary")
    public StudentMobileActivityService.ActivitySummary summary(@AuthenticationPrincipal Jwt jwt) {
        return service.summary(UUID.fromString(jwt.getSubject()));
    }
}
