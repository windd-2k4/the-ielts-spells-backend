package com.theieltsspells.attendance.application;

import com.fasterxml.jackson.databind.*;
import com.theieltsspells.attendance.infrastructure.zoom.ZoomApiClient;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.testcontainers.containers.PostgreSQLContainer;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(properties={"spring.config.import=","app.dictionary.seed-on-startup=false","app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false",
        "app.zoom.enabled=true","app.zoom.mode=CLOUD","app.zoom.worker-enabled=false","app.zoom.account-id=test-account","app.zoom.client-id=test-client","app.zoom.client-secret=test-secret","app.zoom.webhook-secret=test-webhook"})
@AutoConfigureMockMvc
class ZoomSyncIntegrationTests {
    static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) {
        var url=System.getProperty("attendance.test.jdbc-url");
        if(url==null) { POSTGRES.start(); r.add("spring.datasource.url",POSTGRES::getJdbcUrl); r.add("spring.datasource.username",POSTGRES::getUsername); r.add("spring.datasource.password",POSTGRES::getPassword); }
        else { r.add("spring.datasource.url",()->url); r.add("spring.datasource.username",()->"consultation_test"); r.add("spring.datasource.password",()->""); }
    }
    @Autowired MockMvc mvc; @Autowired JdbcTemplate jdbc; @Autowired ObjectMapper json; @Autowired ZoomSyncWorker worker;
    @Autowired ZoomSyncStore store;
    @MockitoBean ZoomApiClient zoom;
    UUID actor,student,course,session; String occurrence,base; final String meetingId="12345678901";
    @BeforeEach void seed() {
        actor=UUID.randomUUID(); student=UUID.randomUUID(); course=UUID.randomUUID(); session=UUID.randomUUID(); occurrence=UUID.randomUUID().toString();
        for(var id:List.of(actor,student)) { jdbc.update("insert into auth.users(id) values(?)",id); jdbc.update("insert into profiles(id,full_name) values(?,?)",id,id.equals(student)?"An":"Zoom test admin"); }
        jdbc.update("insert into student_profiles(user_id,student_code) values(?,?)",student,"ZOOM-"+student);
        jdbc.update("insert into courses(id,code,name,capacity,starts_on,skill_pair,total_sessions) values(?,?,?,10,current_date,'LISTENING_READING',1)",course,"ZOOM-"+course,"Zoom test");
        jdbc.update("insert into course_sessions(id,course_id,session_no,starts_at,ends_at) values(?,?,1,'2026-12-01T19:00:00+07','2026-12-01T20:00:00+07')",session,course);
        jdbc.update("insert into enrollments(course_id,student_id,status) values(?,?,'ACTIVE')",course,student);
        base="/api/v1/admin/courses/"+course+"/attendance/sessions/"+session+"/zoom";
        when(zoom.collect(anyString())).thenReturn(ZoomFileParser.parse("19:00:01 From An to Everyone: answer\n19:00:02 From An to Teacher: must-not-persist", "Name,Join Time,Leave Time\nAn,2026-12-01T12:00:00Z,2026-12-01T13:00:00Z",ZoneId.of("UTC")));
    }
    @AfterEach void clean() {
        jdbc.update("delete from zoom_attendance_sync_jobs where meeting_uuid=?",occurrence);
        jdbc.update("delete from enrollments where course_id=?",course);
        jdbc.update("delete from courses where id=?",course);
        for(var id:List.of(student,actor)) { jdbc.update("delete from profiles where id=?",id); jdbc.update("delete from auth.users where id=?",id); }
    }
    org.springframework.test.web.servlet.request.RequestPostProcessor admin() { return jwt().jwt(j->j.subject(actor.toString())).authorities(new SimpleGrantedAuthority("admin")); }
    String hmac(String text) throws Exception { var m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec("test-webhook".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return HexFormat.of().formatHex(m.doFinal(text.getBytes(StandardCharsets.UTF_8))); }
    String event() throws Exception { return json.writeValueAsString(Map.of("event","recording.completed","payload",Map.of("account_id","test-account","object",Map.of("id",meetingId,"uuid",occurrence,"start_time","2026-12-01T12:00:00Z")),"download_token","must-not-store-token")); }
    void deliver(String body) throws Exception { String t=Long.toString(Instant.now().getEpochSecond()); mvc.perform(post("/api/v1/webhooks/zoom").contentType("application/json").content(body).header("x-zm-request-timestamp",t).header("x-zm-signature","v0="+hmac("v0:"+t+":"+body))).andExpect(status().isOk()); }
    void link(String uuid) throws Exception { var body=new HashMap<String,Object>();body.put("meetingId",meetingId);body.put("meetingUuid",uuid);mvc.perform(put(base+"/link").with(admin()).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isOk()); }
    String jobId() { return jdbc.queryForObject("select id::text from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence); }
    @Test void signedWebhookCollectsOnceAndReusesTheExistingPreviewAndDraftImport() throws Exception {
        link(null); deliver(event()); deliver(event()); worker.runOnce(); worker.runOnce();
        verify(zoom,times(1)).collect(occurrence);
        assertThat(jdbc.queryForObject("select count(*) from attendance_records where session_id=? and participant_id is not null",Integer.class,session)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select actor_id from attendance_sheet_audits where sheet_id=(select id from attendance_sheets where session_id=?) and action='DRAFT_SAVED'",UUID.class,session)).isNull();
        assertThat(jdbc.queryForObject("select evidence::text from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence)).doesNotContain("must-not-persist","must-not-store-token","answer");
        String job=jobId();
        mvc.perform(get(base).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.jobs[0].status").value("READY"));
        var preview=mvc.perform(post(base+"/jobs/"+job+"/preview").with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].interactionCount").value(1)).andReturn();
        var p=json.readTree(preview.getResponse().getContentAsString(StandardCharsets.UTF_8));
        // Automatic rows do not consume the manual review of unmatched participants.
        assertThat(p.path("alreadyImported").asBoolean()).isFalse();
        mvc.perform(get("/api/v1/admin/courses/"+course+"/attendance/sessions/"+session).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.students[0].source").value("ZOOM")).andExpect(jsonPath("$.session.sheetStatus").value("DRAFT"));
        assertThat(jdbc.queryForObject("select source from attendance_imports where session_id=?",String.class,session)).isEqualTo("zoom_api");
        String request=json.writeValueAsString(Map.of("fingerprint",p.path("fingerprint").asText(),"choices",List.of(Map.of("key","0","studentId",student,"status","PENDING"))));
        mvc.perform(post(base+"/jobs/"+job+"/confirm").with(admin()).contentType("application/json").content(request)).andExpect(status().isConflict());
    }
    @Test void unmappedOccurrenceWaitsForExplicitLinkAndFailuresCanRetry() throws Exception {
        deliver(event()); worker.runOnce(); verifyNoInteractions(zoom);
        assertThat(jdbc.queryForObject("select status from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence)).isEqualTo("NEEDS_MAPPING");
        link(occurrence);
        when(zoom.collect(occurrence)).thenThrow(new ZoomApiClient.Failure("ZOOM_RATE_LIMIT",true)); worker.runOnce();
        assertThat(jdbc.queryForObject("select status from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence)).isEqualTo("RETRY");
        mvc.perform(post(base+"/jobs/"+jobId()+"/retry").with(admin())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select status from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence)).isEqualTo("QUEUED");
    }
    @Test void readyCloudDataCanAutomaticallyFillTheDraft() throws Exception {
        link(occurrence); deliver(event().replace("recording.completed", "meeting.ended")); worker.runOnce();
        mvc.perform(get(base).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.jobs[0].autoDraftedAt").isNotEmpty());
        assertThat(jdbc.queryForObject("select auto_drafted_at is not null from zoom_attendance_sync_jobs where meeting_uuid=?",Boolean.class,occurrence)).isTrue();
        assertThat(jdbc.queryForObject("select source from attendance_imports where session_id=?",String.class,session)).isEqualTo("zoom_api");
    }
    @Test void teacherCanMatchRemainingNamesAfterAutomaticRowsHaveAlreadyBeenImported() throws Exception {
        jdbc.update("insert into student_profiles(user_id,student_code) values(?,?)",actor,"REVIEW-"+actor);
        jdbc.update("insert into enrollments(course_id,student_id,status) values(?,?,'ACTIVE')",course,actor);
        when(zoom.collect(occurrence)).thenReturn(ZoomFileParser.parse(null,
                "Name,Join Time,Leave Time\nAn,2026-12-01T12:00:00Z,2026-12-01T13:00:00Z\nNickname,2026-12-01T12:00:00Z,2026-12-01T13:00:00Z",ZoneId.of("UTC")));
        link(occurrence); deliver(event().replace("recording.completed", "meeting.ended")); worker.runOnce();
        String job=jobId();
        var preview=json.readTree(mvc.perform(post(base+"/jobs/"+job+"/preview").with(admin())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(preview.path("alreadyImported").asBoolean()).isFalse();
        var skipped=new HashMap<String,Object>(); skipped.put("key","0");skipped.put("studentId",null);skipped.put("status","PENDING");
        String request=json.writeValueAsString(Map.of("fingerprint",preview.path("fingerprint").asText(),"choices",List.of(skipped,Map.of("key","1","studentId",actor,"status","PRESENT"))));
        mvc.perform(post(base+"/jobs/"+job+"/confirm").with(admin()).contentType("application/json").content(request)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from attendance_records where session_id=? and participant_id is not null",Integer.class,session)).isEqualTo(2);
    }
    @Test void validatesChallengesAndRejectsUnsignedStaleAndWrongAccountEvents() throws Exception {
        String challenge="{\"event\":\"endpoint.url_validation\",\"payload\":{\"plainToken\":\"synthetic-challenge\"}}";
        String t=Long.toString(Instant.now().getEpochSecond());
        mvc.perform(post("/api/v1/webhooks/zoom").contentType("application/json").content(challenge).header("x-zm-request-timestamp",t).header("x-zm-signature","v0="+hmac("v0:"+t+":"+challenge))).andExpect(status().isOk()).andExpect(jsonPath("$.encryptedToken").value(hmac("synthetic-challenge")));
        mvc.perform(post("/api/v1/webhooks/zoom").contentType("application/json").content(event())).andExpect(status().isUnauthorized());
        String stale=Long.toString(Instant.now().getEpochSecond()-600), body=event();
        mvc.perform(post("/api/v1/webhooks/zoom").contentType("application/json").content(body).header("x-zm-request-timestamp",stale).header("x-zm-signature","v0="+hmac("v0:"+stale+":"+body))).andExpect(status().isUnauthorized());
        body=event().replace("test-account","other-account");
        mvc.perform(post("/api/v1/webhooks/zoom").contentType("application/json").content(body).header("x-zm-request-timestamp",t).header("x-zm-signature","v0="+hmac("v0:"+t+":"+body))).andExpect(status().isUnauthorized());
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).with(jwt().authorities(new SimpleGrantedAuthority("teacher")))).andExpect(status().isForbidden());
    }
    @Test void ambiguousRecurringMeetingNeedsUuidAndExpiredClaimsAreRecoverable() throws Exception {
        link(null);
        jdbc.update("insert into course_sessions(id,course_id,session_no,starts_at,ends_at,zoom_meeting_id) values(?,?,2,'2026-12-01T19:05:00+07','2026-12-01T20:05:00+07',?)",UUID.randomUUID(),course,meetingId);
        deliver(event()); worker.runOnce(); verifyNoInteractions(zoom);
        assertThat(jdbc.queryForObject("select status from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence)).isEqualTo("NEEDS_MAPPING");
        link(occurrence);
        jdbc.update("update zoom_attendance_sync_jobs set status='PROCESSING',attempts=1,lease_token=?,next_attempt_at=now()-interval '1 minute' where meeting_uuid=?",UUID.randomUUID(),occurrence);
        worker.runOnce();
        assertThat(jdbc.queryForObject("select status from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence)).isEqualTo("READY");
        assertThat(jdbc.queryForObject("select attempts from zoom_attendance_sync_jobs where meeting_uuid=?",Integer.class,occurrence)).isEqualTo(2);
        verify(zoom).collect(occurrence);
    }
    @Test void changingAnExplicitBindingCancelsAnInFlightLease() throws Exception {
        deliver(event()); var claim=store.claim().orElseThrow();
        link(occurrence);
        store.complete(claim,session,ZoomFileParser.parse("19:00:01 From An to Everyone: old result",null,ZoneId.of("UTC")));
        assertThat(jdbc.queryForObject("select status from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence)).isEqualTo("QUEUED");
        worker.runOnce();
        assertThat(jdbc.queryForObject("select status from zoom_attendance_sync_jobs where meeting_uuid=?",String.class,occurrence)).isEqualTo("READY");
    }
}
