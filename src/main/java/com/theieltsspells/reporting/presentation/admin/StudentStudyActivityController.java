package com.theieltsspells.reporting.presentation.admin;

import com.theieltsspells.reporting.application.StudentStudyActivityService;
import com.theieltsspells.reporting.application.dto.StudentStudyActivityResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/students/{studentId}/study-activity")
@RequiredArgsConstructor
@Tag(name = "Admin - Student study activity")
@SecurityRequirement(name = "bearerAuth")
public class StudentStudyActivityController {
    private final StudentStudyActivityService service;

    @GetMapping
    @PreAuthorize("@permissionPolicy.has(authentication, 'student.profile.read')")
    @Operation(summary = "Xem ngày có hoạt động học và sổ từ vựng phân trang của học viên")
    public StudentStudyActivityResponse get(@PathVariable UUID studentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Trang phải từ 0 và kích thước trang từ 1 đến 50.");
        }
        return service.get(studentId, page, size);
    }
}
