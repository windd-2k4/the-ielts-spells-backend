package com.theieltsspells.admissions.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(properties = {"spring.config.import=", "app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false", "app.writing-evaluation.enabled=false"})
@AutoConfigureMockMvc
class ConsultationIntegrationTests {
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getProperty("consultation.test.jdbc-url");
        if (url == null) {
            POSTGRES.start();
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        } else {
            registry.add("spring.datasource.url", () -> url);
            registry.add("spring.datasource.username", () -> "consultation_test");
            registry.add("spring.datasource.password", () -> "");
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;

    private static final String BODY = """
            {"fullName":"  Nguyễn An  ","phone":"0901234567","email":null,
             "currentLevel":"3.0-5.0","targetBand":7.5,"interestedProgram":"foundation-lr",
             "notes":"  Học buổi tối  "}
            """;

    @Test
    void anonymousSubmissionIsPersistedAndVisibleOnlyToAdmissions() throws Exception {
        String response = mvc.perform(post("/api/v1/public/leads").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(mapper.readTree(response).path("id").asText());
        try {
            assertThat(jdbc.queryForObject("select notes from leads where id=?", String.class, id)).isEqualTo("Học buổi tối");
            mvc.perform(get("/api/v1/admin/leads")).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/v1/admin/leads").param("q", "0901234567")
                            .with(jwt().authorities(new SimpleGrantedAuthority("admissions"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(id.toString()))
                    .andExpect(jsonPath("$.content[0].fullName").value("Nguyễn An"))
                    .andExpect(jsonPath("$.content[0].status").value("NEW"))
                    .andExpect(jsonPath("$.content[0].currentBand").isEmpty())
                    .andExpect(jsonPath("$.content[0].currentLevel").value("3.0-5.0"))
                    .andExpect(jsonPath("$.content[0].interestedProgram").value("Khoá Xây nền LR - Đầu vào 4.0+ (12 buổi)"))
                    .andExpect(jsonPath("$.content[0].notes").value("Học buổi tối"));
        } finally { jdbc.update("delete from leads where id=?", id); }
    }

    @Test
    void invalidContactOrProgramIsRejectedBeforeSaving() throws Exception {
        Long before = jdbc.queryForObject("select count(*) from leads", Long.class);
        mvc.perform(post("/api/v1/public/leads").contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("0901234567", "invalid"))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/public/leads").contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("foundation-lr", "unknown"))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from leads", Long.class)).isEqualTo(before);
    }
}
