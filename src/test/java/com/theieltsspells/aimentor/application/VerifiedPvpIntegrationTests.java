package com.theieltsspells.aimentor.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(properties={"spring.config.import=", "app.dictionary.seed-on-startup=false", "app.speech.warmup-enabled=false", "app.writing-evaluation.enabled=false", "app.zoom.enabled=false"})
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class VerifiedPvpIntegrationTests {
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        DB.start(); r.add("spring.datasource.url", DB::getJdbcUrl); r.add("spring.datasource.username", DB::getUsername); r.add("spring.datasource.password", DB::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired VerifiedPvpService service;
    @Autowired StudentEconomyService economy;
    UUID a, b, outsider;
    static final String PATH = "/api/v1/student/pvp/matches";

    @BeforeEach void seed() {
        jdbc.update("delete from public.mobile_pvp_matches");
        jdbc.update("delete from public.pvp_challenges");
        a = student(); b = student(); outsider = student();
    }
    UUID student() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)", id);
        jdbc.update("insert into public.profiles(id,full_name,email) values(?,'QA Player',?)", id, id + "@example.test");
        economy.getWallet(id);
        return id;
    }
    org.springframework.test.web.servlet.request.RequestPostProcessor auth(UUID id) { return jwt().jwt(j -> j.subject(id.toString())); }
    JsonNode join(UUID user) throws Exception {
        return json.readTree(mvc.perform(post(PATH).with(auth(user)).contentType("application/json").content("{\"difficulty\":\"MEDIUM\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    UUID match() throws Exception {
        UUID id = UUID.fromString(join(a).path("id").asText());
        assertThat(join(b).path("id").asText()).isEqualTo(id.toString());
        jdbc.update("update public.mobile_pvp_matches set started_at=now()-interval '1 second',expires_at=now()+interval '44 seconds' where id=?", id);
        return id;
    }
    String correct(UUID id, int index) throws Exception {
        String raw = jdbc.queryForObject("select questions::text from public.mobile_pvp_matches where id=?", String.class, id);
        return json.readTree(raw).get(index).path("correctMeaning").asText();
    }
    JsonNode answer(UUID user, UUID id, int index, String value) throws Exception {
        return json.readTree(mvc.perform(post(PATH+"/"+id+"/answers").with(auth(user)).contentType("application/json")
                .content(json.writeValueAsString(Map.of("index",index,"option",value))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test void shopCatalogContainsAllEightMascotOutfits() {
        var prices = new LinkedHashMap<String, Integer>();
        economy.getWallet(a).catalog().stream().filter(item -> item.category().equals("SKIN"))
                .forEach(item -> prices.put(item.id(), item.priceGems()));
        assertThat(prices).containsExactlyInAnyOrderEntriesOf(Map.of(
                "SCHOLAR_HAT", 80, "FLAME_CAPE", 120, "CYBER_VISOR", 150,
                "ACADEMIC_QUILL", 140, "CROWN_85", 200, "WING_AURA", 260,
                "STAR_STAFF", 300, "ARCHMAGE_ROBE", 330));
    }

    @Test void allEightOutfitsCanBeBoughtEquippedAndReloaded() throws Exception {
        jdbc.update("update public.student_wallets set gems=2000 where student_id=?", a);
        int spent = 0;
        for (var item : economy.getWallet(a).catalog()) {
            if (!item.category().equals("SKIN")) continue;
            var bought = economy.buyItem(a, item.id());
            spent += item.priceGems();
            assertThat(bought.gems()).isEqualTo(2000-spent);
            assertThat(bought.ownedItems()).contains(item.id());
            assertThat(bought.equippedSkin()).isEqualTo(item.id());
        }
        economy.equipItem(a, "NONE");
        assertThat(economy.getWallet(a).equippedSkin()).isNull();
        economy.equipItem(a, "ACADEMIC_QUILL");
        mvc.perform(get("/api/v1/student/economy").with(auth(a)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.gems").value(420))
                .andExpect(jsonPath("$.equippedSkin").value("ACADEMIC_QUILL"))
                .andExpect(jsonPath("$.ownedItems.length()").value(8));
        assertThat(economy.getWallet(b).ownedItems()).isEmpty();
    }

    @Test void shopRejectsUnownedInsufficientAndUnknownOutfitsWithoutChangingWallet() throws Exception {
        for (var endpoint : List.of("buy", "equip")) {
            mvc.perform(post("/api/v1/student/economy/shop/"+endpoint).with(auth(a))
                    .contentType("application/json").content("{\"itemId\":\"STAR_STAFF\"}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/student/economy/shop/buy").with(auth(a))
                .contentType("application/json").content("{\"itemId\":\"UNKNOWN\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/student/economy/shop/buy")
                .contentType("application/json").content("{\"itemId\":\"SCHOLAR_HAT\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(economy.getWallet(a).gems()).isEqualTo(30);
        assertThat(economy.getWallet(a).ownedItems()).isEmpty();
        assertThat(economy.getWallet(a).equippedSkin()).isNull();
    }

    @Test void concurrentDuplicateOutfitPurchasesDebitOnlyOnce() throws Exception {
        jdbc.update("update public.student_wallets set gems=1000 where student_id=?", a);
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        Callable<Boolean> purchase = () -> {
            start.await();
            try { economy.buyItem(a, "CROWN_85"); return true; }
            catch (IllegalStateException duplicate) { return false; }
        };
        try {
            var first = executor.submit(purchase);
            var second = executor.submit(purchase);
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(economy.getWallet(a).gems()).isEqualTo(800);
            assertThat(economy.getWallet(a).ownedItems()).containsExactly("CROWN_85");
        } finally { executor.shutdownNow(); }
    }

    @Test void rejectsAnonymousOutsidersAndLegacySelfReportedWins() throws Exception {
        mvc.perform(post(PATH).contentType("application/json").content("{\"difficulty\":\"MEDIUM\"}")).andExpect(status().isUnauthorized());
        UUID id = match();
        mvc.perform(get(PATH+"/"+id).with(auth(outsider))).andExpect(status().isNotFound());
        mvc.perform(delete(PATH+"/"+id).with(auth(outsider))).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/student/economy/pvp-result").with(auth(a)).contentType("application/json")
                .content("{\"isVictory\":true,\"isRankedMatch\":true}")).andExpect(status().isConflict());
        assertThat(economy.getWallet(a).pvpRankPoints()).isEqualTo(120);
    }

    @Test void scoresOnlyOfferedOrderedAnswersAndReplaysWithoutDoubleCredit() throws Exception {
        UUID id = match();
        JsonNode view = json.valueToTree(service.get(a,id));
        assertThat(view.path("question").has("correctMeaning")).isFalse();
        assertThat(view.has("questions")).isFalse();
        String option = correct(id,0);
        assertThat(answer(a,id,0,option).path("score").asInt()).isEqualTo(18);
        assertThat(answer(a,id,0,option).path("score").asInt()).isEqualTo(18);
        mvc.perform(post(PATH+"/"+id+"/answers").with(auth(a)).contentType("application/json")
                .content(json.writeValueAsString(Map.of("index",1,"option",correct(id,1)))))
                .andExpect(status().isConflict());
        mvc.perform(post(PATH+"/"+id+"/answers").with(auth(outsider)).contentType("application/json")
                .content(json.writeValueAsString(Map.of("index",0,"option",option))))
                .andExpect(status().isNotFound());
    }

    @Test void invalidOptionAndEarlyAnswerNeverChangeScore() throws Exception {
        UUID id = match();
        mvc.perform(post(PATH+"/"+id+"/answers").with(auth(a)).contentType("application/json")
                .content("{\"index\":0,\"option\":\"not offered\"}")).andExpect(status().isBadRequest());
        jdbc.update("update public.mobile_pvp_matches set started_at=now()+interval '3 seconds' where id=?",id);
        mvc.perform(post(PATH+"/"+id+"/answers").with(auth(a)).contentType("application/json")
                .content(json.writeValueAsString(Map.of("index",0,"option",correct(id,0)))))
                .andExpect(status().isConflict());
        assertThat(service.get(a,id).get("score")).isEqualTo(0);
    }

    @Test void concurrentSurrendersAndResultReadsAwardOnlyOnce() throws Exception {
        UUID id = match();
        answer(b,id,0,correct(id,0));
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> service.leave(a,id));
            var second = executor.submit(() -> service.leave(a,id));
            first.get(15,TimeUnit.SECONDS); second.get(15,TimeUnit.SECONDS);
        }
        service.get(b,id); service.get(a,id);
        assertThat(economy.getWallet(b).pvpRankPoints()).isEqualTo(145);
        assertThat(economy.getWallet(b).gems()).isEqualTo(45);
        assertThat(economy.getWallet(a).pvpRankPoints()).isEqualTo(110);
    }

    @Test void blankDrawDoesNotCreateRankOrGemsAndOldMatchesDoNotBlockQueue() throws Exception {
        UUID id = match();
        jdbc.update("update public.mobile_pvp_matches set expires_at=now()-interval '1 second' where id=?",id);
        assertThat(service.get(a,id).get("draw")).isEqualTo(true);
        assertThat(economy.getWallet(a).pvpRankPoints()).isEqualTo(120);
        assertThat(economy.getWallet(a).gems()).isEqualTo(30);
        assertThat(join(a).path("id").asText()).isNotEqualTo(id.toString());
    }

    @Test void fallbackCancellationCannotSurrenderAMatchThatJustFoundAnOpponent() throws Exception {
        UUID id = match();
        assertThat(service.cancelWaiting(a,id).get("status")).isEqualTo("PLAYING");
        assertThat(economy.getWallet(a).pvpRankPoints()).isEqualTo(120);
        assertThat(service.get(b,id).get("status")).isEqualTo("PLAYING");
    }

    @Test void challengeStatusAndCancellationAreRestrictedToMembersAndExpiredInvitesCannotStart() throws Exception {
        UUID challenge = UUID.randomUUID();
        jdbc.update("insert into public.pvp_challenges(id,challenger_id,opponent_id,status,room_code) values(?,?,?,'PENDING',?)",
                challenge,a,b,"qa-"+challenge);
        String path="/api/v1/student/friends/challenges/"+challenge;
        mvc.perform(get(path).with(auth(outsider))).andExpect(status().isNotFound());
        mvc.perform(delete(path).with(auth(outsider))).andExpect(status().isNotFound());
        mvc.perform(delete(path).with(auth(a))).andExpect(status().isOk());
        mvc.perform(post(path+"/respond").with(auth(b)).contentType("application/json").content("{\"accept\":true}"))
                .andExpect(status().isBadRequest());
        assertThatThrownBy(()->service.join(a,"MEDIUM",challenge)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test void serverConsumesOneShieldPerLossAndNeverProtectsSurrender() throws Exception {
        jdbc.update("update public.student_wallets set rank_shields=1 where student_id=?",a);
        UUID id = match(); answer(b,id,0,correct(id,0));
        jdbc.update("update public.mobile_pvp_matches set expires_at=now()-interval '1 second' where id=?",id);
        service.get(a,id);
        assertThat(economy.getWallet(a).pvpRankPoints()).isEqualTo(120);
        assertThat(economy.getWallet(a).rankShields()).isZero();
        id = match(); service.leave(a,id);
        assertThat(economy.getWallet(a).pvpRankPoints()).isEqualTo(110);
    }

    @Test void hintsAreServerLimitedAndCannotExposeAllAnswers() throws Exception {
        UUID id=match();
        jdbc.update("update public.student_wallets set arena_hints=3 where student_id=?",a);
        var view=service.hint(a,id);
        JsonNode removed=json.valueToTree(view.get("eliminatedOptions"));
        assertThat(removed.size()).isEqualTo(2);
        assertThat(removed.toString()).doesNotContain(json.writeValueAsString(correct(id,0)));
        assertThatThrownBy(()->service.hint(a,id)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(economy.getWallet(a).arenaHints()).isEqualTo(2);
    }

    @Test void friendWagerRequiresAcceptedMembershipAndSettlesOnce() throws Exception {
        UUID challenge=UUID.randomUUID();
        jdbc.update("update public.student_wallets set gems=100 where student_id in (?,?)",a,b);
        jdbc.update("insert into public.pvp_challenges(id,challenger_id,opponent_id,status,room_code,wager_gems) values(?,?,?,'PENDING',?,20)",challenge,a,b,"qa-"+challenge);
        assertThatThrownBy(()->service.join(a,"MEDIUM",challenge)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        jdbc.update("update public.pvp_challenges set status='ACCEPTED' where id=?",challenge);
        assertThatThrownBy(()->service.join(outsider,"MEDIUM",challenge)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        UUID id=(UUID) service.join(a,"MEDIUM",challenge).get("id");
        service.join(b,"MEDIUM",challenge);
        assertThat(economy.getWallet(a).gems()).isEqualTo(80);
        assertThat(economy.getWallet(b).gems()).isEqualTo(80);
        service.leave(a,id); service.leave(a,id);
        assertThat(economy.getWallet(b).gems()).isEqualTo(120);
        assertThat(economy.getWallet(a).pvpRankPoints()).isEqualTo(120);
    }

    @Test void mobileActivityRequiresAuthenticationAndIgnoresClientXpAndIdentity() throws Exception {
        UUID event = UUID.randomUUID();
        String body = json.writeValueAsString(Map.of("eventId",event,"gameType","PVP_BOT_FALLBACK",
                "score",18,"maxCombo",1,"timeSpentSeconds",45,"xpEarned",99999,"studentId",b));
        mvc.perform(post("/api/v1/student/portal/activity").contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());
        for (int n=0;n<2;n++) mvc.perform(post("/api/v1/student/portal/activity").with(auth(a))
                .contentType("application/json").content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.xpEarned").value(27)).andExpect(jsonPath("$.summary.totalXp").value(27));
        assertThat(jdbc.queryForObject("select total_xp from student_wallets where student_id=?",Integer.class,b)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from student_mobile_activities where student_id=?",Integer.class,a)).isEqualTo(1);
        mvc.perform(post("/api/v1/student/portal/activity").with(auth(a)).contentType("application/json")
                .content(body.replace("\"score\":18","\"score\":19"))).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/student/portal/activity").with(auth(a)).contentType("application/json")
                .content(body.replace("PVP_BOT_FALLBACK","PVP_REALTIME"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/student/portal/mobile-activity-summary").with(auth(a)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalXp").value(27))
                .andExpect(jsonPath("$.todayXp").value(27)).andExpect(jsonPath("$.streakDays").value(1));
    }

    @Test void concurrentActivityReplayCreditsOnceAndDailyRewardsAreBounded() throws Exception {
        var activity = new StudentMobileActivityService.ActivityRequest(UUID.randomUUID(),"SPEED_VOCAB",100,1,45);
        var activities = mvc.getDispatcherServlet().getWebApplicationContext().getBean(StudentMobileActivityService.class);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->activities.record(a,activity));
            var second=pool.submit(()->activities.record(a,activity));
            first.get(15,TimeUnit.SECONDS);second.get(15,TimeUnit.SECONDS);
        }
        assertThat(activities.summary(a).totalXp()).isEqualTo(27);
        for(int n=0;n<18;n++) activities.record(a,
                new StudentMobileActivityService.ActivityRequest(UUID.randomUUID(),"SPEED_VOCAB",1000,50,45));
        assertThat(activities.summary(a).todayXp()).isEqualTo(2000);
        assertThat(activities.record(a,new StudentMobileActivityService.ActivityRequest(UUID.randomUUID(),"SPEED_VOCAB",1000,50,45)).xpEarned()).isZero();
        mvc.perform(post("/api/v1/student/portal/activity").with(auth(a)).contentType("application/json")
                .content(json.writeValueAsString(new StudentMobileActivityService.ActivityRequest(UUID.randomUUID(),"SPEED_VOCAB",0,-1,45))))
                .andExpect(status().isBadRequest());
    }

    @Test void presenceIsAuthenticatedOwnsOnlyTheCallerAndExpiresWithoutHeartbeat() throws Exception {
        String path="/api/v1/student/friends/presence";
        mvc.perform(post(path).contentType("application/json").content("{\"activity\":\"ONLINE\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(auth(a)).contentType("application/json")
                .content("{\"activity\":\"IN_MATCH\",\"studentId\":\""+b+"\"}"))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from student_presence where student_id=?",Integer.class,b)).isZero();
        var friends=mvc.getDispatcherServlet().getWebApplicationContext().getBean(StudentFriendsService.class);
        jdbc.update("insert into student_friendships(requester_id,addressee_id,status) values(?,?,'ACCEPTED')",a,b);
        assertThat(friends.getFriendsAndRequests(b).getFirst().activityStatus()).isEqualTo("IN_MATCH");
        assertThat(friends.searchLearners(b,"").stream().filter(f->f.userId().equals(a)).findFirst().orElseThrow().activityStatus()).isEqualTo("IN_MATCH");
        assertThat(friends.getRealLeaderboard().stream().filter(f->f.userId().equals(a)).findFirst().orElseThrow().activityStatus()).isEqualTo("IN_MATCH");
        jdbc.update("update student_presence set last_seen_at=now()-interval '91 seconds' where student_id=?",a);
        assertThat(friends.getFriendsAndRequests(b).getFirst().activityStatus()).isEqualTo("OFFLINE");
        mvc.perform(post(path).with(auth(a)).contentType("application/json").content("{\"activity\":\"ADMIN\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void legacyInviteCancellationKeepsMembershipChecksAndIsIdempotent() throws Exception {
        UUID challenge=UUID.randomUUID();
        jdbc.update("insert into pvp_challenges(id,challenger_id,opponent_id,status,room_code) values(?,?,?,'PENDING',?)",challenge,a,b,"qa-"+challenge);
        String path="/api/v1/student/friends/challenges/"+challenge+"/cancel";
        mvc.perform(post(path).with(auth(outsider))).andExpect(status().isNotFound());
        mvc.perform(post(path).with(auth(a))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EXPIRED"));
        mvc.perform(delete(path.replace("/cancel","")).with(auth(a))).andExpect(status().isOk());
    }

    @Test void cancellingAcceptedInviteClosesItsWaitingRoomAndDoesNotBlockRankedQueue() throws Exception {
        UUID challenge=UUID.randomUUID();
        jdbc.update("insert into pvp_challenges(id,challenger_id,opponent_id,status,room_code) values(?,?,?,'ACCEPTED',?)",challenge,a,b,"qa-"+challenge);
        UUID waiting=(UUID)service.join(a,"MEDIUM",challenge).get("id");
        mvc.perform(delete("/api/v1/student/friends/challenges/"+challenge).with(auth(a)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EXPIRED"));
        assertThat(jdbc.queryForObject("select settled_at is not null from mobile_pvp_matches where id=?",Boolean.class,waiting)).isTrue();
        assertThat(service.join(a,"MEDIUM",null).get("id")).isNotEqualTo(waiting);
    }
}
