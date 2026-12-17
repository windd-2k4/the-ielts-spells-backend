package com.theieltsspells.adaptivelearning.presentation;

import com.theieltsspells.adaptivelearning.application.AdaptiveLearningApplicationService;
import com.theieltsspells.adaptivelearning.application.AdaptiveJourneyService;
import com.theieltsspells.adaptivelearning.application.AdaptiveStudioService;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveJourneyDtos;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos;
import com.theieltsspells.shared.web.PageResponse;
import com.theieltsspells.testing.AdaptiveReadingPractice;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveRecommendationResponse;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveLearnerProfileResponse;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveStartResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.validation.annotation.Validated;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/student/adaptive-learning")
@RequiredArgsConstructor
@Tag(name = "Student - Adaptive Learning")
@SecurityRequirement(name = "bearerAuth")
@Validated
public class StudentAdaptiveLearningController {
    private final AdaptiveLearningApplicationService service;
    private final AdaptiveJourneyService journey;
    private final AdaptiveStudioService studio;

    @org.springframework.web.bind.annotation.ExceptionHandler({jakarta.validation.ConstraintViolationException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class})
    public ResponseEntity<com.theieltsspells.shared.web.ApiError> invalidJourneyRequest(jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.badRequest().body(new com.theieltsspells.shared.web.ApiError("VALIDATION_ERROR",
                "Bộ lọc hoặc định dạng yêu cầu chưa hợp lệ. Vui lòng kiểm tra và thử lại.", request.getRequestURI(), java.time.Instant.now()));
    }

    @PostMapping("/journey/refresh")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    public AdaptiveJourneyDtos.Journey journey(@AuthenticationPrincipal Jwt jwt) { return journey.refresh(UUID.fromString(jwt.getSubject())); }

    @GetMapping("/mistakes")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    public PageResponse<AdaptiveJourneyDtos.MistakeGroup> groups(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "COMPONENT") @Pattern(regexp = "COMPONENT|QUESTION_TYPE|ATTEMPT|RECENT|SKILL") String groupBy,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return journey.groups(UUID.fromString(jwt.getSubject()), groupBy, page, size);
    }

    @GetMapping("/mistakes/items")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    public PageResponse<AdaptiveJourneyDtos.Mistake> mistakes(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "COMPONENT") @Pattern(regexp = "COMPONENT|QUESTION_TYPE|ATTEMPT|RECENT|SKILL") String groupBy,
            @RequestParam @Size(max = 180) String key, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return journey.mistakes(UUID.fromString(jwt.getSubject()), groupBy, key, page, size);
    }

    @GetMapping("/mistakes/review")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    public AdaptiveReadingPractice.QuestionReview review(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID attemptId,
            @RequestParam @Size(max = 500) String questionKey) { return journey.review(UUID.fromString(jwt.getSubject()), attemptId, questionKey); }

    @GetMapping("/decisions")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    public PageResponse<AdaptiveStudioDtos.Decision> decisions(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return studio.decisions(UUID.fromString(jwt.getSubject()), null, page, size);
    }

    @GetMapping("/profile")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    @Operation(summary = "Xem năng lực, lỗi sai Reading và lịch sử đề xuất của chính học viên")
    public AdaptiveLearnerProfileResponse profile(@AuthenticationPrincipal Jwt jwt) {
        return service.learnerProfile(UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("/refresh")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    @Operation(summary = "Đồng bộ đánh giá từ các bài Reading đã chấm và được công bố")
    public AdaptiveLearnerProfileResponse refresh(@AuthenticationPrincipal Jwt jwt) {
        return service.synchronize(UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("/recommendations/{recommendationId}/start")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    @Operation(summary = "Chọn đề phù hợp, bắt đầu hoặc tiếp tục bài luyện và gắn với đề xuất")
    public AdaptiveStartResponse start(@PathVariable UUID recommendationId, @AuthenticationPrincipal Jwt jwt) {
        return service.startRecommendation(recommendationId, UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/recommendation-status")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    public com.theieltsspells.adaptivelearning.application.AdaptiveRecommendationEngine.Selection selection(@AuthenticationPrincipal Jwt jwt) {
        return service.selection(UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/recommendation")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.read')")
    @Operation(summary = "Lấy hoạt động học tập thích ứng đang được ưu tiên")
    public ResponseEntity<AdaptiveRecommendationResponse> recommendation(@AuthenticationPrincipal Jwt jwt) {
        return service.currentRecommendation(UUID.fromString(jwt.getSubject()))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/recommendations/{recommendationId}/accept")
    @PreAuthorize("@permissionPolicy.has(authentication, 'identity.profile.self.update')")
    @Operation(summary = "Ghi nhận học viên bắt đầu hoạt động được đề xuất")
    public ResponseEntity<Void> accept(
            @PathVariable UUID recommendationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        service.acceptRecommendation(recommendationId, UUID.fromString(jwt.getSubject()));
        return ResponseEntity.noContent().build();
    }
}

