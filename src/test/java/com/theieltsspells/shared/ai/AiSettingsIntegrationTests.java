package com.theieltsspells.shared.ai;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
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
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(properties={"spring.config.import=", "app.dictionary.seed-on-startup=false", "app.speech.warmup-enabled=false", "app.writing-evaluation.enabled=false", "app.zoom.enabled=false", "app.ai.allow-private-custom-endpoints=true", "APP_ENCRYPTION_KEY=integration-test-master-key-at-least-32-characters"})
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class AiSettingsIntegrationTests {
    static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:16-alpine");
    static HttpServer server;
    static final List<String> calls=new CopyOnWriteArrayList<>();
    static final List<String> authorization=new CopyOnWriteArrayList<>();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) throws Exception {
        DB.start();
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange -> {
            String body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            calls.add(exchange.getRequestURI().getPath()+" "+body);
            authorization.add(Objects.toString(exchange.getRequestHeaders().getFirst("Authorization"),
                    Objects.toString(exchange.getRequestHeaders().getFirst("x-api-key"),"")));
            boolean bad=body.contains("missing-model");
            String generated=body.contains("synthetic configuration")?"{\\\"ok\\\":true}":"OK";
            String response="GET".equals(exchange.getRequestMethod())
                    ? exchange.getRequestHeaders().containsKey("x-goog-api-key")
                        ? "{\"models\":[{\"name\":\"models/gemini-discovered\",\"supportedGenerationMethods\":[\"generateContent\"]}]}"
                        : "{\"data\":[{\"id\":\"discovered-model\"}]}"
                    : exchange.getRequestURI().getPath().contains("generateContent")
                    ? "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"OK\"}]}}]}"
                    : exchange.getRequestURI().getPath().endsWith("/messages")
                    ? "{\"content\":[{\"type\":\"text\",\"text\":\"OK\"}],\"stop_reason\":\"end_turn\"}"
                    : "{\"choices\":[{\"message\":{\"content\":\""+generated+"\"}}]}";
            byte[] bytes=response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(bad?404:200,bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        }); server.start();
        r.add("spring.datasource.url",DB::getJdbcUrl);r.add("spring.datasource.username",DB::getUsername);r.add("spring.datasource.password",DB::getPassword);
        r.add("app.ai.gemini.base-url",()->"http://127.0.0.1:"+server.getAddress().getPort());
        r.add("app.ai.nvidia.base-url",()->"http://127.0.0.1:"+server.getAddress().getPort());
        for (String provider:List.of("openai","anthropic","openrouter"))
            r.add("app.ai."+provider+".base-url",()->"http://127.0.0.1:"+server.getAddress().getPort());
        r.add("app.ai.gemini.api-key",()->"environment-test-key");
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired AiSettingsService service;
    @Autowired AiProviderRouter router;
    final UUID admin=UUID.randomUUID();
    static final String PATH="/api/v1/admin/settings/ai";
    org.springframework.test.web.servlet.request.RequestPostProcessor admin() {return jwt().jwt(j->j.subject(admin.toString())).authorities(new SimpleGrantedAuthority("admin"));}
    @BeforeEach void clean() {
        jdbc.update("insert into auth.users(id) values (?) on conflict do nothing",admin);
        jdbc.update("insert into profiles(id,full_name) values (?,'Synthetic AI settings administrator') on conflict do nothing",admin);
        jdbc.update("delete from ai_operating_policy");jdbc.update("delete from ai_admin_probe_limits");
        jdbc.update("delete from ai_task_settings");jdbc.update("delete from ai_settings_history");jdbc.update("delete from ai_task_routes");jdbc.update("delete from ai_provider_settings");jdbc.update("update ai_settings_revision set revision=0");calls.clear();authorization.clear();
    }
    ObjectNode input() {
        ObjectNode value=json.valueToTree(service.get()); value.remove("encryptionReady");
        ObjectNode providers=(ObjectNode)value.path("providers");
        for(var p:AiProvider.values()) providers.set(p.name(),json.valueToTree(Map.of("enabled",true,"keyAction","KEEP")));
        return value;
    }
    void save(ObjectNode value) throws Exception {
        var response=mvc.perform(put(PATH).with(admin()).contentType("application/json").content(value.toString())).andReturn().getResponse();
        assertThat(response.getStatus()).as("AI settings response: %s",response.getContentAsString()).isEqualTo(200);
    }
    ObjectNode custom(long revision,String name,String prefix,String key) {
        return json.valueToTree(Map.of("revision",revision,"name",name,"baseUrl","http://127.0.0.1:"+server.getAddress().getPort()+prefix,
                "keyAction","REPLACE","apiKey",key,"models",List.of("missing-model","working-model")));
    }
    @Test void customProvidersPersistEncryptedCredentialsAndRouteIndependently() throws Exception {
        var request=custom(0,"Custom A","/a/v1","custom-a-private-key");
        mvc.perform(post(PATH+"/providers/custom").with(jwt().authorities(new SimpleGrantedAuthority("teacher")))
                .contentType("application/json").content(request.toString())).andExpect(status().isForbidden());
        var response=mvc.perform(post(PATH+"/providers/custom").with(admin()).contentType("application/json").content(request.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1)).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("custom-a-private-key");
        var a=service.get().providers().keySet().stream().filter(AiProvider::custom).findFirst().orElseThrow();
        mvc.perform(post(PATH+"/providers/custom").with(admin()).contentType("application/json").content(custom(1,"Custom B","/b/v1","custom-b-private-key").toString())).andExpect(status().isOk());
        var b=service.get().providers().keySet().stream().filter(p->p.custom()&&!p.equals(a)).findFirst().orElseThrow();
        assertThat(jdbc.queryForObject("select encrypted_key from ai_provider_settings where provider=?",String.class,a.name())).startsWith("enc:v1:").doesNotContain("custom-a-private-key");
        mvc.perform(post(PATH+"/providers/"+a+"/authenticate").with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThat(calls.getLast()).startsWith("/a/v1/models");assertThat(authorization.getLast()).isEqualTo("Bearer custom-a-private-key");
        var value=input();
        value.withObject("providers").withObject(a.name()).put("keyAction","KEEP");
        value.withObject("providers").withObject(b.name()).put("keyAction","KEEP");
        value.withObject("tasks").set("CHAT",json.valueToTree(List.of(new AiSettingsService.Route(a,"missing-model"),new AiSettingsService.Route(b,"working-model"))));
        save(value); calls.clear();authorization.clear();
        var result=router.execute(AiTaskType.CHAT,new AiGenerationRequest("","test",100,0.1,null,true,Duration.ofSeconds(3)),r->r);
        assertThat(result.provider()).isEqualTo(b);assertThat(result.content()).isEqualTo("OK");
        assertThat(calls).hasSize(2);assertThat(calls.getFirst()).startsWith("/a/v1/chat/completions");assertThat(calls.getLast()).startsWith("/b/v1/chat/completions");
        assertThat(authorization).containsExactly("Bearer custom-a-private-key","Bearer custom-b-private-key");
        var update=custom(3,"Renamed A","/changed/v1","unused-private-key");update.put("keyAction","KEEP");update.remove("apiKey");
        mvc.perform(put(PATH+"/providers/"+a+"/custom").with(admin()).contentType("application/json").content(update.toString())).andExpect(status().isOk());
        assertThat(service.runtime().keys().get(a)).isEqualTo("custom-a-private-key");
        assertThat(service.runtime().endpoints().get(a)).endsWith("/changed/v1");
        assertThat(service.get().providerDetails().get(a).authentication()).isNull();
        var history=mvc.perform(get(PATH+"/history").with(admin())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(history).contains("Custom A","Renamed A").doesNotContain("custom-a-private-key","custom-b-private-key");
    }
    @Test void customProviderValidationConflictAndMissingProviderDoNotMutateConfiguration() throws Exception {
        var value=custom(0,"Custom A","/a/v1","custom-a-private-key");
        mvc.perform(post(PATH+"/providers/custom").with(admin()).contentType("application/json").content(value.toString())).andExpect(status().isOk());
        mvc.perform(post(PATH+"/providers/custom").with(admin()).contentType("application/json").content(value.toString())).andExpect(status().isConflict());
        value.put("revision",1);
        mvc.perform(post(PATH+"/providers/custom").with(admin()).contentType("application/json").content(value.toString())).andExpect(status().isConflict());
        value.put("name","Other");value.put("baseUrl","https://user:secret@example.com/v1");
        mvc.perform(post(PATH+"/providers/custom").with(admin()).contentType("application/json").content(value.toString())).andExpect(status().isUnprocessableEntity());
        var unknown=AiProvider.valueOf("CUSTOM_"+UUID.randomUUID());
        mvc.perform(put(PATH+"/providers/"+unknown+"/credential").with(admin()).contentType("application/json").content("{\"revision\":1,\"keyAction\":\"REPLACE\",\"apiKey\":\"unregistered-private-key\"}"))
                .andExpect(status().isUnprocessableEntity());
        assertThat(service.get().revision()).isEqualTo(1);
    }
    @Test void encryptedKeysAuditRevisionRuntimeAndProbeUseRealClients() throws Exception {
        ObjectNode value=input();
        value.withObject("providers").set("NVIDIA",json.valueToTree(Map.of("enabled",true,"keyAction","REPLACE","apiKey","new-private-test-key")));
        value.withObject("tasks").set("WRITING",json.valueToTree(List.of(Map.of("provider","NVIDIA","model","missing-model"),Map.of("provider","NVIDIA","model","working-model"))));
        save(value);
        assertThat(jdbc.queryForObject("select encrypted_key from ai_provider_settings where provider='NVIDIA'",String.class)).startsWith("enc:v1:").doesNotContain("new-private-test-key");
        var response=mvc.perform(get(PATH).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1)).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("new-private-test-key","environment-test-key","encrypted_key");
        var history=mvc.perform(get(PATH+"/history").with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andReturn().getResponse().getContentAsString();
        assertThat(history).contains("thay API key","working-model").doesNotContain("new-private-test-key");
        assertThat(router.execute(AiTaskType.WRITING,new AiGenerationRequest("","test",100,0.1,null,true,Duration.ofSeconds(2)),AiGenerationResult::content)).isEqualTo("OK");
        assertThat(calls).hasSize(2);assertThat(calls.get(0)).contains("missing-model");assertThat(calls.get(1)).contains("working-model");
        assertThat(authorization).containsOnly("Bearer new-private-test-key");
        mvc.perform(post(PATH+"/test").with(admin()).contentType("application/json").content("{\"provider\":\"NVIDIA\",\"model\":\"working-model\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        mvc.perform(put(PATH).with(admin()).contentType("application/json").content(value.toString())).andExpect(status().isConflict());
        assertThat(service.get().tasks().get(AiTaskType.CHAT)).isNotEqualTo(service.get().tasks().get(AiTaskType.WRITING));
    }
    @Test void forbidsEveryOperationForNonAdminAndAnonymous() throws Exception {
        for(String role:List.of("teacher","student","manager","admissions")) {
            var user=jwt().authorities(new SimpleGrantedAuthority(role));
            mvc.perform(get(PATH).with(user)).andExpect(status().isForbidden());
            mvc.perform(get(PATH+"/history").with(user)).andExpect(status().isForbidden());
            mvc.perform(get(PATH+"/history/actors").with(user)).andExpect(status().isForbidden());
            mvc.perform(post(PATH+"/providers/GEMINI/authenticate").with(user)).andExpect(status().isForbidden());
            mvc.perform(put(PATH+"/providers/GEMINI/credential").with(user).contentType("application/json").content("{\"revision\":0,\"keyAction\":\"CLEAR\"}")).andExpect(status().isForbidden());
            var trial=json.createObjectNode().put("task","WRITING");trial.set("configuration",input());
            mvc.perform(post(PATH+"/trial").with(user).contentType("application/json").content(trial.toString())).andExpect(status().isForbidden());
            mvc.perform(put(PATH).with(user).contentType("application/json").content(input().toString())).andExpect(status().isForbidden());
            mvc.perform(post(PATH+"/test").with(user).contentType("application/json").content("{\"provider\":\"GEMINI\",\"model\":\"gemini-test\"}")).andExpect(status().isForbidden());
        }
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }
    @Test void validationRollsBackAndClearNeverFallsBackToEnvironmentKey() throws Exception {
        var value=input();value.withObject("providers").set("GEMINI",json.valueToTree(Map.of("enabled",true,"keyAction","CLEAR")));
        value.withObject("tasks").set("CHAT",json.valueToTree(List.of(Map.of("provider","GEMINI","model","same"),Map.of("provider","GEMINI","model","same"))));
        mvc.perform(put(PATH).with(admin()).contentType("application/json").content(value.toString())).andExpect(status().isUnprocessableEntity());
        assertThat(service.get().providers().get(AiProvider.GEMINI).keyConfigured()).isTrue();
        value=input();value.withObject("providers").set("GEMINI",json.valueToTree(Map.of("enabled",true,"keyAction","CLEAR")));save(value);
        assertThat(service.runtime().keys().get(AiProvider.GEMINI)).isEmpty();
        mvc.perform(post(PATH+"/test").with(admin()).contentType("application/json").content("{\"provider\":\"GEMINI\",\"model\":\"test\"}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get(PATH+"/history?size=0").with(admin())).andExpect(status().isBadRequest());
        mvc.perform(put(PATH).with(admin()).contentType("application/json").content("{\"apiKey\":\"private-malformed-key\",\"revision\":\"oops\"}"))
                .andExpect(status().isBadRequest()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-malformed-key"))));
    }
    @Test void directSupabaseRolesCannotReadKeysOrChangeRoutes() {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try(var statement=connection.createStatement()) {
                for(var role:List.of("anon","authenticated")) {
                    statement.execute("set role "+role);
                    try {
                        assertThatThrownBy(() -> statement.executeQuery("select encrypted_key from ai_provider_settings")).isInstanceOf(java.sql.SQLException.class);
                        assertThatThrownBy(() -> statement.executeUpdate("delete from ai_task_routes")).isInstanceOf(java.sql.SQLException.class);
                        assertThatThrownBy(() -> statement.executeUpdate("delete from ai_task_settings")).isInstanceOf(java.sql.SQLException.class);
                    } finally { statement.execute("reset role"); }
                }
            } return null;
        });
    }
    @Test void additionalProvidersCatalogAndTaskSwitchArePersistedAndUsed() throws Exception {
        for (var provider:List.of(AiProvider.OPENAI,AiProvider.ANTHROPIC,AiProvider.OPENROUTER)) {
            var value=input();
            value.withObject("providers").set(provider.name(),json.valueToTree(Map.of("enabled",true,"registered",true,
                    "keyAction","REPLACE","apiKey","additional-test-key","models",List.of("working-model:free"))));
            value.withObject("tasks").set("WRITING",json.valueToTree(List.of(Map.of("provider",provider.name(),"model","working-model:free"))));
            save(value);
            assertThat(service.get().providers().get(provider).models()).containsExactly("working-model:free");
            assertThat(service.get().providers().get(provider).registered()).isTrue();
            assertThat(router.execute(AiTaskType.WRITING,new AiGenerationRequest("system","test",100,0.1,null,true,Duration.ofSeconds(2)),AiGenerationResult::content)).isEqualTo("OK");
            assertThat(calls.getLast()).contains(provider==AiProvider.ANTHROPIC ? "/messages" : "/chat/completions");
            assertThat(authorization.getLast()).isEqualTo(provider==AiProvider.ANTHROPIC ? "additional-test-key" : "Bearer additional-test-key");
            if(provider==AiProvider.OPENAI) assertThat(calls.getLast()).contains("max_completion_tokens").doesNotContain("\"temperature\"");
            mvc.perform(post(PATH+"/test").with(admin()).contentType("application/json")
                    .content(json.writeValueAsString(Map.of("provider",provider.name(),"model","working-model:free"))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        }
        var disabled=input();disabled.withObject("taskEnabled").put("WRITING",false);save(disabled);
        int requests=calls.size();
        assertThatThrownBy(()->router.execute(AiTaskType.WRITING,new AiGenerationRequest("","test",100,0.1,null,true,Duration.ofSeconds(2)),AiGenerationResult::content))
                .isInstanceOf(AiRoutingException.class).hasMessageContaining("Admin tắt");
        assertThat(calls).hasSize(requests);
        assertThat(service.history(0,10).content().getFirst().changes()).contains("WRITING: tắt chức năng");
    }
    @Test void credentialFlowIsImmediateAuditedAndInvalidatesSavedChecks() throws Exception {
        mvc.perform(post(PATH+"/providers/GEMINI/authenticate").with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.models[0]").value("gemini-discovered"));
        assertThat(service.get().providerDetails().get(AiProvider.GEMINI).authentication().success()).isTrue();
        mvc.perform(put(PATH+"/providers/GEMINI/credential").with(admin()).contentType("application/json")
                .content("{\"revision\":0,\"keyAction\":\"REPLACE\",\"apiKey\":\"new-dedicated-test-key\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1)).andExpect(jsonPath("$.providerDetails.GEMINI.authentication").isEmpty());
        assertThat(service.runtime().keys().get(AiProvider.GEMINI)).isEqualTo("new-dedicated-test-key");
        assertThat(service.get().providerDetails().get(AiProvider.GEMINI).updatedBy()).isEqualTo(admin);
        var history=mvc.perform(get(PATH+"/history?type=PROVIDER&action=KEY_CHANGED&actor="+admin).with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].details[0].action").value("KEY_CHANGED")).andReturn().getResponse().getContentAsString();
        assertThat(history).doesNotContain("new-dedicated-test-key","encrypted_key","enc:v1:");
        mvc.perform(put(PATH+"/providers/GEMINI/credential").with(admin()).contentType("application/json").content("{\"revision\":0,\"keyAction\":\"CLEAR\"}")).andExpect(status().isConflict());
        assertThat(service.runtime().keys().get(AiProvider.GEMINI)).isEqualTo("new-dedicated-test-key");
    }
    @Test void publicNvidiaCatalogNeverCertifiesCredentials() throws Exception {
        var setup=input();setup.withObject("providers").set("NVIDIA",json.valueToTree(Map.of("enabled",true,"registered",true,"keyAction","REPLACE","apiKey","nvidia-test-key")));save(setup);
        mvc.perform(post(PATH+"/providers/NVIDIA/authenticate").with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("PUBLIC_CATALOG")).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Chưa xác minh key")));
        assertThat(service.get().providerDetails().get(AiProvider.NVIDIA).authentication().scope()).isEqualTo("PUBLIC_CATALOG");
    }
    @Test void enforcesRateLimitsOnAllCheckEndpoints() throws Exception {
        for(int i=0;i<5;i++) mvc.perform(post(PATH+"/providers/GEMINI/authenticate").with(admin())).andExpect(status().isOk());
        mvc.perform(post(PATH+"/test").with(admin()).contentType("application/json").content("{\"provider\":\"GEMINI\",\"model\":\"test\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","60"));
        jdbc.update("update ai_admin_probe_limits set window_start=now()-interval '2 minutes' where actor_id=?",admin);
        mvc.perform(post(PATH+"/providers/GEMINI/authenticate").with(admin())).andExpect(status().isOk());
    }
    @Test void policiesAndDraftTrialAreAtomicAndAuditFiltersAreReal() throws Exception {
        var setup=input();setup.withObject("providers").set("NVIDIA",json.valueToTree(Map.of("enabled",true,"registered",true,"keyAction","REPLACE","apiKey","nvidia-trial-test-key")));save(setup);
        var draft=input();draft.withObject("tasks").set("WRITING",json.valueToTree(List.of(Map.of("provider","NVIDIA","model","missing-model"),Map.of("provider","NVIDIA","model","working-model"))));
        draft.withObject("policy").put("requestTimeoutSeconds",5).put("totalBudgetSeconds",20).put("maxRetries",0);
        var trial=json.createObjectNode().put("task","WRITING");trial.set("configuration",draft);
        mvc.perform(post(PATH+"/trial").with(admin()).contentType("application/json").content(trial.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.provider").value("NVIDIA")).andExpect(jsonPath("$.model").value("working-model")).andExpect(jsonPath("$.fallbackUsed").value(true));
        assertThat(service.get().revision()).isEqualTo(1);assertThat(service.get().policy().requestTimeoutSeconds()).isNull();
        save(draft);assertThat(service.runtime().policy().requestTimeoutSeconds()).isEqualTo(5);
        mvc.perform(get(PATH+"/history").param("type","POLICY").param("query","chính sách").with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(PATH+"/history?actor="+UUID.randomUUID()).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        var invalid=input();invalid.withObject("policy").put("requestTimeoutSeconds",40).put("totalBudgetSeconds",5);
        mvc.perform(put(PATH).with(admin()).contentType("application/json").content(invalid.toString())).andExpect(status().isUnprocessableEntity());
        assertThat(service.get().revision()).isEqualTo(2);assertThat(service.runtime().policy().requestTimeoutSeconds()).isEqualTo(5);
    }
    @Test void refusesIncompatibleAudioRoutesAndDisablingLastCapableProvider() throws Exception {
        var incompatible=input();incompatible.withObject("tasks").set("SPEAKING",json.valueToTree(List.of(Map.of("provider","NVIDIA","model","text-only"))));
        mvc.perform(put(PATH).with(admin()).contentType("application/json").content(incompatible.toString())).andExpect(status().isUnprocessableEntity());
        var disabled=input();disabled.withObject("providers").set("GEMINI",json.valueToTree(Map.of("enabled",false,"registered",true,"keyAction","KEEP")));
        mvc.perform(put(PATH).with(admin()).contentType("application/json").content(disabled.toString())).andExpect(status().isUnprocessableEntity());
        assertThat(service.get().revision()).isZero();assertThat(service.runtime().enabled().get(AiProvider.GEMINI)).isTrue();
    }
    @AfterAll static void stop() {
        if(server!=null)server.stop(0); // Ryuk stops PostgreSQL after Spring has closed its connection pool.
    }
}
