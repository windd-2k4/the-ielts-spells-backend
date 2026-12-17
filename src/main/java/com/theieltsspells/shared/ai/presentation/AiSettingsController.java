package com.theieltsspells.shared.ai.presentation;

import com.theieltsspells.shared.ai.AiSettingsService;
import com.theieltsspells.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import java.time.Instant;
import org.springframework.http.ResponseEntity;
import com.theieltsspells.shared.web.ApiError;

@RestController
@RequestMapping("/api/v1/admin/settings/ai")
@PreAuthorize("hasAuthority('admin')")
@Validated
public class AiSettingsController {
    private final AiSettingsService service;
    private final com.theieltsspells.shared.ai.AiProviderRouter router;
    private final com.theieltsspells.shared.ai.AiBusinessAccess access;
    public AiSettingsController(AiSettingsService service,com.theieltsspells.shared.ai.AiProviderRouter router,com.theieltsspells.shared.ai.AiBusinessAccess access) { this.service=service;this.router=router;this.access=access; }
    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
            jakarta.validation.ConstraintViolationException.class,
            org.springframework.web.method.annotation.HandlerMethodValidationException.class})
    public ResponseEntity<ApiError> invalidInput(Exception exception) {
        // Parsing exceptions may contain the request body, including a replacement key.
        return ResponseEntity.badRequest().body(new ApiError("VALIDATION_ERROR", "Dữ liệu cấu hình không hợp lệ.", "/api/v1/admin/settings/ai", Instant.now()));
    }
    @GetMapping public AiSettingsService.View get() { return service.get(); }
    @PostMapping("/providers/custom") public AiSettingsService.View createCustom(@Valid @RequestBody AiSettingsService.CustomProvider input,@AuthenticationPrincipal Jwt actor) {
        return service.customProvider(null,input,UUID.fromString(actor.getSubject()));
    }
    @PutMapping("/providers/{provider}/custom") public AiSettingsService.View updateCustom(@PathVariable com.theieltsspells.shared.ai.AiProvider provider,
            @Valid @RequestBody AiSettingsService.CustomProvider input,@AuthenticationPrincipal Jwt actor) {
        return service.customProvider(provider,input,UUID.fromString(actor.getSubject()));
    }
    @PutMapping public AiSettingsService.View save(@Valid @RequestBody AiSettingsService.Update input, @AuthenticationPrincipal Jwt actor) {
        return service.save(input,UUID.fromString(actor.getSubject()));
    }
    @ExceptionHandler(AiSettingsService.ProbeLimitException.class)
    public ResponseEntity<ApiError> limited() {
        return ResponseEntity.status(429).header("Retry-After","60").body(new ApiError("RATE_LIMITED","Tối đa 5 lần kiểm tra hoặc chạy thử mỗi phút. Vui lòng chờ rồi thử lại.","/api/v1/admin/settings/ai",Instant.now()));
    }
    @PutMapping("/providers/{provider}/credential") public AiSettingsService.View credential(
            @PathVariable com.theieltsspells.shared.ai.AiProvider provider,@Valid @RequestBody AiSettingsService.Credential input,@AuthenticationPrincipal Jwt actor) {
        return service.credential(provider,input,UUID.fromString(actor.getSubject()));
    }
    @PostMapping("/providers/{provider}/authenticate") public AiSettingsService.ProbeResult authenticate(
            @PathVariable com.theieltsspells.shared.ai.AiProvider provider,@AuthenticationPrincipal Jwt actor) {
        service.takeProbe(UUID.fromString(actor.getSubject()));return service.authenticate(provider);
    }
    @PostMapping("/test") public AiSettingsService.ProbeResult test(@Valid @RequestBody AiSettingsService.Probe input,@AuthenticationPrincipal Jwt actor) {
        UUID owner=UUID.fromString(actor.getSubject());service.takeProbe(owner);return service.test(input,request->access.systemProbe(owner,input.provider(),input.model(),request));
    }
    public record TrialResult(boolean success,String message,String provider,String model,boolean fallbackUsed,long latencyMs) { }
    @PostMapping("/trial") public TrialResult trial(@Valid @RequestBody AiSettingsService.Trial input,@AuthenticationPrincipal Jwt actor) {
        service.takeProbe(UUID.fromString(actor.getSubject()));
        var draft=service.preview(input);long start=System.nanoTime();
        var p=draft.policy();
        var trialPolicy=new com.theieltsspells.shared.ai.AiOperatingPolicy(p.requestTimeoutSeconds()==null?20:Math.min(20,p.requestTimeoutSeconds()),Math.min(30,p.totalBudgetSeconds()),p.maxRetries(),p.initialBackoffMs(),p.maxBackoffMs(),p.fallbackTransient(),p.fallbackUnavailable(),p.fallbackAuth(),p.fallbackInvalidResponse());
        draft=new AiSettingsService.Runtime(draft.revision(),draft.keys(),draft.enabled(),draft.tasks(),draft.taskEnabled(),trialPolicy,draft.endpoints());
        // Synthetic text only. Does not claim to verify media support or a student's rubric.
        try {
            var result=access.systemPreview(UUID.fromString(actor.getSubject()),input.task(),new com.theieltsspells.shared.ai.AiGenerationRequest("Return a brief JSON object.","Return {\"ok\":true}. This is synthetic configuration test data.",128,0.1,"application/json",true,java.time.Duration.ofSeconds(20)),value->{
                var parsed=new com.fasterxml.jackson.databind.ObjectMapper().readTree(value.content());
                if(parsed==null || !parsed.isContainerNode()) throw new IllegalArgumentException("Expected JSON object or array");
                return value;
            },draft);
            var primary=draft.tasks().get(input.task()).getFirst();
            return new TrialResult(true,"Chạy thử văn bản thành công.",result.provider().name(),result.model(),
                    !primary.provider().equals(result.provider()) || !primary.model().equals(result.model()),(System.nanoTime()-start)/1_000_000);
        } catch(com.theieltsspells.shared.ai.AiRoutingException e) {
            return new TrialResult(false,"Chạy thử không thành công. Kiểm tra model, API key, hạn mức và chính sách dự phòng.",null,null,false,(System.nanoTime()-start)/1_000_000);
        }
    }
    @GetMapping("/history/actors") public java.util.List<java.util.Map<String,Object>> actors() {return service.actors();}
    @GetMapping("/history") public PageResponse<AiSettingsService.History> history(@RequestParam(defaultValue="0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size,
            @RequestParam(required=false) @Size(max=200) String query,
            @RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to,
            @RequestParam(required=false) UUID actor,@RequestParam(required=false) @Pattern(regexp="PROVIDER|TASK|POLICY") String type,
            @RequestParam(required=false) @Pattern(regexp="CREATE|UPDATE|ENABLE|DISABLE|KEY_CHANGED") String action) {
        return service.history(page,size,new com.theieltsspells.shared.ai.infrastructure.AiSettingsRepository.HistoryFilter(query,from,to,actor,type,action));
    }
}
