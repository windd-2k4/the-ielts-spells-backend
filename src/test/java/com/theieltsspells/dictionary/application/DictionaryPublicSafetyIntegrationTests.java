package com.theieltsspells.dictionary.application;

import com.theieltsspells.NonFinancialIntegrationApplication;
import com.theieltsspells.dictionary.infrastructure.DictionaryProperties;
import com.theieltsspells.dictionary.infrastructure.LibreTranslateClient;
import com.theieltsspells.shared.ai.AiProviderRouter;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ContextConfiguration(classes=NonFinancialIntegrationApplication.class)
@SpringBootTest(properties={"spring.config.import=","app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false"})
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class DictionaryPublicSafetyIntegrationTests {
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        DB.start(); registry.add("spring.datasource.url",DB::getJdbcUrl);
        registry.add("spring.datasource.username",DB::getUsername);registry.add("spring.datasource.password",DB::getPassword);
    }
    @AfterAll static void stop() { DB.stop(); }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DictionaryProperties properties;
    @MockitoBean AiProviderRouter router;
    @MockitoBean LibreTranslateClient libre;
    static final String TEXT="{\"text\":\"A resilient community\",\"sourceLang\":\"en\",\"targetLang\":\"vi\",\"includeIeltsTip\":false}";

    @BeforeEach void seed() {
        properties.setPublicAiFallbackEnabled(false); properties.setPublicOnlineEnabled(true);
        jdbc.update("insert into dictionary_entries(direction,headword,headword_lower,normalized_headword,summary) values ('EN_VI','phase7word','phase7word','phase7word','Authored local meaning') on conflict do nothing");
    }

    @Test void anonymousDatabaseLookupWorksButAMissCannotSpendSystemInference() throws Exception {
        mvc.perform(get("/api/v1/dictionary/lookup").param("word","phase7word"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary").value("Authored local meaning"));
        mvc.perform(get("/api/v1/dictionary/lookup").param("word","phase7absentword")).andExpect(status().isNotFound());
        verifyNoInteractions(router,libre);
    }

    @Test void publicInputBoundsRejectBeforeAnyNetworkFallback() throws Exception {
        mvc.perform(get("/api/v1/dictionary/lookup").param("word","x".repeat(121)))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DICTIONARY_INPUT_TOO_LARGE"));
        mvc.perform(get("/api/v1/dictionary/suggest").param("q","x".repeat(121))).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/dictionary/translate").contentType("application/json")
                .content("{\"text\":\""+"x".repeat(3001)+"\"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(router,libre);
    }

    @Test void unavailableTranslationHasOneExternalAttemptAndNoFakeGuestOrLlmFallback() throws Exception {
        int before=jdbc.queryForObject("select count(*) from profiles",Integer.class);
        when(libre.translate(anyString(),anyString(),anyString())).thenReturn(Optional.empty());
        mvc.perform(post("/api/v1/dictionary/translate").contentType("application/json").content(TEXT))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("TRANSLATION_UNAVAILABLE"));
        verify(libre,times(1)).translate(anyString(),anyString(),anyString());verifyNoInteractions(router);
        assertThat(jdbc.queryForObject("select count(*) from profiles",Integer.class)).isEqualTo(before);
    }

    @Test void tipRequestCanUseLibreOnceWithoutInventingAnIeltsTip() throws Exception {
        when(libre.translate(anyString(),anyString(),anyString())).thenReturn(Optional.of("Cộng đồng kiên cường"));
        mvc.perform(post("/api/v1/dictionary/translate").contentType("application/json").content(TEXT.replace("false","true")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.provider").value("LIBRETRANSLATE"))
                .andExpect(jsonPath("$.ieltsTip").doesNotExist());
        verify(libre,times(1)).translate(anyString(),anyString(),anyString());verifyNoInteractions(router);
    }

    @Test void disablingNetworkDoesNotDisableTheLocalDictionary() throws Exception {
        properties.setPublicOnlineEnabled(false);
        try {
            mvc.perform(get("/api/v1/dictionary/lookup").param("word","phase7word")).andExpect(status().isOk());
            mvc.perform(post("/api/v1/dictionary/translate").contentType("application/json").content(TEXT))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("DICTIONARY_ONLINE_DISABLED"));
            verifyNoInteractions(router,libre);
        } finally { properties.setPublicOnlineEnabled(true); }
    }
}
