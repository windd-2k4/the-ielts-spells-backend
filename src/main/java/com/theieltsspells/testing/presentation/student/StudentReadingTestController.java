package com.theieltsspells.testing.presentation.student;

import com.theieltsspells.testing.application.StudentReadingDeliveryService;
import com.theieltsspells.testing.application.TestAttemptQuestionReviewService;
import com.theieltsspells.testing.application.dto.ReadingAttemptResultResponse;
import com.theieltsspells.testing.application.dto.ReadingAnnotationResponse;
import com.theieltsspells.testing.application.dto.SaveReadingAnnotationRequest;
import com.theieltsspells.testing.application.dto.SaveReadingResponsesRequest;
import com.theieltsspells.testing.application.dto.SaveTestAttemptQuestionReviewRequest;
import com.theieltsspells.testing.application.dto.StudentReadingAssignmentResponse;
import com.theieltsspells.testing.application.dto.StudentReadingAttemptResponse;
import com.theieltsspells.testing.application.dto.StudentReadingCatalogItemResponse;
import com.theieltsspells.testing.application.dto.TestAttemptQuestionReviewResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping({"/api/v1/student/reading", "/api/v1/student/listening"})
@RequiredArgsConstructor
@Tag(name = "Student - Reading tests")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("isAuthenticated()")
public class StudentReadingTestController {

    private final StudentReadingDeliveryService service;
    private final TestAttemptQuestionReviewService questionReviews;

    @GetMapping("/assignments")
    public List<StudentReadingAssignmentResponse> assignments(@AuthenticationPrincipal Jwt jwt,
                                                              HttpServletRequest request) {
        String skill = request.getRequestURI().contains("/listening/") ? "LISTENING" : "READING";
        return service.listAssignments(studentId(jwt), skill);
    }

    @GetMapping("/catalog")
    public List<StudentReadingCatalogItemResponse> catalog(@AuthenticationPrincipal Jwt jwt) {
        return service.listPublishedTests(studentId(jwt));
    }

    @PostMapping("/catalog/{testVersionId}/attempts")
    public StudentReadingAttemptResponse startOrResumeSelfPractice(@PathVariable UUID testVersionId,
                                                                  @RequestParam(defaultValue = "false") boolean restart,
                                                                  @RequestParam(required = false) Integer durationMinutes,
                                                                  @AuthenticationPrincipal Jwt jwt) {
        return service.startOrResumeSelfPractice(testVersionId, studentId(jwt), restart, durationMinutes);
    }

    @PostMapping("/assignments/{assignmentId}/attempts")
    public StudentReadingAttemptResponse startOrResume(@PathVariable UUID assignmentId,
                                                       @AuthenticationPrincipal Jwt jwt) {
        return service.startOrResume(assignmentId, studentId(jwt));
    }

    @GetMapping("/attempts/{attemptId}")
    public StudentReadingAttemptResponse attempt(@PathVariable UUID attemptId, @AuthenticationPrincipal Jwt jwt) {
        return service.getAttempt(attemptId, studentId(jwt));
    }

    @PostMapping("/attempts/{attemptId}/resume")
    public StudentReadingAttemptResponse resume(@PathVariable UUID attemptId,
                                                @RequestParam(required = false) String mode,
                                                @AuthenticationPrincipal Jwt jwt) {
        return service.resumeAttempt(attemptId, studentId(jwt), mode);
    }

    @PostMapping("/attempts/{attemptId}/listening-timing")
    public StudentReadingAttemptResponse listeningTiming(@PathVariable UUID attemptId,
                                                         @RequestParam int audioSeconds,
                                                         @RequestParam int reviewSeconds,
                                                         @AuthenticationPrincipal Jwt jwt) {
        return service.configureListeningTiming(attemptId, studentId(jwt), audioSeconds, reviewSeconds);
    }

    @PostMapping("/attempts/{attemptId}/listening-audio-finished")
    public StudentReadingAttemptResponse listeningAudioFinished(@PathVariable UUID attemptId,
                                                                @AuthenticationPrincipal Jwt jwt) {
        return service.finishListeningAudio(attemptId, studentId(jwt));
    }

    @PostMapping("/attempts/{attemptId}/pause")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pause(@PathVariable UUID attemptId, @AuthenticationPrincipal Jwt jwt) {
        service.pauseAttempt(attemptId, studentId(jwt));
    }

    @PutMapping("/attempts/{attemptId}/responses")
    public StudentReadingAttemptResponse saveResponses(@PathVariable UUID attemptId,
                                                       @Valid @RequestBody SaveReadingResponsesRequest request,
                                                       @AuthenticationPrincipal Jwt jwt) {
        return service.saveResponses(attemptId, request, studentId(jwt));
    }

    @PutMapping("/attempts/{attemptId}/annotations/{annotationId}")
    public ReadingAnnotationResponse saveAnnotation(@PathVariable UUID attemptId,
                                                     @PathVariable UUID annotationId,
                                                     @Valid @RequestBody SaveReadingAnnotationRequest request,
                                                     @AuthenticationPrincipal Jwt jwt) {
        return service.saveAnnotation(attemptId, annotationId, request, studentId(jwt));
    }

    @DeleteMapping("/attempts/{attemptId}/annotations/{annotationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAnnotation(@PathVariable UUID attemptId,
                                 @PathVariable UUID annotationId,
                                 @AuthenticationPrincipal Jwt jwt) {
        service.deleteAnnotation(attemptId, annotationId, studentId(jwt));
    }

    @PostMapping("/attempts/{attemptId}/submit")
    public ReadingAttemptResultResponse submit(@PathVariable UUID attemptId, @AuthenticationPrincipal Jwt jwt) {
        return service.submit(attemptId, studentId(jwt));
    }

    @GetMapping("/attempts/{attemptId}/result")
    @PreAuthorize("isAuthenticated()")
    public ReadingAttemptResultResponse result(@PathVariable UUID attemptId, @AuthenticationPrincipal Jwt jwt) {
        return service.getResult(attemptId, studentId(jwt));
    }

    @GetMapping("/attempts/{attemptId}/reviews")
    public List<TestAttemptQuestionReviewResponse> reviews(@PathVariable UUID attemptId,
                                                            @AuthenticationPrincipal Jwt jwt) {
        return questionReviews.listForStudent(attemptId, studentId(jwt));
    }

    @PutMapping("/attempts/{attemptId}/reviews/{questionKey}")
    public TestAttemptQuestionReviewResponse saveReview(@PathVariable UUID attemptId,
                                                         @PathVariable String questionKey,
                                                         @Valid @RequestBody SaveTestAttemptQuestionReviewRequest request,
                                                         @AuthenticationPrincipal Jwt jwt) {
        return questionReviews.save(attemptId, questionKey, request, studentId(jwt));
    }

    @DeleteMapping("/attempts/{attemptId}/reviews/{questionKey}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteReview(@PathVariable UUID attemptId,
                             @PathVariable String questionKey,
                             @AuthenticationPrincipal Jwt jwt) {
        questionReviews.delete(attemptId, questionKey, studentId(jwt));
    }

    private UUID studentId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
