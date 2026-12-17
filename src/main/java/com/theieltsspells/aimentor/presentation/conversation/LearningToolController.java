package com.theieltsspells.aimentor.presentation.conversation;

import com.theieltsspells.aimentor.application.access.AiCredentialResolver;
import com.theieltsspells.aimentor.application.conversation.LearningContextService;
import com.theieltsspells.aimentor.application.tools.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/student/ai")
@PreAuthorize("hasAuthority('student')")
@RequiredArgsConstructor
@Tag(name="Student - Spellie learning actions")
public class LearningToolController {
    private final LearningToolActionService actions;
    private final LearningToolRegistry registry;
    private final AiCredentialResolver resolver;
    private final LearningContextService contexts;
    @GetMapping("/tutor/tools")
    @Operation(summary="Danh sách công cụ cố định, model có capability và bộ từ thuộc học viên")
    public Map<String,Object> inventory(@AuthenticationPrincipal Jwt jwt,@RequestParam(required=false) UUID conversationId) {
        UUID owner=owner(jwt);var ref=conversationId==null?null:contexts.current(owner,conversationId);
        var options=resolver.tutorOptions(owner,contexts.feature(ref)).options().stream().map(o->Map.of("source",o.source(),"provider",o.provider(),"model",o.model(),"nativeTools",registry.nativeSupported(o.provider(),o.model()))).toList();
        return Map.of("enabled",registry.enabled(),"schemaVersion",1,"tools",registry.inventory(),"models",options,"collections",actions.topics(owner));
    }
    @GetMapping("/generations/{id}/tool-actions")
    public List<LearningAction> generation(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {return actions.list(owner(jwt),id);}
    @GetMapping("/tool-actions/{id}")
    public LearningAction status(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {return actions.get(owner(jwt),id);}
    @PostMapping("/tool-actions/{id}/confirm")
    @PreAuthorize("hasAuthority('student') and @permissionPolicy.has(authentication, 'identity.profile.self.update')")
    @Operation(summary="Xác nhận đúng bản xem trước; thực thi owner service, không gọi LLM")
    public ResponseEntity<LearningAction> confirm(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody LearningAction.Confirm input) {
        var action=actions.confirm(owner(jwt),id,input);return ResponseEntity.status(action.status().equals("EXECUTING")?202:200).body(action);
    }
    public record Cancel(@PositiveOrZero long revision) { }
    @PostMapping("/tool-actions/{id}/cancel")
    @PreAuthorize("hasAuthority('student') and @permissionPolicy.has(authentication, 'identity.profile.self.update')")
    public LearningAction cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Cancel input) {return actions.cancel(owner(jwt),id,input.revision());}
    @PostMapping("/tool-actions/{id}/revise")
    @PreAuthorize("hasAuthority('student') and @permissionPolicy.has(authentication, 'identity.profile.self.update')")
    @Operation(summary="Tạo proposal mới sau chỉnh sửa; xác nhận cũ bị vô hiệu")
    public LearningAction edit(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody LearningAction.Edit input) {return actions.edit(owner(jwt),id,input);}
    private UUID owner(Jwt jwt) {return UUID.fromString(jwt.getSubject());}
}
