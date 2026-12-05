package com.theieltsspells.identity.presentation;

import com.theieltsspells.identity.StudentPlanService;
import com.theieltsspells.identity.application.StudentPlanUpgradeService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/student/access-plan")
@PreAuthorize("hasAuthority('student')")
public class StudentAccessController {
    private final StudentPlanService service;
    private final StudentPlanUpgradeService upgrades;
    @GetMapping public StudentPlanService.View get(@AuthenticationPrincipal Jwt actor) { return service.get(UUID.fromString(actor.getSubject())); }
    @GetMapping("/upgrade-request")
    @Operation(summary = "Xem yêu cầu nâng cấp Pro gần nhất của chính mình")
    public StudentPlanUpgradeService.Current request(@AuthenticationPrincipal Jwt actor) {
        return upgrades.current(UUID.fromString(actor.getSubject()));
    }
    @PostMapping("/upgrade-request")
    @Operation(summary = "Gửi yêu cầu nâng cấp Pro thủ công, chống gửi trùng khi đang chờ")
    public StudentPlanUpgradeService.Request submit(@AuthenticationPrincipal Jwt actor) {
        return upgrades.submit(UUID.fromString(actor.getSubject()));
    }
}
