package com.theieltsspells.aimentor.presentation.conversation;

import com.theieltsspells.aimentor.application.access.AiCredentialResolver;
import com.theieltsspells.aimentor.application.conversation.*;
import com.theieltsspells.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.conversation.ConversationTypes.*;

@RestController
@RequestMapping("/api/v1/student/ai")
@PreAuthorize("hasAuthority('student')")
@RequiredArgsConstructor
@Validated
@Tag(name="Student - Spellie Tutor conversations")
public class ConversationController {
    private final ConversationService service;
    private final ConversationGenerationService generations;
    private final AiCredentialResolver resolver;
    private final LearningContextService contexts;
    @GetMapping("/tutor/contexts") public java.util.List<com.theieltsspells.shared.application.TutorLearningContext.Option> contexts(@AuthenticationPrincipal Jwt jwt) {return contexts.options(owner(jwt));}
    @PostMapping("/tutor/contexts/items") public java.util.List<com.theieltsspells.shared.application.TutorLearningContext.Option> items(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody com.theieltsspells.shared.application.TutorLearningContext.Ref ref) {return contexts.items(owner(jwt),ref);}
    @PostMapping("/tutor/contexts/resolve") public com.theieltsspells.shared.application.TutorLearningContext.Context resolve(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody com.theieltsspells.shared.application.TutorLearningContext.Ref ref) {return contexts.resolve(owner(jwt),ref);}
    @PutMapping("/conversations/{id}/context") @org.springframework.transaction.annotation.Transactional
    public com.theieltsspells.shared.application.TutorLearningContext.Context context(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody com.theieltsspells.shared.application.TutorLearningContext.Ref ref) {return contexts.change(owner(jwt),id,ref);}
    private final java.util.concurrent.ConcurrentMap<UUID,java.util.concurrent.atomic.AtomicInteger> streams=new java.util.concurrent.ConcurrentHashMap<>();
    @GetMapping("/tutor/options") public AiCredentialResolver.TutorOptions options(@AuthenticationPrincipal Jwt jwt,@RequestParam(required=false) UUID conversationId) {
        UUID actor=owner(jwt);return resolver.tutorOptions(actor,contexts.feature(conversationId==null?null:contexts.current(actor,conversationId)));
    }
    @GetMapping("/conversations") public PageResponse<Conversation> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue="") @Size(max=120) String query,@RequestParam(defaultValue="false") boolean archived,
            @RequestParam(defaultValue="0") @Min(0) @Max(100000) int page,@RequestParam(defaultValue="30") @Min(1) @Max(100) int size) {
        return service.list(owner(jwt),query,archived,page,size);
    }
    @PostMapping("/conversations") @ResponseStatus(HttpStatus.CREATED)
    public Conversation create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Create input) {return service.create(owner(jwt),input.title());}
    @PatchMapping("/conversations/{id}") public Conversation change(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Update input) {return service.change(owner(jwt),id,input);}
    @DeleteMapping("/conversations/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {service.delete(owner(jwt),id);}
    @GetMapping("/conversations/{id}") public History history(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,
            @RequestParam(defaultValue="9223372036854775807") @Min(1) long before) {return service.history(owner(jwt),id,before);}
    @PostMapping("/conversations/{id}/messages") @ResponseStatus(HttpStatus.ACCEPTED)
    public Generation send(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Send input) {return generations.send(owner(jwt),id,input);}
    @PostMapping("/generations/{id}/regenerate") @ResponseStatus(HttpStatus.ACCEPTED)
    public Generation regenerate(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Regenerate input) {return generations.regenerate(owner(jwt),id,input);}
    @GetMapping("/generations/{id}") public Generation get(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {return service.get(owner(jwt),id);}
    @PostMapping("/generations/{id}/cancel") public Generation cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {return generations.cancel(owner(jwt),id);}
    @PutMapping("/messages/{id}/feedback") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void feedback(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Feedback input) {service.feedback(owner(jwt),id,input);}
    @GetMapping(value="/generations/{id}/events",produces="text/event-stream")
    public SseEmitter events(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestParam(defaultValue="0") @Min(0) long after) {
        UUID actor=owner(jwt);service.requireReplay(actor,id);
        var count=streams.computeIfAbsent(actor,k->new java.util.concurrent.atomic.AtomicInteger());
        if(count.incrementAndGet()>4) {count.decrementAndGet();throw new com.theieltsspells.aimentor.application.access.AiAccessException(HttpStatus.TOO_MANY_REQUESTS,"SYSTEM_QUOTA_EXCEEDED","Đang mở quá nhiều kết nối phản hồi. Hãy đóng tab không dùng.");}
        var emitter=new SseEmitter(70000L);var open=new java.util.concurrent.atomic.AtomicBoolean(true);
        Runnable release=()->{if(open.compareAndSet(true,false))count.decrementAndGet();};
        emitter.onCompletion(release);emitter.onTimeout(release);emitter.onError(e->release.run());
        Thread.ofVirtual().name("spellie-events-"+id).start(()->{
            long cursor=after;long deadline=System.nanoTime()+java.time.Duration.ofSeconds(65).toNanos();
            try {
                while(open.get()&&System.nanoTime()<deadline) {
                    var g=service.progress(actor,id);var events=service.events(actor,id,cursor);
                    for(var event:events) {emitter.send(SseEmitter.event().id(Long.toString(event.sequence())).name(event.type()).data(event.data()));cursor=event.sequence();}
                    if(g.status().terminal()&&cursor>=g.eventSequence())break;
                    if(events.isEmpty())Thread.sleep(150);
                }
                emitter.complete();
            } catch(Exception disconnected) {emitter.complete();}
            finally {release.run();}
        });
        return emitter;
    }
    private UUID owner(Jwt jwt) {return UUID.fromString(jwt.getSubject());}
}
