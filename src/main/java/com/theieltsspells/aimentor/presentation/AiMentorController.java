package com.theieltsspells.aimentor.presentation;

import com.theieltsspells.aimentor.application.AiMentorApplicationService;
import com.theieltsspells.aimentor.application.dto.AiMentorChatRequest;
import com.theieltsspells.aimentor.application.dto.AiMentorChatResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ai-mentor")
@RequiredArgsConstructor
@Tag(name = "AI Mentor Companion")
@SecurityRequirement(name = "bearerAuth")
public class AiMentorController {

    private final AiMentorApplicationService service;

    @PostMapping("/chat")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Trò chuyện song ngữ cá nhân hóa cùng Spells Mentor AI")
    public AiMentorChatResponse chat(@org.springframework.security.core.annotation.AuthenticationPrincipal org.springframework.security.oauth2.jwt.Jwt jwt,
            org.springframework.security.core.Authentication authentication,
            @org.springframework.web.bind.annotation.RequestHeader(value="X-AI-Request-ID",required=false) java.util.UUID requestId,
            @Valid @RequestBody AiMentorChatRequest request) {
        boolean student=authentication.getAuthorities().stream().anyMatch(a->"student".equals(a.getAuthority()));
        boolean staff=authentication.getAuthorities().stream().anyMatch(a->java.util.Set.of("admin","manager","teacher","admissions").contains(a.getAuthority()));
        return service.chat(java.util.UUID.fromString(jwt.getSubject()),student&&!staff,
                requestId==null?java.util.UUID.randomUUID():requestId,request);
    }
}
