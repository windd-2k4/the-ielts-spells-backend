package com.theieltsspells.testing.presentation.admin;

import com.theieltsspells.shared.persistence.enums.SkillType;
import com.theieltsspells.shared.security.PermissionPolicy;
import com.theieltsspells.shared.web.PageResponse;
import com.theieltsspells.testing.application.TestBankApplicationService;
import com.theieltsspells.testing.application.TestCollectionCoverService;
import com.theieltsspells.testing.application.dto.TestCollectionCoverResponse;
import com.theieltsspells.testing.application.dto.CreateTestCollectionRequest;
import com.theieltsspells.testing.application.dto.MoveTestsToCollectionRequest;
import com.theieltsspells.testing.application.dto.TestBankRequest;
import com.theieltsspells.testing.application.dto.TestBankResponse;
import com.theieltsspells.testing.application.dto.TestBankSummaryResponse;
import com.theieltsspells.testing.application.dto.TestCollectionRequest;
import com.theieltsspells.testing.application.dto.TestRevisionRequest;
import com.theieltsspells.testing.application.dto.TestStatusRequest;
import com.theieltsspells.testing.application.dto.TestValidationResponse;
import com.theieltsspells.testing.application.dto.TestVersionResponse;
import com.theieltsspells.testing.application.AiTestParserService;
import com.theieltsspells.testing.application.dto.AiTestParseRequest;
import com.theieltsspells.testing.application.dto.AiTestParseResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/test-bank")
@RequiredArgsConstructor
@Tag(name = "Admin - Test bank")
@SecurityRequirement(name = "bearerAuth")
public class TestBankAdminController {
    private final TestBankApplicationService service;
    private final TestCollectionCoverService collectionCovers;
    private final AiTestParserService aiParserService;
    private final PermissionPolicy permissionPolicy;

    @GetMapping
    @PreAuthorize("@permissionPolicy.canViewTestBank(authentication)")
    public PageResponse<TestBankSummaryResponse> list(@RequestParam(required = false) String query,
            @RequestParam(required = false) SkillType skill,
            @RequestParam(required = false) String status, @RequestParam(required = false) String testType,
            @RequestParam(required = false) String format, @RequestParam(required = false) String collection,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "24") int size) { return service.list(query, skill, status, testType, format, collection, page, size); }
    @GetMapping("/{id}")
    @PreAuthorize("@permissionPolicy.canViewTestBank(authentication)")
    public TestBankResponse get(@PathVariable UUID id) { return service.get(id); }
    @PatchMapping("/{id}/collection")
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.publish')")
    public TestBankResponse setCollection(@PathVariable UUID id, @Valid @RequestBody TestCollectionRequest request) {
        return service.setCollection(id, request.collection());
    }
    @PutMapping(value = "/collections/{collection}/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.publish')")
    public TestCollectionCoverResponse uploadCollectionCover(@PathVariable String collection,
            @RequestParam("file") MultipartFile file) {
        return collectionCovers.upload(collection, file);
    }
    @PostMapping("/collections")
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.publish')")
    public ResponseEntity<TestCollectionCoverResponse> createCollection(@Valid @RequestBody CreateTestCollectionRequest request) {
        var result = collectionCovers.create(request.name());
        return ResponseEntity.created(URI.create("/api/v1/practice-collections/" + result.collection())).body(result);
    }
    @PatchMapping("/collections/{collection}/tests")
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.publish')")
    public java.util.Map<String, Integer> moveTestsToCollection(@PathVariable String collection,
            @Valid @RequestBody MoveTestsToCollectionRequest request) {
        return java.util.Map.of("updated", service.moveTestsToCollection(collection, request.testIds()));
    }
    @PostMapping
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.draft.create')")
    public ResponseEntity<TestBankResponse> create(@Valid @RequestBody TestBankRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        var result = service.create(request, UUID.fromString(jwt.getSubject()));
        return ResponseEntity.created(URI.create("/api/v1/admin/test-bank/" + result.id())).body(result);
    }
    @PostMapping("/ai-parse")
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.draft.create')")
    public AiTestParseResponse aiParse(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody AiTestParseRequest request) {
        return aiParserService.parse(UUID.fromString(jwt.getSubject()),request);
    }
    @PutMapping("/{id}")
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.draft.update_own')")
    public TestBankResponse update(@PathVariable UUID id, @Valid @RequestBody TestBankRequest request,
            @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        return service.update(id, request, UUID.fromString(jwt.getSubject()), isModerator(authentication));
    }
    @GetMapping("/{id}/validation")
    @PreAuthorize("@permissionPolicy.canViewTestBank(authentication)")
    public TestValidationResponse validate(@PathVariable UUID id) {
        return service.validateDraft(id);
    }
    @GetMapping("/{id}/versions")
    @PreAuthorize("@permissionPolicy.canViewTestBank(authentication)")
    public java.util.List<TestVersionResponse> versions(@PathVariable UUID id) {
        return service.listVersions(id);
    }
    @PostMapping("/{id}/revisions")
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.draft.update_own')")
    public TestBankResponse createRevision(@PathVariable UUID id,
            @Valid @RequestBody TestRevisionRequest request, @AuthenticationPrincipal Jwt jwt,
            Authentication authentication) {
        return service.createRevision(id, request.draftRevision(), UUID.fromString(jwt.getSubject()), isModerator(authentication));
    }
    @PatchMapping("/{id}/status")
    @PreAuthorize("@permissionPolicy.canChangeTestStatus(authentication, #request.status())")
    public TestBankResponse status(@PathVariable UUID id, @Valid @RequestBody TestStatusRequest request,
            @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        return service.changeStatus(id, request.status(), request.draftRevision(), UUID.fromString(jwt.getSubject()), isModerator(authentication));
    }
    @DeleteMapping("/{id}")
    @PreAuthorize("@permissionPolicy.has(authentication, 'test.draft.update_own')")
    public ResponseEntity<Void> archive(@PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        service.archive(id, UUID.fromString(jwt.getSubject()), isModerator(authentication));
        return ResponseEntity.noContent().build();
    }

    private boolean isModerator(Authentication authentication) {
        return permissionPolicy.isTestModerator(authentication);
    }
}
