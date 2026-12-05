package com.theieltsspells.admissions.presentation;

import com.theieltsspells.admissions.application.LeadApplicationService;
import com.theieltsspells.admissions.application.dto.CreateConsultationRequest;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public/leads")
@RequiredArgsConstructor
public class PublicLeadController {
    private final LeadApplicationService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("permitAll()")
    @Operation(summary = "Gửi yêu cầu tư vấn từ website, không cần đăng nhập")
    public Receipt create(@Valid @RequestBody CreateConsultationRequest request) {
        return new Receipt(service.createConsultation(request));
    }

    public record Receipt(UUID id) {}
}
