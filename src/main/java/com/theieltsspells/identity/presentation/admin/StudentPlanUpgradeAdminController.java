package com.theieltsspells.identity.presentation.admin;

import com.theieltsspells.identity.application.StudentPlanUpgradeService;
import com.theieltsspells.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/student-plan-upgrade-requests")
@PreAuthorize("hasAuthority('admin')")
public class StudentPlanUpgradeAdminController {
    private final StudentPlanUpgradeService service;
    @GetMapping
    @Operation(summary = "Danh sách yêu cầu nâng cấp Pro đang chờ Admin xử lý")
    public PageResponse<StudentPlanUpgradeService.Request> pending(@RequestParam(defaultValue = "0") int page,
                                                                  @RequestParam(defaultValue = "10") int size) {
        return service.pending(page, size);
    }
    @PostMapping("/{id}/reject")
    @Operation(summary = "Từ chối yêu cầu nâng cấp Pro, không thay đổi gói hiện tại")
    public StudentPlanUpgradeService.Request reject(@PathVariable UUID id, @AuthenticationPrincipal Jwt actor) {
        return service.reject(id, UUID.fromString(actor.getSubject()));
    }
}
