package com.theieltsspells.testing.presentation.student;

import com.theieltsspells.testing.application.PracticeBankAccessService;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.AccessStatus;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.RedeemCodeRequest;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/student/practice-access")
@RequiredArgsConstructor
@Tag(name = "Student - Practice bank access")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("isAuthenticated()")
public class PracticeBankAccessController {
    private final PracticeBankAccessService service;

    @GetMapping
    public AccessStatus status(@AuthenticationPrincipal Jwt jwt) {
        return service.status(UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("/redeem")
    public AccessStatus redeem(@Valid @RequestBody RedeemCodeRequest request,
                               @AuthenticationPrincipal Jwt jwt) {
        return service.redeem(request.code(), UUID.fromString(jwt.getSubject()));
    }
}
