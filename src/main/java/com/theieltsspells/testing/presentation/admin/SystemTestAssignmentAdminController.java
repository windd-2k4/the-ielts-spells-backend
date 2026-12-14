package com.theieltsspells.testing.presentation.admin;

import com.theieltsspells.testing.application.SystemTestAssignmentService;
import com.theieltsspells.testing.application.dto.CreateSystemTestAssignmentRequest;
import com.theieltsspells.testing.application.dto.SystemTestAssignmentResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/system-test-assignments")
@PreAuthorize("@permissionPolicy.canManageTestAssignmentsAcrossCourses(authentication)")
public class SystemTestAssignmentAdminController {
    private final SystemTestAssignmentService service;
    private final com.theieltsspells.testing.application.SystemTestReportService reports;
    @GetMapping
    public List<SystemTestAssignmentResponse> list() { return service.list(null, null, false); }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SystemTestAssignmentResponse create(@Valid @RequestBody CreateSystemTestAssignmentRequest request,
                                               @AuthenticationPrincipal Jwt jwt) {
        return service.create(request, UUID.fromString(jwt.getSubject()));
    }
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(@PathVariable UUID id) { service.archive(id); }
    @GetMapping("/{id}/results.xlsx")
    public org.springframework.http.ResponseEntity<byte[]> excel(@PathVariable UUID id) {
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=system-test-" + id + ".xlsx")
                .contentType(org.springframework.http.MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(reports.excel(id));
    }
    @GetMapping("/{id}/results")
    public com.theieltsspells.shared.web.PageResponse<com.theieltsspells.testing.application.SystemTestReportService.StudentResult> results(
            @PathVariable UUID id, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return service.results(id, page, size);
    }
}
