package com.theieltsspells.aimentor.presentation;

import com.theieltsspells.aimentor.application.QuickSpeakingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/student/quick-speaking")
@RequiredArgsConstructor
@Tag(name = "Student - Quick Speaking")
@SecurityRequirement(name = "bearerAuth")
public class QuickSpeakingController {

    private final QuickSpeakingService service;

    @GetMapping("/prompt")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Lấy đề Luyện nói nhanh theo trình độ CEFR")
    public QuickSpeakingService.SpeakingPromptDto getPrompt(
            @RequestParam(defaultValue = "B1") String cefrLevel,
            @RequestParam(required = false) String excludeId
    ) {
        return service.getPrompt(cefrLevel, excludeId);
    }

    @PostMapping("/evaluate")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Chấm điểm bài nói IELTS nhanh qua AI Router phía Backend")
    public ResponseEntity<?> evaluate(
            @RequestBody QuickSpeakingService.QuickSpeakingEvaluateRequest request,
            @AuthenticationPrincipal Jwt jwt,org.springframework.security.core.Authentication authentication
    ) {
        try {
            boolean student=authentication.getAuthorities().stream().anyMatch(a->"student".equals(a.getAuthority()));
            boolean staff=authentication.getAuthorities().stream().anyMatch(a->java.util.Set.of("admin","manager","teacher","admissions").contains(a.getAuthority()));
            return ResponseEntity.ok(service.evaluate(UUID.fromString(jwt.getSubject()), request,student&&!staff));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }
}
