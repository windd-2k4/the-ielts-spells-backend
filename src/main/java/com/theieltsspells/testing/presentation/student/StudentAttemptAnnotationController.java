package com.theieltsspells.testing.presentation.student;

import com.theieltsspells.testing.application.StudentAttemptAnnotationService;
import com.theieltsspells.testing.application.dto.ReadingAnnotationResponse;
import com.theieltsspells.testing.application.dto.SaveReadingAnnotationRequest;
import io.swagger.v3.oas.annotations.Operation;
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
@RequestMapping("/api/v1/student/attempts/{attemptId}/annotations")
@RequiredArgsConstructor
public class StudentAttemptAnnotationController {
    private final StudentAttemptAnnotationService service;
    @GetMapping
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    @Operation(summary = "Đọc toàn bộ đánh dấu của đúng lượt làm bài hiện tại")
    public List<ReadingAnnotationResponse> list(@PathVariable UUID attemptId, @AuthenticationPrincipal Jwt jwt) {
        return service.list(attemptId, UUID.fromString(jwt.getSubject()));
    }
    @PutMapping("/{annotationId}")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    @Operation(summary = "Lưu đánh dấu khi làm bài hoặc xem lại; không thay đổi bài nộp và điểm")
    public ReadingAnnotationResponse save(@PathVariable UUID attemptId, @PathVariable UUID annotationId,
            @Valid @RequestBody SaveReadingAnnotationRequest request, @AuthenticationPrincipal Jwt jwt) {
        return service.save(attemptId, annotationId, request, UUID.fromString(jwt.getSubject()));
    }
    @DeleteMapping("/{annotationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    public void delete(@PathVariable UUID attemptId, @PathVariable UUID annotationId, @AuthenticationPrincipal Jwt jwt) {
        service.delete(attemptId, annotationId, UUID.fromString(jwt.getSubject()));
    }
}
