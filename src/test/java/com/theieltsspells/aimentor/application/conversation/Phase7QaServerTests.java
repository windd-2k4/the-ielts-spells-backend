package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import com.theieltsspells.shared.ai.AiProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.jwt.*;
import java.nio.file.*;
import java.net.http.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.CONSENT_VERSION;

/** Opt-in controlled-load host and actual owned-JVM recovery, never part of a production artifact. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={
        "server.port=3362","server.address=127.0.0.1","spring.config.import=","AI_PERSONAL_REQUIRE_HTTPS=false",
        "app.dictionary.seed-on-startup=false","app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false",
        "app.zoom.enabled=false","AI_PERSONAL_ACTIVE_KEY_ID=test",
        "AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@Import({Phase7QaServerTests.Authentication.class,Phase7JdbcMetrics.class})
@EnabledIfEnvironmentVariable(named="PHASE7_QA",matches="true")
class Phase7QaServerTests extends LearningToolIntegrationTests {
    static volatile Set<UUID> allowed=Set.of();
    static volatile UUID administrator;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Test void serveLearningTools() throws Exception {
        var f=learned();practiceVersion=f.reading().version();mistakeAttempt=f.reading().attempt();
        UUID personal=student(),empty=student();administrator=UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)",administrator);
        jdbc.update("insert into profiles(id,full_name) values (?,'Synthetic Phase 7 administrator')",administrator);
        for(UUID id:List.of(a,b,personal,empty))jdbc.update("insert into user_roles(user_id,role) values (?,'STUDENT') on conflict do nothing",id);
        jdbc.update("insert into user_roles(user_id,role) values (?,'ADMIN')",administrator);
        allowed=Set.of(a,b,personal,empty,administrator);
        connections.save(personal,AiProvider.OPENAI,new SaveConnection("fake-phase7-personal-canary",0));
        connections.preference(personal,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        jdbc.update("update ai_feature_access_policies set policy='PERSONAL_PREFERRED',daily_requests=10000 where feature='TUTOR'");
        jdbc.update("update ai_access_configuration set daily_requests=10000,daily_tokens=100000000,concurrent_requests=2");
        provider.createContext("/phase7-recovery/",exchange->{
            try {
                exchange.getRequestBody().readAllBytes();exchange.getResponseHeaders().set("Content-Type","text/event-stream");exchange.sendResponseHeaders(200,0);
                write(exchange,"{\"choices\":[{\"delta\":{\"content\":\"Persisted partial before actual JVM kill.\"}}]}");
                Thread.sleep(120000);write(exchange,"[DONE]");
            }catch(Exception disconnected){/* The recovery test kills only its own client JVM. */}finally{exchange.close();}
        });
        Path directory=Path.of(System.getProperty("phase7.output","target/phase7-qa"));Files.createDirectories(directory);
        recovery(directory);
        Files.deleteIfExists(directory.resolve("done"));
        var ready=new LinkedHashMap<String,Object>();ready.put("fixture","phase7-disposable");ready.put("port",3362);
        ready.put("student",a);ready.put("other",b);ready.put("personal",personal);ready.put("empty",empty);ready.put("admin",administrator);
        ready.put("attempt",mistakeAttempt);ready.put("version",practiceVersion);ready.put("component",f.code());ready.put("container",DB.getContainerId());
        ready.put("history",jdbc.queryForObject("select id from ai_conversations where owner_id=? order by created_at desc limit 1",UUID.class,a));
        Files.writeString(directory.resolve("ready.json"),json.writeValueAsString(ready));
        long deadline=System.nanoTime()+Duration.ofMinutes(60).toNanos();
        while(!Files.exists(directory.resolve("done"))&&System.nanoTime()<deadline)Thread.sleep(500);
        assertThat(Files.exists(directory.resolve("done"))).as("Phase 7 harness completed explicitly").isTrue();
    }

    private void recovery(Path directory) throws Exception {
        var saved=propose("QA_SAVE save durable restart receipt");var receipt=confirm(saved.action());
        assertThat(receipt.status()).isEqualTo("SUCCEEDED");int cardsBefore=cards();
        Process child=null;var evidence=new LinkedHashMap<String,Object>();evidence.put("startedAt",Instant.now().toString());
        try {
            child=startChild(directory,"first");awaitHealth(child);
            var created=call("POST","/api/v1/student/ai/conversations","{}",a);
            UUID conversation=UUID.fromString(created.path("id").asText());
            var generation=call("POST","/api/v1/student/ai/conversations/"+conversation+"/messages",
                    json.writeValueAsString(Map.of("clientRequestId",UUID.randomUUID(),"text","Controlled JVM recovery",
                            "selection",Map.of("source","SYSTEM","provider","OPENAI","model","qa-model"))),a);
            UUID id=UUID.fromString(generation.path("id").asText());
            long partialDeadline=System.nanoTime()+Duration.ofSeconds(15).toNanos();
            while(System.nanoTime()<partialDeadline&&jdbc.queryForObject("select count(*) from ai_messages where id=? and content like 'Persisted partial%'",Integer.class,id)==0)Thread.sleep(50);
            assertThat(jdbc.queryForObject("select content from ai_messages where id=?",String.class,id)).startsWith("Persisted partial");
            long firstPid=child.pid();child.destroyForcibly();assertThat(child.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            evidence.put("killedPid",firstPid);evidence.put("killedAt",Instant.now().toString());
            child=startChild(directory,"restarted");awaitHealth(child);assertThat(child.pid()).isNotEqualTo(firstPid);
            evidence.put("restartedPid",child.pid());evidence.put("restartedAt",Instant.now().toString());
            var oldReceipt=call("POST","/api/v1/student/ai/tool-actions/"+saved.action().id()+"/confirm",
                    json.writeValueAsString(Map.of("requestId",UUID.randomUUID(),"revision",0)),a);
            assertThat(oldReceipt.path("status").asText()).isEqualTo("SUCCEEDED");assertThat(cards()).isEqualTo(cardsBefore);
            var state=call("GET","/api/v1/student/ai/generations/"+id,null,a);
            long deadline=System.nanoTime()+Duration.ofSeconds(100).toNanos();
            while(!state.path("status").asText().equals("INTERRUPTED")&&System.nanoTime()<deadline){Thread.sleep(1000);state=call("GET","/api/v1/student/ai/generations/"+id,null,a);}
            assertThat(state.path("status").asText()).isEqualTo("INTERRUPTED");
            assertThat(jdbc.queryForObject("select content from ai_messages where id=?",String.class,id)).startsWith("Persisted partial");
            assertThat(jdbc.queryForObject("select status from ai_usage_requests where id=(select usage_request_id from ai_generations where id=?)",String.class,id)).isEqualTo("EXPIRED");
            evidence.put("generation",id);evidence.put("generationStatus","INTERRUPTED");evidence.put("partialPreserved",true);
            evidence.put("reservationStatus","EXPIRED");evidence.put("duplicateResourceCount",cards()-cardsBefore);
            evidence.put("staleWindowSeconds",90);evidence.put("timestampManipulation",false);evidence.put("result","PASSED");
            evidence.put("scope","Actual child JVM killed and replaced against the same disposable PostgreSQL. Not production rollback or an unknown-write kill test.");
        } finally {
            if(child!=null&&child.isAlive()){child.destroy();if(!child.waitFor(10,java.util.concurrent.TimeUnit.SECONDS))child.destroyForcibly();}
            evidence.put("finishedAt",Instant.now().toString());Files.writeString(directory.resolve("recovery.json"),json.writeValueAsString(evidence));
        }
    }

    private Process startChild(Path directory,String name) throws Exception {
        Path args=directory.resolve("recovery-process.args");
        String cp=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        Files.writeString(args,"-Xmx384m\n-cp\n\""+cp.replace("\\","\\\\").replace("\"","\\\"")+"\"\n"+Phase7RecoveryProcess.class.getName()+"\n",StandardCharsets.UTF_8);
        var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin/java.exe").toString(),"@"+args.toAbsolutePath());
        var original=new HashMap<>(builder.environment());builder.environment().clear();
        for(String key:List.of("SystemRoot","TEMP","TMP","PATH"))if(original.containsKey(key))builder.environment().put(key,original.get(key));
        var env=builder.environment();env.put("PHASE7_DB_URL",DB.getJdbcUrl());env.put("PHASE7_DB_USER",DB.getUsername());env.put("PHASE7_DB_PASSWORD",DB.getPassword());
        env.put("PHASE7_PROVIDER_BASE","http://127.0.0.1:"+provider.getAddress().getPort()+"/phase7-recovery");
        env.put("PHASE7_SUBJECTS",String.join(",",allowed.stream().map(UUID::toString).toList()));env.put("PHASE7_ADMIN",administrator.toString());
        return builder.redirectErrorStream(true).redirectOutput(directory.resolve("recovery-"+name+".log").toFile()).start();
    }
    private void awaitHealth(Process process) throws Exception {
        long deadline=System.nanoTime()+Duration.ofSeconds(90).toNanos();
        while(System.nanoTime()<deadline&&process.isAlive()) {
            try {if(http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:3363/actuator/health")).timeout(Duration.ofSeconds(2)).build(),HttpResponse.BodyHandlers.discarding()).statusCode()==200)return;}catch(Exception starting){/* bounded startup polling */}
            Thread.sleep(250);
        }
        throw new AssertionError("Owned recovery JVM did not become ready; inspect its local log");
    }
    private com.fasterxml.jackson.databind.JsonNode call(String method,String path,String body,UUID owner) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:3363"+path)).timeout(Duration.ofSeconds(15))
                .header("Authorization","Bearer "+token(owner)).header("Content-Type","application/json");
        builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body));
        var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("recovery HTTP %s %s",method,path).isBetween(200,299);
        return json.readTree(response.body());
    }
    static String token(UUID owner) {
        String payload="{\"sub\":\""+owner+"\",\"exp\":"+(Instant.now().getEpochSecond()+7200)+"}";
        return Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"test-only\"}".getBytes(StandardCharsets.UTF_8))+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8))+".disposable-qa";
    }
    @TestConfiguration static class Authentication {
        @Bean @Primary JwtDecoder phase7Decoder() {return token->{try {
            UUID owner=UUID.fromString(MAPPER.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).path("sub").asText());
            if(!allowed.contains(owner))throw new BadJwtException("Unknown QA subject");
            return Jwt.withTokenValue(token).header("alg","test-only").subject(owner.toString()).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(7200))
                    .claim("user_roles",List.of(owner.equals(administrator)?"admin":"student")).build();
        }catch(Exception invalid){throw new BadJwtException("Disposable QA identity required");}};}
        @Bean Metrics phase7Metrics(){return new Metrics();}
    }
    @org.springframework.boot.test.context.TestComponent
    @org.springframework.web.bind.annotation.RestController
    static class Metrics {
        @org.springframework.web.bind.annotation.GetMapping("/api/v1/admin/phase7-qa/metrics")
        @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('admin')")
        Map<String,Object> metrics(){var result=Phase7JdbcMetrics.snapshot();result.put("providerCalls",bodies.size());return result;}
    }
}
