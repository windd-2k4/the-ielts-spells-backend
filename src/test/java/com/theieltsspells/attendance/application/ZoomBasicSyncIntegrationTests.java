package com.theieltsspells.attendance.application;

import com.fasterxml.jackson.databind.*;
import com.theieltsspells.attendance.infrastructure.zoom.ZoomApiClient;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"spring.config.import=","app.dictionary.seed-on-startup=false","app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false",
        "app.zoom.enabled=true","app.zoom.mode=BASIC","app.zoom.worker-enabled=false","app.zoom.account-id=basic-test-account","app.zoom.webhook-secret=basic-test-secret"})
@AutoConfigureMockMvc
class ZoomBasicSyncIntegrationTests {
    static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) {
        var url=System.getProperty("attendance.test.jdbc-url");
        if(url==null) { POSTGRES.start(); r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword); }
        else {r.add("spring.datasource.url",()->url);r.add("spring.datasource.username",()->"consultation_test");r.add("spring.datasource.password",()->"");}
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired ZoomSyncWorker worker;
    @Autowired ZoomBasicSyncService basicSync;
    @MockitoBean ZoomApiClient cloud;
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    UUID actor,student,course,session;
    String occurrence,base;
    final String meetingId="12345678901",start="2026-11-30T12:00:00Z",end="2026-11-30T13:00:00Z";
    @BeforeEach void seed() {
        actor=UUID.randomUUID();student=UUID.randomUUID();course=UUID.randomUUID();session=UUID.randomUUID();occurrence=UUID.randomUUID().toString();
        for(var id:List.of(actor,student)) {jdbc.update("insert into auth.users(id) values(?)",id);jdbc.update("insert into profiles(id,full_name) values(?,?)",id,id.equals(student)?"An":"Basic test admin");}
        jdbc.update("insert into student_profiles(user_id,student_code) values(?,?)",student,"BASIC-"+student);
        jdbc.update("insert into courses(id,code,name,capacity,starts_on,skill_pair,total_sessions) values(?,?,?,10,current_date,'LISTENING_READING',1)",course,"BASIC-"+course,"Basic test");
        jdbc.update("insert into course_sessions(id,course_id,session_no,starts_at,ends_at,zoom_meeting_id) values(?,?,1,?::timestamptz,?::timestamptz,?)",session,course,start,end,meetingId);
        jdbc.update("insert into enrollments(course_id,student_id,status) values(?,?,'ACTIVE')",course,student);
        base="/api/v1/admin/courses/"+course+"/attendance/sessions/"+session+"/zoom";
    }
    @AfterEach void clean() {
        jdbc.update("delete from zoom_attendance_sync_jobs where meeting_uuid=?",occurrence);
        jdbc.update("delete from enrollments where course_id=?",course);jdbc.update("delete from courses where id=?",course);
        for(var id:List.of(student,actor)) {jdbc.update("delete from profiles where id=?",id);jdbc.update("delete from auth.users where id=?",id);}
    }
    org.springframework.test.web.servlet.request.RequestPostProcessor admin() {return jwt().jwt(j->j.subject(actor.toString())).authorities(new SimpleGrantedAuthority("admin"));}
    String signed(String raw,String ts) throws Exception {var m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec("basic-test-secret".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return "v0="+HexFormat.of().formatHex(m.doFinal(("v0:"+ts+":"+raw).getBytes(StandardCharsets.UTF_8)));}
    String event(String type,String key,String at) throws Exception {
        var object=new LinkedHashMap<String,Object>();object.put("id",meetingId);object.put("uuid",occurrence);object.put("start_time",start);
        if(type.equals("meeting.ended")) object.put("end_time",at);
        if(type.startsWith("meeting.participant_")) object.put("participant",Map.of("participant_uuid",key,"user_name","An",type.endsWith("joined")?"join_time":"leave_time",at));
        return json.writeValueAsString(Map.of("event",type,"event_ts",Instant.now().toEpochMilli(),"payload",Map.of("account_id","basic-test-account","object",object)));
    }
    void deliver(String type,String key,String at) throws Exception {String raw=event(type,key,at),ts=Long.toString(Instant.now().getEpochSecond());mvc.perform(post("/api/v1/webhooks/zoom").contentType("application/json").content(raw).header("x-zm-request-timestamp",ts).header("x-zm-signature",signed(raw,ts))).andExpect(status().isOk());}
    UUID job() {return jdbc.queryForObject("select id from zoom_attendance_sync_jobs where meeting_uuid=?",UUID.class,occurrence);}
    String ticket() throws Exception {return json.readTree(mvc.perform(post(base+"/jobs/"+job()+"/local-chat-ticket").with(admin())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("token").asText();}
    String chat() {return "{\"people\":[{\"name\":\"An\",\"messages\":2}],\"privateMessages\":1}";}
    void completeMeeting() throws Exception {
        // Intentionally out of delivery order, with a duplicate and a reconnect.
        deliver("meeting.participant_left","device-a","2026-11-30T12:30:00Z");
        deliver("meeting.participant_joined","device-a",start);
        deliver("meeting.participant_joined","device-a",start);
        deliver("meeting.participant_joined","device-a","2026-11-30T12:35:00Z");
        deliver("meeting.participant_left","device-a",end);
        deliver("meeting.ended","",end);
    }
    @Test void attendanceIsDraftedWithoutChatAndLaterChatNeverOverwritesTheDraft() throws Exception {
        completeMeeting();
        basicSync.draftSettled();
        assertThat(jdbc.queryForObject("select duration_seconds from attendance_records where session_id=? and student_id=?",Integer.class,session,student)).isEqualTo(3300);
        assertThat(jdbc.queryForObject("select chat_evidence is null from zoom_attendance_sync_jobs where id=?",Boolean.class,job())).isTrue();
        basicSync.draftSettled();
        assertThat(jdbc.queryForObject("select count(*) from attendance_imports where session_id=?",Integer.class,session)).isEqualTo(1);
        String token = ticket();
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat())).andExpect(status().isOk()).andExpect(jsonPath("$.draftedStudents").value(0));
        assertThat(jdbc.queryForObject("select interaction_count from attendance_records where session_id=? and student_id=?",Integer.class,session,student)).isZero();
        assertThat(jdbc.queryForObject("select chat_evidence is not null from zoom_attendance_sync_jobs where id=?",Boolean.class,job())).isTrue();
    }
    @Test void unmatchableJobsDoNotStarveLaterSessionsAndNewEvidenceCanRetryThem() throws Exception {
        jdbc.update("update profiles set full_name='Different student' where id=?",student);
        completeMeeting(); basicSync.draftSettled(); basicSync.draftSettled();
        assertThat(jdbc.queryForObject("select auto_draft_attempted_at is not null from zoom_attendance_sync_jobs where id=?",Boolean.class,job())).isTrue();
        assertThat(jdbc.queryForObject("select auto_drafted_at is null from zoom_attendance_sync_jobs where id=?",Boolean.class,job())).isTrue();
        jdbc.update("update profiles set full_name='An' where id=?",student);
        deliver("meeting.participant_joined","device-a","2026-11-30T12:31:00Z");
        deliver("meeting.participant_left","device-a","2026-11-30T12:34:00Z");
        basicSync.draftSettled();
        assertThat(jdbc.queryForObject("select count(*) from attendance_records where session_id=? and participant_id is not null",Integer.class,session)).isEqualTo(1);
    }
    @Test void basicWebhookAndScopedChatAutomaticallyFillOneDraftWithoutCloudOrDoubleCounting() throws Exception {
        completeMeeting();String token=ticket();
        // The test meeting is historical, so the real 60-second end-of-meeting grace period has passed.
        mvc.perform(get("/api/v1/webhooks/zoom/local-chat/status").header("X-Zoom-Sync-Token",token)).andExpect(status().isOk()).andExpect(jsonPath("$.canUpload").value(true));
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat())).andExpect(status().isOk()).andExpect(jsonPath("$.draftedStudents").value(1));
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat())).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true));
        assertThat(jdbc.queryForObject("select duration_seconds from attendance_records where session_id=? and student_id=?",Integer.class,session,student)).isEqualTo(3300);
        assertThat(jdbc.queryForObject("select interaction_count from attendance_records where session_id=? and student_id=?",Integer.class,session,student)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select status::text from attendance_records where session_id=? and student_id=?",String.class,session,student)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from attendance_imports where session_id=?",Integer.class,session)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from zoom_presence_events where job_id=?",Integer.class,job())).isEqualTo(4);
        assertThat(jdbc.queryForObject("select status from attendance_sheets where session_id=?",String.class,session)).isEqualTo("DRAFT");
        worker.runOnce();verifyNoInteractions(cloud);
        mvc.perform(get(base).with(admin())).andExpect(jsonPath("$.mode").value("BASIC")).andExpect(jsonPath("$.jobs[0].status").value("READY")).andExpect(jsonPath("$.jobs[0].source").value("BASIC"));
        assertThat(jdbc.queryForObject("select chat_evidence::text from zoom_attendance_sync_jobs where id=?",String.class,job())).doesNotContain("answer","private-body");
    }
    @Test void ticketsAreCourseScopedRevocableExpiringAndNeverStoredInPlainText() throws Exception {
        completeMeeting();String token=ticket();
        assertThat(jdbc.queryForObject("select token_hash from zoom_local_chat_tickets where job_id=?",String.class,job())).isNotEqualTo(token);
        mvc.perform(post(base+"/jobs/"+job()+"/local-chat-ticket").with(jwt().jwt(j->j.subject(student.toString())).authorities(new SimpleGrantedAuthority("student")))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/webhooks/zoom/local-chat/status").header("X-Zoom-Sync-Token","x".repeat(43))).andExpect(status().isUnauthorized());
        mvc.perform(delete(base+"/jobs/"+job()+"/local-chat-ticket").with(admin())).andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat())).andExpect(status().isUnauthorized());
        token=ticket();jdbc.update("update zoom_local_chat_tickets set expires_at=now()-interval '1 minute' where job_id=?",job());
        mvc.perform(get("/api/v1/webhooks/zoom/local-chat/status").header("X-Zoom-Sync-Token",token)).andExpect(status().isUnauthorized());
    }
    @Test void activeMeetingRejectsChatAndUnsignedOrWrongAccountEvents() throws Exception {
        deliver("meeting.started","",start);String token=ticket();
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat())).andExpect(status().isConflict());
        String raw=event("meeting.ended","",end),ts=Long.toString(Instant.now().getEpochSecond());
        mvc.perform(post("/api/v1/webhooks/zoom").contentType("application/json").content(raw)).andExpect(status().isUnauthorized());
        raw=raw.replace("basic-test-account","different-account");
        mvc.perform(post("/api/v1/webhooks/zoom").contentType("application/json").content(raw).header("x-zm-request-timestamp",ts).header("x-zm-signature",signed(raw,ts))).andExpect(status().isUnauthorized());
    }
    @Test void ambiguousNamesAndIncompletePresenceNeverInventDurationsOrAssignChat() throws Exception {
        deliver("meeting.participant_joined","device-a",start);
        deliver("meeting.participant_joined","device-b",start);
        deliver("meeting.ended","",end);
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",ticket()).content(chat())).andExpect(status().isOk()).andExpect(jsonPath("$.draftedStudents").value(0));
        assertThat(jdbc.queryForObject("select interaction_count from attendance_records where session_id=? and student_id=?",Integer.class,session,student)).isZero();
        assertThat(jdbc.queryForObject("select evidence::text from zoom_attendance_sync_jobs where id=?",String.class,job())).doesNotContain("2026-11-30T13:00:00");
    }
    @Test void lateEventsUpdateEvidenceWithoutOverwritingDraftAndLockedSheetCannotBeImported() throws Exception {
        completeMeeting();String token=ticket();
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat())).andExpect(status().isOk());
        deliver("meeting.participant_joined","device-a","2026-11-30T12:31:00Z");
        deliver("meeting.participant_left","device-a","2026-11-30T12:34:00Z");
        assertThat(jdbc.queryForObject("select duration_seconds from attendance_records where session_id=? and student_id=?",Integer.class,session,student)).isEqualTo(3300);
        assertThat(jdbc.queryForObject("select error_code from zoom_attendance_sync_jobs where id=?",String.class,job())).isEqualTo("BASIC_LATE_EVENT");
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat().replace("2}","3}"))).andExpect(status().isConflict());
    }
    @Test void ambiguousScheduleWaitsForManagerAndRebindDoesNotTriggerCloudDownload() throws Exception {
        jdbc.update("update course_sessions set zoom_meeting_id=null where id=?",session);
        deliver("meeting.started","",start);
        assertThat(jdbc.queryForObject("select status from zoom_attendance_sync_jobs where id=?",String.class,job())).isEqualTo("NEEDS_MAPPING");
        mvc.perform(put(base+"/link").with(admin()).contentType("application/json").content(json.writeValueAsString(Map.of("meetingId",meetingId,"meetingUuid",occurrence)))).andExpect(status().isOk()).andExpect(jsonPath("$.jobs[0].status").value("LIVE"));
        worker.runOnce();verifyNoInteractions(cloud);
    }
    @Test void companionReadsARealFolderFiltersPrivateChatAndUploadsThroughHttpIntoTheDraft() throws Exception {
        completeMeeting();
        var dir=java.nio.file.Files.createTempDirectory("zoom-basic-e2e-");
        var config=dir.resolve("connection.json");var chatFile=dir.resolve("meeting_saved_chat.txt");
        try {
            json.writeValue(config.toFile(),Map.of("apiUrl","http://127.0.0.1:"+port+"/api/v1","token",ticket(),"meetingUuid",occurrence,"meetingId",meetingId,"expiresAt",OffsetDateTime.now().plusHours(1).toString()));
            java.nio.file.Files.writeString(chatFile,"2026-12-03 19:00:01 From An to Everyone: answer-one\n2026-12-03 19:00:02 From An to Teacher: private-body\n2026-12-03 19:00:03 From An to Everyone: answer-two\n");
            var script=new org.springframework.core.io.ClassPathResource("zoom-basic/zoom_basic_sync.py").getFile().toPath();
            String wrapper="import runpy,json,sys;from pathlib import Path;m=runpy.run_path(sys.argv[1]);sys.exit(m['run'](json.loads(Path(sys.argv[2]).read_text()),sys.argv[3],allow_localhost=True,once=True,stable_seconds=0))";
            var process=new ProcessBuilder("python","-c",wrapper,script.toString(),config.toString(),dir.toString()).redirectErrorStream(true).start();
            assertThat(process.waitFor(30,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            String output=new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
            assertThat(process.exitValue()).withFailMessage("Companion failed: %s",output).isZero();
            assertThat(output).contains("dien nhap: 1").doesNotContain("private-body","answer-one");
            assertThat(jdbc.queryForObject("select interaction_count from attendance_records where session_id=? and student_id=?",Integer.class,session,student)).isEqualTo(2);
            assertThat(jdbc.queryForObject("select chat_evidence::text from zoom_attendance_sync_jobs where id=?",String.class,job())).doesNotContain("private-body","answer-one");
        } finally { java.nio.file.Files.deleteIfExists(config);java.nio.file.Files.deleteIfExists(chatFile);java.nio.file.Files.deleteIfExists(dir); }
    }
    @Test void manuallyEditedRowsAndLockedSheetsRemainProtected() throws Exception {
        completeMeeting();String token=ticket();
        mvc.perform(post("/api/v1/admin/courses/"+course+"/attendance/sessions/"+session+"/initialize").with(admin())).andExpect(status().isOk());
        jdbc.update("update attendance_records set interaction_count=9,updated_by=? where session_id=? and student_id=?",actor,session,student);
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat())).andExpect(status().isOk()).andExpect(jsonPath("$.draftedStudents").value(0));
        assertThat(jdbc.queryForObject("select interaction_count from attendance_records where session_id=? and student_id=?",Integer.class,session,student)).isEqualTo(9);
        jdbc.update("update attendance_sheets set status='LOCKED',locked_at=now(),locked_by=? where session_id=?",actor,session);
        mvc.perform(post("/api/v1/webhooks/zoom/local-chat").contentType("application/json").header("X-Zoom-Sync-Token",token).content(chat().replace("2}","3}"))).andExpect(status().isConflict());
    }
}
