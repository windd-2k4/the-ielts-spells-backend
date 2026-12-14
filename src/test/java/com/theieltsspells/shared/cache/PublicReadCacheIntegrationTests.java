package com.theieltsspells.shared.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.theieltsspells.NonFinancialIntegrationApplication;
import com.theieltsspells.cms.application.CmsContentApplicationService;
import com.theieltsspells.cms.application.dto.CmsPageRequest;
import com.theieltsspells.cms.application.dto.CmsPublicationRequest;
import com.theieltsspells.dictionary.application.DictionaryApplicationService;
import com.theieltsspells.dictionary.domain.DictionaryDirection;
import com.theieltsspells.dictionary.infrastructure.DictionarySeeder;
import com.theieltsspells.shared.persistence.enums.PublishStatus;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.BufferedReader;
import java.io.StringReader;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ContextConfiguration(classes = NonFinancialIntegrationApplication.class)
@SpringBootTest(properties = {"spring.config.import=", "app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false", "app.writing-evaluation.enabled=false",
        "app.public-read-cache.enabled=true", "app.public-read-cache.retry-delay=0s"})
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PublicReadCacheIntegrationTests {
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.2-bookworm").withExposedPorts(6379);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        REDIS.start();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("app.public-read-cache.host", REDIS::getHost);
        registry.add("app.public-read-cache.port", () -> REDIS.getMappedPort(6379));
        registry.add("app.public-read-cache.namespace", () -> "qa:public-read:" + POSTGRES.getMappedPort(5432));
    }

    @AfterAll
    static void stop() { REDIS.stop(); POSTGRES.stop(); }

    @Autowired PublicReadCache cache;
    @Autowired PublicReadCacheProperties properties;
    @Autowired StringRedisTemplate redis;
    @Autowired CmsContentApplicationService cms;
    @Autowired DictionaryApplicationService dictionary;
    @Autowired DictionarySeeder seeder;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;

    private CmsPageRequest page(String slug, String headline) {
        return new CmsPageRequest(slug, headline, null, Map.of("headline", headline), Map.of());
    }

    @Test @Order(1)
    void publicCmsCachesOnlyPublishedSnapshotsAndInvalidatesOnSavePublishRenameRestoreAndArchive() throws Exception {
        String slug = "cache-" + UUID.randomUUID();
        var draft = cms.createPage(page(slug, "draft-secret"), null);
        assertThat(cms.publishedPage(slug)).isEmpty();
        cms.publishPage(draft.id(), new CmsPublicationRequest(PublishStatus.PUBLISHED, null), null);
        assertThat(cms.publishedPage(slug).orElseThrow().title()).isEqualTo("draft-secret");
        cms.updatePage(draft.id(), page(slug, "next-private-draft"), null);
        assertThat(cms.publishedPage(slug).orElseThrow().title()).isEqualTo("draft-secret");
        var revision = cms.pageRevisions(draft.id(), org.springframework.data.domain.PageRequest.of(0, 20))
                .stream().filter(value -> value.title().equals("next-private-draft")).findFirst().orElseThrow();
        cms.publishPage(draft.id(), new CmsPublicationRequest(PublishStatus.PUBLISHED, null), null);
        assertThat(cms.publishedPage(slug).orElseThrow().title()).isEqualTo("next-private-draft");
        // A direct SQL mutation deliberately omits invalidation to prove the next read is a cache hit.
        jdbc.update("update cms_pages set published_title='db-only' where id=?", draft.id());
        assertThat(cms.publishedPage(slug).orElseThrow().title()).isEqualTo("next-private-draft");
        cms.restorePageRevision(draft.id(), revision.id(), null);
        assertThat(cms.publishedPage(slug).orElseThrow().title()).isEqualTo("db-only");
        String renamed = slug + "-new";
        cms.updatePage(draft.id(), page(renamed, "renamed-draft"), null);
        assertThat(cms.publishedPage(slug)).isEmpty();
        assertThat(cms.publishedPage(renamed)).isPresent();
        cms.publishPage(draft.id(), new CmsPublicationRequest(PublishStatus.ARCHIVED, null), null);
        assertThat(cms.publishedPage(renamed)).isEmpty();
        mvc.perform(get("/api/v1/public/home")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/social-media/cms/pages")).andExpect(status().isUnauthorized());
    }

    @Test @Order(2)
    void scheduledPagesAreNotNegativelyCachedBeforeTheirReleaseTime() {
        String slug = "scheduled-" + UUID.randomUUID();
        var page = cms.createPage(page(slug, "scheduled"), null);
        cms.publishPage(page.id(), new CmsPublicationRequest(PublishStatus.SCHEDULED, OffsetDateTime.now().plusHours(1)), null);
        assertThat(cms.publishedPage(slug)).isEmpty();
        jdbc.update("update cms_pages set published_at=now()-interval '1 second' where id=?", page.id());
        assertThat(cms.publishedPage(slug).orElseThrow().title()).isEqualTo("scheduled");
    }

    @Test @Order(3)
    void rollbackKeepsPublishedDatabaseAndCachedVersion() {
        String slug = "rollback-" + UUID.randomUUID();
        var page = cms.createPage(page(slug, "stable"), null);
        cms.publishPage(page.id(), new CmsPublicationRequest(PublishStatus.PUBLISHED, null), null);
        cms.publishedPage(slug);
        String generation = redis.opsForValue().get(properties.getNamespace() + ":cms:generation");
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            cms.updatePage(page.id(), page(slug, "uncommitted"), null);
            cms.publishPage(page.id(), new CmsPublicationRequest(PublishStatus.PUBLISHED, null), null);
            status.setRollbackOnly();
        });
        assertThat(redis.opsForValue().get(properties.getNamespace() + ":cms:generation")).isEqualTo(generation);
        assertThat(cms.publishedPage(slug).orElseThrow().title()).isEqualTo("stable");
    }

    @Test @Order(4)
    void dictionaryCachePreservesPerStudentSavedFlagsAndLookupHistory() throws Exception {
        String word = "redisword";
        insertWord(word, "original meaning");
        UUID student = UUID.randomUUID();
        jdbc.update("insert into profiles(id,full_name) values (?, 'Cache QA')", student);
        jdbc.update("insert into student_profiles(user_id,student_code) values (?,?)", student, "CACHE-" + student);
        UUID topic = jdbc.queryForObject("insert into student_vocabulary_topics(student_id,name) values (?, 'Cache QA') returning id", UUID.class, student);
        assertThat(dictionary.lookup(null, word, DictionaryDirection.AUTO).savedInNotebook()).isFalse();
        jdbc.update("insert into student_vocabulary(student_id,topic_id,term,meaning) values (?,?,?,?)", student, topic, word, "saved");
        assertThat(dictionary.lookup(student, word, DictionaryDirection.AUTO).savedInNotebook()).isTrue();
        assertThat(dictionary.lookup(null, word, DictionaryDirection.AUTO).savedInNotebook()).isFalse();
        jdbc.update("delete from student_vocabulary where student_id=?", student);
        assertThat(dictionary.lookup(student, word, DictionaryDirection.AUTO).savedInNotebook()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from student_lookup_history where student_id=?", Integer.class, student)).isEqualTo(2);
        jdbc.update("update dictionary_entries set summary='new meaning' where headword_lower=?", word);
        assertThat(dictionary.lookup(null, word, DictionaryDirection.AUTO).summary()).isEqualTo("original meaning");
        cache.invalidateAfterCommit(PublicReadCache.DICTIONARY);
        assertThat(dictionary.lookup(null, word, DictionaryDirection.AUTO).summary()).isEqualTo("new meaning");
        mvc.perform(get("/api/v1/dictionary/lookup").param("word", word))
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary").value("new meaning"))
                .andExpect(jsonPath("$.savedInNotebook").value(false));
    }

    @Test @Order(5)
    void dictionarySeedInvalidatesSuggestionsAndLookupWithoutCachingMissingEntries() {
        insertWord("seedcachealpha", "alpha");
        assertThat(dictionary.suggest("seedcache", DictionaryDirection.EN_VI, 10)).hasSize(1);
        String json = """
                {"headword":"seedcachebeta","headwordLower":"seedcachebeta","normalizedHeadword":"seedcachebeta","direction":"EN_VI","summary":"beta","payload":{}}
                """;
        ReflectionTestUtils.invokeMethod(seeder, "seedFromReader", new BufferedReader(new StringReader(json)));
        assertThat(dictionary.suggest("seedcache", DictionaryDirection.EN_VI, 10)).hasSize(2);
        assertThat(dictionary.suggest("seedcache", DictionaryDirection.EN_VI, 1)).hasSize(1);
        assertThat(dictionary.suggest("seedcache", DictionaryDirection.VI_EN, 10)).isEmpty();
    }

    @Test @Order(6)
    void redisTtlExpiresAndReloadsFromPostgres() throws Exception {
        insertWord("ttlcache", "old");
        var reads = new AtomicInteger();
        java.util.function.Supplier<String> query = () -> {
            reads.incrementAndGet();
            return jdbc.queryForObject("select summary from dictionary_entries where headword_lower='ttlcache'", String.class);
        };
        assertThat(cache.load("dictionary", "ttl-test", new TypeReference<String>() {}, Duration.ofSeconds(2), query, v -> true)).isEqualTo("old");
        jdbc.update("update dictionary_entries set summary='fresh' where headword_lower='ttlcache'");
        assertThat(cache.load("dictionary", "ttl-test", new TypeReference<String>() {}, Duration.ofSeconds(2), query, v -> true)).isEqualTo("old");
        Thread.sleep(2200);
        assertThat(cache.load("dictionary", "ttl-test", new TypeReference<String>() {}, Duration.ofSeconds(2), query, v -> true)).isEqualTo("fresh");
        assertThat(reads).hasValue(2);
    }

    @Test @Order(99)
    void stoppedRedisAllowsPublicReadsAndCommittedCmsWrites() throws Exception {
        insertWord("outagecache", "PostgreSQL fallback");
        REDIS.stop();
        assertThat(dictionary.lookup(null, "outagecache", DictionaryDirection.EN_VI).summary()).isEqualTo("PostgreSQL fallback");
        assertThat(dictionary.suggest("outagecache", DictionaryDirection.EN_VI, 10)).hasSize(1);
        String slug = "outage-" + UUID.randomUUID();
        var page = cms.createPage(page(slug, "outage-version"), null);
        cms.publishPage(page.id(), new CmsPublicationRequest(PublishStatus.PUBLISHED, null), null);
        assertThat(cms.publishedPage(slug).orElseThrow().title()).isEqualTo("outage-version");
        mvc.perform(get("/api/v1/public/home")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    private void insertWord(String word, String summary) {
        jdbc.update("insert into dictionary_entries(direction,headword,headword_lower,normalized_headword,summary) values ('EN_VI',?,?,?,?)", word, word, word, summary);
        cache.invalidateAfterCommit(PublicReadCache.DICTIONARY);
    }
}
