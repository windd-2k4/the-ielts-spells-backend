package com.theieltsspells.testing.presentation.student;

import com.theieltsspells.testing.application.SystemTestAssignmentService;
import com.theieltsspells.testing.application.dto.SystemTestAssignmentResponse;
import com.theieltsspells.shared.persistence.enums.SkillType;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/student/system-test-assignments")
@PreAuthorize("@permissionPolicy.has(authentication, 'assessment.attempt')")
public class StudentSystemTestAssignmentController {
    private final SystemTestAssignmentService service;
    @GetMapping
    public List<SystemTestAssignmentResponse> list(@RequestParam SkillType skill, @AuthenticationPrincipal Jwt jwt) {
        return service.list(UUID.fromString(jwt.getSubject()), skill.name(), true);
    }
}
