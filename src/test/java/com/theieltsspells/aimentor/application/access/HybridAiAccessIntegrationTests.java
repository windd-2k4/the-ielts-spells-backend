package com.theieltsspells.aimentor.application.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.theieltsspells.shared.ai.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes=com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(properties={"spring.config.import=","AI_PERSONAL_REQUIRE_HTTPS=false","app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false",
        "app.ai.retry.max-retries-per-model=0","AI_PERSONAL_ACTIVE_KEY_ID=test","AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@AutoConfigureMockMvc
@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class HybridAiAccessIntegrationTests {
    static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:16-alpine");
    static HttpServer server;
    static final List<String> calls=new CopyOnWriteArrayList<>();
    static final java.util.concurrent.atomic.AtomicBoolean failSystem=new java.util.concurrent.atomic.AtomicBoolean(false);
    static final java.util.concurrent.atomic.AtomicReference<String> inferenceText=new java.util.concurrent.atomic.AtomicReference<>("OK");
    static final java.util.Queue<Integer> inferenceStatuses=new java.util.concurrent.ConcurrentLinkedQueue<>();
    record ProviderGate(java.util.concurrent.CountDownLatch entered,java.util.concurrent.CountDownLatch release) { }
    static final java.util.concurrent.atomic.AtomicReference<ProviderGate> providerGate=new java.util.concurrent.atomic.AtomicReference<>();
    static final String BASE="/api/v1/student/ai", ADMIN="/api/v1/admin/settings/ai/access";
    static final String GOOD="fake-personal-good-canary",BAD="fake-personal-invalid-canary";
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) throws Exception {
        DB.start();server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",e->{
            String key=Objects.toString(e.getRequestHeaders().getFirst("Authorization"),Objects.toString(e.getRequestHeaders().getFirst("x-goog-api-key"),""));
            calls.add(key);e.getRequestBody().readAllBytes();
            var gate=providerGate.get();if(gate!=null) {
                gate.entered().countDown();
                try {if(!gate.release().await(10,java.util.concurrent.TimeUnit.SECONDS))throw new java.io.IOException("Local test gate timed out");}
                catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new java.io.IOException("Local test interrupted");}
            }
            int status=key.contains("invalid")?401:key.contains("limited")?429:200;
            if(failSystem.get()&&key.contains("fake-system-canary")) status=503;
            Integer queued=inferenceStatuses.poll();if(queued!=null)status=queued;
            String generated=new ObjectMapper().writeValueAsString(inferenceText.get());
            String text=e.getRequestURI().getPath().contains("generateContent")
                    ?"{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"+generated+"}]}}]}"
                    :"{\"choices\":[{\"message\":{\"content\":"+generated+"}}],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":2}}";
            if(status==429) e.getResponseHeaders().set("Retry-After","3600");
            byte[] bytes=text.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json");
            e.sendResponseHeaders(status,bytes.length);e.getResponseBody().write(bytes);e.close();
        });server.start();
        r.add("spring.datasource.url",DB::getJdbcUrl);r.add("spring.datasource.username",DB::getUsername);r.add("spring.datasource.password",DB::getPassword);
        for(String p:List.of("gemini","nvidia","openai","anthropic","openrouter")) {
            r.add("app.ai."+p+".base-url",()->"http://127.0.0.1:"+server.getAddress().getPort());
            r.add("app.ai."+p+".api-key",()->"fake-system-canary");
        }
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired AiConnectionsService connections;
    @Autowired AiCredentialResolver resolver;
    @Autowired AiAccessAdminService adminService;
    @Autowired AiUsageService usage;
    @Autowired AiProviderRouter router;
    UUID a,b,admin;
    org.springframework.test.web.servlet.request.RequestPostProcessor actor(UUID id,String role) {
        return jwt().jwt(j->j.subject(id.toString())).authorities(new SimpleGrantedAuthority(role));
    }
    @BeforeEach void setup() {
        jdbc.update("delete from ai_operating_policy");
        jdbc.update("delete from ai_usage_attempts");jdbc.update("delete from ai_usage_requests");jdbc.update("delete from ai_user_preferences");
        jdbc.update("delete from ai_personal_connections");jdbc.update("delete from ai_access_audit");
        jdbc.update("update ai_access_configuration set enabled=true,daily_requests=50,daily_tokens=100000,concurrent_requests=2,official_reserved_requests=0,official_reserved_tokens=0,revision=0");
        jdbc.update("update ai_feature_access_policies set daily_requests=20,enabled=true,revision=0");
        jdbc.update("update ai_feature_access_policies set policy='PERSONAL_ONLY' where feature='CONNECTION_TEST'");
        jdbc.update("update ai_feature_access_policies set policy='SYSTEM_PREFERRED' where feature in ('TUTOR','MISTAKE_EXPLANATION')");
        a=student();b=student();admin=student();calls.clear();failSystem.set(false);inferenceText.set("OK");inferenceStatuses.clear();providerGate.set(null);
        jdbc.update("update ai_access_provider_approvals set enabled=true,minimum_age=18,models='[\"qa-model\"]'::jsonb,terms_url='https://example.invalid/terms',data_policy='Synthetic QA only',reviewed_at=now(),revision=0");
    }
    UUID student() {
        UUID id=UUID.randomUUID();jdbc.update("insert into auth.users(id) values (?)",id);
        jdbc.update("insert into profiles(id,full_name) values (?,?)",id,"Synthetic AI QA");
        jdbc.update("insert into student_profiles(user_id,student_code,date_of_birth) values (?,?,'1995-01-01')",id,"AI-"+id);
        return id;
    }
    Connection save(UUID owner,String key) {return connections.save(owner,AiProvider.OPENAI,new SaveConnection(key,0));}
    String input() {return "{\"clientRequestId\":\""+UUID.randomUUID()+"\",\"model\":\"qa-model\",\"consentVersion\":\"personal-ai-v1\"}";}
    @Test void ownerOnlyMetadataAndEncryptedStorage() throws Exception {
        var c=save(a,GOOD);
        mvc.perform(get(BASE+"/connections").with(actor(a,"student"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.connections[0].maskedKey").value("••••nary"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(GOOD))));
        mvc.perform(get(BASE+"/connections").with(actor(b,"student"))).andExpect(jsonPath("$.connections").isEmpty());
        assertThat(jdbc.queryForObject("select ciphertext from ai_personal_connections where id=?",String.class,c.id())).doesNotContain(GOOD);
        for(var request:List.of(delete(BASE+"/connections/"+c.id()),post(BASE+"/connections/"+c.id()+"/test").contentType("application/json").content(input()),
                patch(BASE+"/connections/"+c.id()).contentType("application/json").content("{\"enabled\":false,\"revision\":1}"),
                post(BASE+"/connections/"+c.id()+"/rotate-encryption"))) mvc.perform(request.with(actor(b,"student"))).andExpect(status().isNotFound());
        assertThat(calls).isEmpty();
    }
    @Test void staffCannotReadStudentKeysAndStudentsCannotConfigureAccess() throws Exception {
        save(a,GOOD);
        mvc.perform(get(BASE+"/connections").with(actor(admin,"admin"))).andExpect(status().isForbidden());
        mvc.perform(get(ADMIN).with(actor(a,"student"))).andExpect(status().isForbidden());
        mvc.perform(get(ADMIN+"/personal-connection-statistics").with(actor(admin,"admin"))).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(GOOD))));
    }
    @Test void actualPersonalInferenceTracksProviderModelSourceAndUsage(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        var c=save(a,GOOD);
        mvc.perform(post(BASE+"/connections/"+c.id()+"/test").with(actor(a,"student")).contentType("application/json").content(input()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.source").value("PERSONAL"))
                .andExpect(jsonPath("$.usageKnown").value(true)).andExpect(jsonPath("$.inputTokens").value(12));
        assertThat(calls).containsExactly("Bearer "+GOOD);
        assertThat(output.getAll()).doesNotContain(GOOD,BAD);
        assertThat(usage.usage(a).groups()).hasSize(1);assertThat(usage.usage(a).groups().getFirst().source()).isEqualTo("PERSONAL");
        assertThat(connections.get(a).connections().getFirst().state()).isEqualTo("CONNECTED");
    }
    @Test void invalidPersonalKeyDoesNotAffectAnotherUserOrSystemRoutes() throws Exception {
        var bad=save(a,BAD);var good=save(b,GOOD);
        mvc.perform(post(BASE+"/connections/"+bad.id()+"/test").with(actor(a,"student")).contentType("application/json").content(input()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIAL"));
        mvc.perform(post(BASE+"/connections/"+good.id()+"/test").with(actor(b,"student")).contentType("application/json").content(input())).andExpect(status().isOk());
        var result=router.execute(AiTaskType.CHAT,new AiGenerationRequest("","QA",64,0.1,null,true,Duration.ofSeconds(3)),r->r);
        assertThat(result.content()).isEqualTo("OK");assertThat(calls.getLast()).isEqualTo("fake-system-canary");
    }
    @Test void providerRateLimitDoesNotFallBackToSystemOrPoisonOtherCredentials() throws Exception {
        var bad=save(a,"fake-personal-limited-canary");var good=save(b,GOOD);
        mvc.perform(post(BASE+"/connections/"+bad.id()+"/test").with(actor(a,"student")).contentType("application/json").content(input()))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("PROVIDER_RATE_LIMITED"))
                .andExpect(header().string("Retry-After","3600"));
        assertThat(calls).hasSize(1);
        mvc.perform(post(BASE+"/connections/"+good.id()+"/test").with(actor(b,"student")).contentType("application/json").content(input())).andExpect(status().isOk());
    }
    @Test void consentAndModelAllowlistAreRequiredBeforeNetwork() throws Exception {
        var c=save(a,GOOD);
        mvc.perform(post(BASE+"/connections/"+c.id()+"/test").with(actor(a,"student")).contentType("application/json").content(input().replace("personal-ai-v1","not-consented"))).andExpect(status().isForbidden());
        mvc.perform(post(BASE+"/connections/"+c.id()+"/test").with(actor(a,"student")).contentType("application/json").content(input().replace("qa-model","unapproved-model"))).andExpect(status().isUnprocessableEntity());
        assertThat(calls).isEmpty();
    }
    @Test void duplicateRequestsAndQuotaDoNotCauseAdditionalCalls() throws Exception {
        var c=save(a,GOOD);String request=input();
        mvc.perform(post(BASE+"/connections/"+c.id()+"/test").with(actor(a,"student")).contentType("application/json").content(request)).andExpect(status().isOk());
        mvc.perform(post(BASE+"/connections/"+c.id()+"/test").with(actor(a,"student")).contentType("application/json").content(request)).andExpect(status().isConflict());
        jdbc.update("update ai_access_configuration set daily_requests=1");
        mvc.perform(post(BASE+"/connections/"+c.id()+"/test").with(actor(a,"student")).contentType("application/json").content(input())).andExpect(status().isTooManyRequests());
        assertThat(calls).hasSize(1);
    }
    @Test void officialAndExistingSelfStudyFeaturesCannotEnablePersonalPolicy() throws Exception {
        for(var feature:Feature.values()) if(feature.official() || !feature.configurable() && feature!=Feature.CONNECTION_TEST)
            mvc.perform(put(ADMIN+"/policies/"+feature).with(actor(admin,"admin")).contentType("application/json")
                    .content("{\"policy\":\"PERSONAL_PREFERRED\",\"enabled\":true,\"dailyRequests\":20,\"maxInputChars\":1000,\"maxOutputTokens\":100,\"revision\":0}"))
                    .andExpect(status().isForbidden());
    }
    @Test void disableAndDeleteRevokePersonalPreferences() {
        var c=save(a,GOOD);
        connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        connections.toggle(a,c.id(),new ToggleConnection(false,c.revision()));
        assertThat(connections.get(a).preferences()).isEmpty();
        connections.delete(a,c.id());assertThat(connections.get(a).connections()).isEmpty();
    }
    @Test void personalAccessAllowsAnyAgeButGlobalKillSwitchStillFailsClosed() {
        jdbc.update("update student_profiles set date_of_birth=current_date-interval '16 years' where user_id=?",a);
        assertThat(save(a,GOOD).provider()).isEqualTo(AiProvider.OPENAI);
        jdbc.update("update student_profiles set date_of_birth=null where user_id=?",b);
        assertThat(save(b,GOOD).provider()).isEqualTo(AiProvider.OPENAI);
        jdbc.update("update ai_access_configuration set enabled=false");
        assertThatThrownBy(()->save(b,GOOD)).isInstanceOf(AiAccessException.class);assertThat(calls).isEmpty();
    }
    @Test void parsingErrorsDoNotExposeKeysOrRequestBodies() throws Exception {
        mvc.perform(put(BASE+"/connections/OPENAI").with(actor(a,"student")).contentType("application/json").content("{\"apiKey\":\""+GOOD+"\",\"revision\":\""+GOOD+"\"}"))
                .andExpect(status().isBadRequest()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(GOOD))));
        assertThat(new SaveConnection(GOOD,0).toString()).doesNotContain(GOOD);
    }
    @Test void systemPreferredDoesNotUsePersonalWithoutConsentButUsesItAfterConsent() {
        save(a,GOOD);failSystem.set(true);
        var request=new AiGenerationRequest("","Synthetic QA",64,0.1,null,true,Duration.ofSeconds(3));
        assertThatThrownBy(()->resolver.execute(a,Feature.TUTOR,UUID.randomUUID(),null,null,null,request)).isInstanceOf(AiAccessException.class);
        assertThat(calls).isNotEmpty().allMatch(c->c.contains("fake-system-canary"));calls.clear();
        connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        var result=resolver.execute(a,Feature.TUTOR,UUID.randomUUID(),null,null,null,request);
        assertThat(result.source()).isEqualTo(Source.PERSONAL);assertThat(calls.getLast()).isEqualTo("Bearer "+GOOD);
    }
    @Test void officialExecutionIgnoresPersonalConnectionReferences() {
        var c=save(a,GOOD);
        var result=resolver.execute(a,Feature.ASSIGNMENT_EVALUATION,UUID.randomUUID(),AiProvider.OPENAI,"qa-model",c.id(),
                new AiGenerationRequest("","Synthetic official QA",64,0.1,null,true,Duration.ofSeconds(3)));
        assertThat(result.source()).isEqualTo(Source.SYSTEM);
        assertThat(calls).isNotEmpty().allMatch(key->key.contains("fake-system-canary"));
    }
    @Test void sourceFallbackHonorsTheExistingOperatingPolicy() {
        save(a,GOOD);failSystem.set(true);
        connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        jdbc.update("insert into ai_operating_policy values (1,5,30,0,0,0,false,false,false,false)");
        assertThatThrownBy(()->resolver.execute(a,Feature.TUTOR,UUID.randomUUID(),null,null,null,
                new AiGenerationRequest("","Synthetic QA",64,0.1,null,true,Duration.ofSeconds(3)))).isInstanceOf(AiAccessException.class);
        assertThat(calls).hasSize(1).allMatch(key->key.contains("fake-system-canary"));
    }
    @Test void preferredSourceDoesNotRotateCredentialsToEvadeProviderRateLimits() {
        save(a,"fake-personal-limited-canary");
        jdbc.update("update ai_feature_access_policies set policy='PERSONAL_PREFERRED' where feature='TUTOR'");
        connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        assertThatThrownBy(()->resolver.execute(a,Feature.TUTOR,UUID.randomUUID(),null,null,null,
                new AiGenerationRequest("","Synthetic QA",64,0.1,null,true,Duration.ofSeconds(3))))
                .isInstanceOfSatisfying(AiAccessException.class,e->assertThat(e.code()).isEqualTo("PROVIDER_RATE_LIMITED"));
        assertThat(calls).hasSize(1).allMatch(key->key.contains("limited"));
    }
    @Test void quotaReservationsSerializeConcurrentRequestsAcrossTransactions() throws Exception {
        jdbc.update("update ai_access_configuration set concurrent_requests=1");
        var policy=connections.get(a).policies().stream().filter(p->p.feature()==Feature.CONNECTION_TEST).findFirst().orElseThrow();
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> task=()->{
                barrier.await();
                try { usage.reserve(a,policy,UUID.randomUUID(),Source.PERSONAL,100);return true; }
                catch(AiAccessException expected) {assertThat(expected.code()).isEqualTo("PERSONAL_QUOTA_EXCEEDED");return false;}
            };
            var results=pool.invokeAll(List.of(task,task));
            assertThat(results.stream().filter(f->{try{return f.get();}catch(Exception e){throw new RuntimeException(e);}}).count()).isEqualTo(1);
        }
        assertThat(usage.usage(a).activeRequests()).isEqualTo(1);
    }
    @Test void officialQuotaAllocationCannotBeConsumedBySelfStudy() {
        jdbc.update("update ai_access_configuration set daily_requests=3,official_reserved_requests=1");
        var policies=connections.get(a).policies();
        var self=policies.stream().filter(p->p.feature()==Feature.CONNECTION_TEST).findFirst().orElseThrow();
        var official=policies.stream().filter(p->p.feature()==Feature.ASSIGNMENT_EVALUATION).findFirst().orElseThrow();
        for(int i=0;i<2;i++) {var id=usage.reserve(a,self,UUID.randomUUID(),Source.PERSONAL,100);usage.complete(a,id,null,0,null);}
        assertThatThrownBy(()->usage.reserve(a,self,UUID.randomUUID(),Source.PERSONAL,100)).isInstanceOf(AiAccessException.class);
        assertThat(usage.reserve(a,official,UUID.randomUUID(),Source.SYSTEM,100)).isNotNull();
    }
    @AfterAll static void stop() { if(server!=null)server.stop(0); }
}
