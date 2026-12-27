package com.theieltsspells.testing.presentation.admin;

import com.theieltsspells.shared.web.PageResponse;
import com.theieltsspells.testing.application.PracticeBankAccessService;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CodeCounts;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CodeDetail;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CodeSummary;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CreateCodeRequest;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CreatedCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/test-bank/access-codes")
@RequiredArgsConstructor
@Tag(name = "Admin - Practice bank access codes")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAuthority('admin')")
public class PracticeBankAccessAdminController {
    private final PracticeBankAccessService service;

    @GetMapping("/counts")
    @Operation(summary = "Tổng số mã mở ngân hàng đề và số mã còn hạn, còn chỗ")
    public CodeCounts counts() {
        return service.counts();
    }

    @GetMapping
    public PageResponse<CodeSummary> list(@RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size) {
        return service.list(page, size);
    }

    @PostMapping
    public ResponseEntity<CreatedCode> create(@Valid @RequestBody CreateCodeRequest request,
                                              @AuthenticationPrincipal Jwt jwt) {
        CreatedCode result = service.create(request, UUID.fromString(jwt.getSubject()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/api/v1/admin/test-bank/access-codes/" + result.details().id()))
                .body(result);
    }

    @GetMapping("/{id}")
    public CodeDetail detail(@PathVariable UUID id) {
        return service.detail(id);
    }

    @DeleteMapping("/{id}/users/{userId}")
    public ResponseEntity<Void> revoke(@PathVariable UUID id, @PathVariable UUID userId) {
        service.revoke(id, userId);
        return ResponseEntity.noContent().build();
    }
}
