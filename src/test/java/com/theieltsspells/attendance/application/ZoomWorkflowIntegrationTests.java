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
        "ZOOM_SETTINGS_KEY=zoom-test-encryption-key-at-least-32-characters","app.zoom.host-id=teacher@example.test","app.zoom.enabled=true","app.zoom.mode=CLOUD","app.zoom.worker-enabled=false","app.zoom.account-id=test-account","app.zoom.client-id=test-client","app.zoom.client-secret=test-secret","app.zoom.webhook-secret=test-webhook"})
@AutoConfigureMockMvc
class ZoomWorkflowIntegrationTests {
    static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) {
        POSTGRES.start(); r.add("spring.datasource.url",POSTGRES::getJdbcUrl); r.add("spring.datasource.username",POSTGRES::getUsername); r.add("spring.datasource.password",POSTGRES::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @MockitoBean ZoomApiClient zoom;
    UUID actor,course,session;
    String base;
    @BeforeEach void seed() {
        actor=UUID.randomUUID();course=UUID.randomUUID();session=UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)",actor);
        jdbc.update("insert into profiles(id,full_name) values(?,'Zoom admin')",actor);
        jdbc.update("insert into courses(id,code,name,capacity,starts_on,skill_pair,total_sessions) values(?,?,?,10,current_date,'LISTENING_READING',1)",course,"ROOM-"+course,"Room test");
        jdbc.update("insert into course_sessions(id,course_id,session_no,starts_at,ends_at) values(?,?,1,now()+interval '1 day',now()+interval '1 day 1 hour')",session,course);
        base="/api/v1/admin/courses/"+course+"/attendance/sessions/"+session+"/zoom";
    }
    @AfterEach void clean() {
        jdbc.update("delete from zoom_connection_settings");
        jdbc.update("delete from courses where id=?",course);
        jdbc.update("delete from profiles where id=?",actor);jdbc.update("delete from auth.users where id=?",actor);
    }
    org.springframework.test.web.servlet.request.RequestPostProcessor admin() { return jwt().jwt(j->j.subject(actor.toString())).authorities(new SimpleGrantedAuthority("admin")); }
    @Test void createsOneRoomPersistsTheJoinLinkAndReturnsHostLinksOnlyToAuthorizedStaff() throws Exception {
        when(zoom.createMeeting(anyString(),any(),anyLong())).thenReturn(new ZoomApiClient.Meeting("12345678901","https://zoom.us/j/12345678901"));
        mvc.perform(post(base+"/room").with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.meetingId").value("12345678901"));
        mvc.perform(post(base+"/room").with(admin())).andExpect(status().isOk());
        verify(zoom,times(1)).createMeeting(anyString(),any(),eq(60L));
        assertThat(jdbc.queryForObject("select zoom_url from course_sessions where id=?",String.class,session)).isEqualTo("https://zoom.us/j/12345678901");
        when(zoom.startMeeting("12345678901")).thenReturn("https://zoom.us/s/12345678901?zak=synthetic");
        mvc.perform(post(base+"/start").with(admin())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(post(base+"/start").with(jwt().authorities(new SimpleGrantedAuthority("student")))) .andExpect(status().isForbidden());
        mvc.perform(post(base+"/room").with(jwt().authorities(new SimpleGrantedAuthority("teacher")))) .andExpect(status().isForbidden());
    }
    @Test void ambiguousProviderFailureKeepsReservationAndNeverRetriesCreatingAnotherRoom() throws Exception {
        when(zoom.createMeeting(anyString(),any(),anyLong())).thenThrow(new ZoomApiClient.Failure("ZOOM_UNAVAILABLE",true));
        mvc.perform(post(base+"/room").with(admin())).andExpect(status().isUnprocessableEntity());
        mvc.perform(post(base+"/room").with(admin())).andExpect(status().isConflict());
        verify(zoom,times(1)).createMeeting(anyString(),any(),anyLong());
        assertThat(jdbc.queryForObject("select state from zoom_session_rooms where session_id=?",String.class,session)).isEqualTo("NEEDS_REVIEW");
    }
    @Test void adminSettingsAreEncryptedAndSecretsNeverAppearInReadResponses() throws Exception {
        String request=json.writeValueAsString(Map.of("enabled",true,"mode","BASIC","accountId","test-account","clientId","test-client","clientSecret","synthetic-client-secret","webhookSecret","synthetic-webhook-secret","hostId","teacher@example.test"));
        var response=mvc.perform(put("/api/v1/admin/settings/zoom").with(admin()).contentType("application/json").content(request)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("synthetic-client-secret","synthetic-webhook-secret");
        assertThat(jdbc.queryForObject("select encrypted_settings from zoom_connection_settings",String.class)).doesNotContain("synthetic","teacher@example.test");
        mvc.perform(get("/api/v1/admin/settings/zoom").with(jwt().authorities(new SimpleGrantedAuthority("manager")))) .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/settings/zoom")).andExpect(status().isUnauthorized());
    }
}
