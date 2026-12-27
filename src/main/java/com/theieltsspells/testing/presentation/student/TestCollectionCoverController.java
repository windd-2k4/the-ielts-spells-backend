package com.theieltsspells.testing.presentation.student;

import com.theieltsspells.testing.application.TestCollectionCoverService;
import com.theieltsspells.testing.application.dto.TestCollectionCoverResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/v1/practice-collections")
@RequiredArgsConstructor
@Tag(name = "Practice collections")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("@permissionPolicy.canViewTestBank(authentication) or @permissionPolicy.has(authentication, 'assessment.attempt')")
public class TestCollectionCoverController {
    private final TestCollectionCoverService service;

    @GetMapping
    public List<TestCollectionCoverResponse> list() {
        return service.list();
    }

    @GetMapping("/{collection}/cover")
    public ResponseEntity<InputStreamResource> cover(@PathVariable String collection) {
        var cover = service.open(collection);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePrivate())
                .contentType(cover.mediaType())
                .body(new InputStreamResource(cover.inputStream()));
    }
}
