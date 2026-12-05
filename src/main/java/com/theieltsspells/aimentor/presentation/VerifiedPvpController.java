package com.theieltsspells.aimentor.presentation;

import com.theieltsspells.aimentor.application.VerifiedPvpService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/student/pvp/matches")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class VerifiedPvpController {
    private final VerifiedPvpService service;
    public record Join(@NotBlank @Pattern(regexp="EASY|MEDIUM|HARD") String difficulty, UUID challengeId) {}
    public record Answer(@Min(0) int index, @NotBlank @Size(max=2000) String option) {}
    private UUID user(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    @PostMapping public Map<String,Object> join(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Join body) {
        return service.join(user(jwt), body.difficulty(), body.challengeId());
    }
    @GetMapping("/{id}") public Map<String,Object> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.get(user(jwt), id);
    }
    @PostMapping("/{id}/answers") public Map<String,Object> answer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Answer body) {
        return service.answer(user(jwt), id, body.index(), body.option());
    }
    @DeleteMapping("/{id}") public Map<String,Object> leave(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestParam(defaultValue="false") boolean cancelWaiting) {
        return cancelWaiting ? service.cancelWaiting(user(jwt), id) : service.leave(user(jwt), id);
    }
    @PostMapping("/{id}/hint") public Map<String,Object> hint(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.hint(user(jwt), id);
    }
}
