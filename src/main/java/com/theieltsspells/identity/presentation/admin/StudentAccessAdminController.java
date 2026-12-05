package com.theieltsspells.identity.presentation.admin;

import com.theieltsspells.identity.StudentPlanService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/students/{studentId}/access-plan")
@PreAuthorize("hasAuthority('admin')")
public class StudentAccessAdminController {
    private final StudentPlanService service;
    @GetMapping public StudentPlanService.View get(@PathVariable UUID studentId) { return service.get(studentId); }
    @PutMapping public StudentPlanService.View update(@PathVariable UUID studentId,@Valid @RequestBody StudentPlanService.Update input,@AuthenticationPrincipal Jwt actor) {
        return service.update(studentId,input,UUID.fromString(actor.getSubject()));
    }
}
