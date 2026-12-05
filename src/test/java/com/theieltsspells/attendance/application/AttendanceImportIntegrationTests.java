package com.theieltsspells.attendance.application;

import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(properties={"spring.config.import=", "app.dictionary.seed-on-startup=false", "app.speech.warmup-enabled=false", "app.writing-evaluation.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class AttendanceImportIntegrationTests {
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        var url = System.getProperty("attendance.test.jdbc-url");
        if (url == null) { POSTGRES.start(); r.add("spring.datasource.url", POSTGRES::getJdbcUrl); r.add("spring.datasource.username", POSTGRES::getUsername); r.add("spring.datasource.password", POSTGRES::getPassword); }
        else { r.add("spring.datasource.url", () -> url); r.add("spring.datasource.username", () -> "consultation_test"); r.add("spring.datasource.password", () -> ""); }
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    UUID actor, course, session, an, binh;
    String base, sheet;
    @BeforeEach void seed() {
        actor = person("Teacher", false); an = person("An", true); binh = person("Bình", true);
        course = UUID.randomUUID(); session = UUID.randomUUID();
        jdbc.update("insert into courses(id,code,name,capacity,starts_on,skill_pair,total_sessions) values(?,?,?,10,current_date,'LISTENING_READING',1)", course, "IMPORT-"+course, "Import test");
        jdbc.update("insert into course_sessions(id,course_id,session_no,starts_at,ends_at) values(?,?,1,'2026-12-01T19:00:00+07','2026-12-01T20:00:00+07')", session, course);
        for (var student : List.of(an, binh)) jdbc.update("insert into enrollments(course_id,student_id,status) values(?,?,'ACTIVE')", course, student);
        base = "/api/v1/admin/courses/"+course+"/attendance"; sheet = base+"/sessions/"+session;
    }
    UUID person(String name, boolean student) {
        var id=UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)",id);
        jdbc.update("insert into profiles(id,full_name,email) values(?,?,?)",id,name,id+"@example.test");
        if(student) jdbc.update("insert into student_profiles(user_id,student_code) values(?,?)",id,"S-"+id);
        return id;
    }
    org.springframework.test.web.servlet.request.RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject(actor.toString())).authorities(new SimpleGrantedAuthority("admin"));
    }
    MockMultipartFile chat() { return file("chat","meeting.txt","19:00:01 From An to Everyone: A\nexplanation\n19:00:02 From An to Everyone: B\n19:00:03 From Guest to Everyone: hi"); }
    MockMultipartFile file(String part,String name,String text) { return new MockMultipartFile(part,name,"text/plain",text.getBytes(StandardCharsets.UTF_8)); }
    JsonNode preview() throws Exception {
        return json.readTree(mvc.perform(multipart(sheet+"/imports/preview").file(chat()).with(admin())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    MockMultipartFile request(JsonNode preview) throws Exception {
        return new MockMultipartFile("request","request.json","application/json", json.writeValueAsBytes(Map.of("fingerprint",preview.path("fingerprint").asText(),"choices",List.of(Map.of("key","0","studentId",an,"status","PENDING")))));
    }
    @Test void importsDraftWithoutDoublingOrChangingSilentStudentsAndProtectsLockedSheets() throws Exception {
        var p=preview();
        assertThat(p.path("rules").path("confirmed").asBoolean()).isFalse();
        assertThat(p.path("rows").get(0).path("interactionCount").asInt()).isEqualTo(2);
        assertThat(p.path("rows").get(0).path("suggestedStatus").asText()).isEqualTo("PENDING");
        mvc.perform(multipart(sheet+"/imports/confirm").file(chat()).file(request(p)).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.session.sheetStatus").value("DRAFT"));
        assertThat(jdbc.queryForObject("select interaction_count from attendance_records where session_id=? and student_id=?",Integer.class,session,an)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select match_method from attendance_records where session_id=? and student_id=?",String.class,session,an)).isEqualTo("zoom_file");
        assertThat(jdbc.queryForObject("select status::text from attendance_records where session_id=? and student_id=?",String.class,session,binh)).isEqualTo("PENDING");
        var again=preview(); assertThat(again.path("alreadyImported").asBoolean()).isTrue();
        mvc.perform(multipart(sheet+"/imports/confirm").file(chat()).file(request(again)).with(admin())).andExpect(status().isConflict());
        String entries=json.writeValueAsString(Map.of("entries",List.of(Map.of("studentId",an,"status","PRESENT","interactionCount",2),Map.of("studentId",binh,"status","EXCUSED","interactionCount",0))));
        mvc.perform(put(sheet).contentType("application/json").content(entries).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.session.sheetStatus").value("LOCKED")).andExpect(jsonPath("$.session.attendanceRate").value(100.0));
        mvc.perform(put(sheet).contentType("application/json").content(entries).with(admin())).andExpect(status().isUnprocessableEntity());
        mvc.perform(post(sheet+"/reopen").contentType("application/json").content("{\"reason\":\"Sửa kết quả\"}").with(admin())).andExpect(status().isOk());
        mvc.perform(put(sheet+"/draft").contentType("application/json").content(entries).with(admin())).andExpect(status().isOk());
    }
    @Test void rejectsStalePreviewAndUnauthorizedUploads() throws Exception {
        var p=preview();
        mvc.perform(put(sheet+"/draft").with(admin()).contentType("application/json").content(json.writeValueAsString(Map.of("entries",List.of(Map.of("studentId",an,"status","PENDING","interactionCount",9)))))).andExpect(status().isOk());
        mvc.perform(multipart(sheet+"/imports/confirm").file(chat()).file(request(p)).with(admin())).andExpect(status().isConflict());
        var fresh=preview();
        mvc.perform(multipart(sheet+"/imports/confirm").file(chat()).file(request(fresh)).with(admin())).andExpect(status().isConflict());
        mvc.perform(multipart(sheet+"/imports/preview").file(chat())).andExpect(status().isUnauthorized());
        mvc.perform(multipart(sheet+"/imports/preview").file(chat()).with(jwt().jwt(j -> j.subject(actor.toString())).authorities(new SimpleGrantedAuthority("teacher")))).andExpect(status().isForbidden());
        mvc.perform(multipart(sheet+"/imports/preview").file(file("chat","malware.exe","data")).with(admin())).andExpect(status().isUnprocessableEntity());
    }
    @Test void storesConfirmedRulesAndUsesUnionOfParticipantIntervals() throws Exception {
        mvc.perform(put(base+"/rules").with(admin()).contentType("application/json").content("{\"minimumAttendancePercent\":80,\"lateMinutes\":10,\"earlyLeaveMinutes\":10,\"timeZone\":\"Asia/Ho_Chi_Minh\",\"confirmed\":true}")).andExpect(status().isOk());
        var csv=file("participants","participants.csv","Name,Join Time,Leave Time\nAn,12/1/2026 19:00:00,12/1/2026 19:50:00\nAn,12/1/2026 19:40:00,12/1/2026 20:00:00");
        var result = mvc.perform(multipart(sheet+"/imports/preview").file(csv).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].durationSeconds").value(3600)).andExpect(jsonPath("$.rows[0].suggestedStatus").value("PRESENT")).andReturn();
        var p = json.readTree(result.getResponse().getContentAsString());
        mvc.perform(multipart(sheet+"/imports/confirm").file(csv).file(request(p)).with(admin())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select duration_seconds from attendance_records where session_id=? and student_id=?", Integer.class, session, an)).isEqualTo(3600);
    }
    @Test void twoFilesCanAutomaticallyFillUniquelyMatchedStudents() throws Exception {
        mvc.perform(put(base+"/rules").with(admin()).contentType("application/json").content("{\"minimumAttendancePercent\":80,\"lateMinutes\":10,\"earlyLeaveMinutes\":10,\"timeZone\":\"Asia/Ho_Chi_Minh\",\"confirmed\":true}")).andExpect(status().isOk());
        var csv=file("participants","participants.csv","Name,Join Time,Leave Time\nAn,12/1/2026 19:00:00,12/1/2026 20:00:00");
        mvc.perform(multipart(sheet+"/imports/auto-draft").file(chat()).file(csv).with(admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.students[?(@.studentId == '"+an+"')].status").value("PRESENT"));
        assertThat(jdbc.queryForObject("select match_method from attendance_records where session_id=? and student_id=?",String.class,session,an)).isEqualTo("zoom_file");
    }
    @Test void mergesAliasesOfOneStudentWithoutDoubleCountingTime() throws Exception {
        var csv=file("participants","aliases.csv","Name,Join Time,Leave Time\nAn,12/1/2026 19:00:00,12/1/2026 19:50:00\nAn phone,12/1/2026 19:40:00,12/1/2026 20:00:00");
        var chat=file("chat","aliases.txt","19:00:01 From An to Everyone: A\n19:40:01 From An phone to Everyone: B");
        var result=mvc.perform(multipart(sheet+"/imports/preview").file(csv).file(chat).with(admin())).andExpect(status().isOk()).andReturn();
        var p=json.readTree(result.getResponse().getContentAsString());
        var confirm = new MockMultipartFile("request","request.json","application/json",json.writeValueAsBytes(Map.of("fingerprint",p.path("fingerprint").asText(),"choices",List.of(Map.of("key","0","studentId",an,"status","PENDING"),Map.of("key","1","studentId",an,"status","PENDING")))));
        mvc.perform(multipart(sheet+"/imports/confirm").file(csv).file(chat).file(confirm).with(admin())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select duration_seconds from attendance_records where session_id=? and student_id=?",Integer.class,session,an)).isEqualTo(3600);
        assertThat(jdbc.queryForObject("select interaction_count from attendance_records where session_id=? and student_id=?",Integer.class,session,an)).isEqualTo(2);
    }
    @Test void rulesTableIsNotAccessibleToDirectSupabaseClients() {
        assertThat(jdbc.queryForObject("select relrowsecurity from pg_class where oid='public.attendance_rules'::regclass",Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select has_table_privilege('anon','public.attendance_rules','SELECT')",Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("select has_table_privilege('authenticated','public.attendance_rules','INSERT')",Boolean.class)).isFalse();
    }
}
