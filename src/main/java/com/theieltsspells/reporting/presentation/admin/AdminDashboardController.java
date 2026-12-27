package com.theieltsspells.reporting.presentation.admin;

import com.theieltsspells.reporting.application.AdminDashboardService;
import com.theieltsspells.reporting.application.dto.AdminDashboardResponse;
import com.theieltsspells.reporting.infrastructure.SupabaseEgressClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/dashboard")
@RequiredArgsConstructor
@Tag(name = "Admin - Dashboard")
@SecurityRequirement(name = "bearerAuth")
public class AdminDashboardController {

    private final AdminDashboardService service;
    private final SupabaseEgressClient egress;

    @GetMapping("/egress")
    @PreAuthorize("hasAuthority('admin')")
    @Operation(summary = "Lấy Egress còn lại trong kỳ hiện tại của tổ chức Supabase, tách riêng Cached Egress")
    public ResponseEntity<SupabaseEgressClient.Egress> egress() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(egress.current());
    }

    @GetMapping
    @PreAuthorize("@permissionPolicy.hasAdministrativeScope(authentication, 'course.read') "
            + "and @permissionPolicy.hasAdministrativeScope(authentication, 'enrollment.read')")
    @Operation(summary = "Lấy dữ liệu tổng hợp vận hành cho dashboard quản trị",
            description = "Học viên hoạt động trong 168 giờ trên toàn hệ thống. Bài chờ chấm tính theo lượt nộp Writing/Speaking của khóa được chọn.")
    public AdminDashboardResponse overview(
            @org.springframework.web.bind.annotation.RequestParam(value = "timeRange", defaultValue = "7d") String timeRange,
            @org.springframework.web.bind.annotation.RequestParam(value = "courseId", required = false) java.util.UUID courseId
    ) {
        return service.overview(timeRange, courseId);
    }
}
