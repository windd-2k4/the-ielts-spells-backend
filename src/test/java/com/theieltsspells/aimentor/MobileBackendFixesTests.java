package com.theieltsspells.aimentor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.aimentor.application.QuickSpeakingService;
import com.theieltsspells.aimentor.application.StudentEconomyService;
import com.theieltsspells.aimentor.application.StudentFriendsService;
import com.theieltsspells.aimentor.presentation.AiMentorController;
import com.theieltsspells.aimentor.presentation.QuickSpeakingController;
import com.theieltsspells.notification.PersonalizedNotificationService;
import com.theieltsspells.shared.ai.AiProviderRouter;
import com.theieltsspells.shared.web.PublicMobileVersionController;
import com.theieltsspells.studentportal.application.StudentPortalService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MobileBackendFixesTests {

    @Test
    void versionCheckReturnsForceOptionalMaintenanceAndUpToDate() {
        var controller = new PublicMobileVersionController(
                "1.2.0", "1.0.0", "https://theieltsspells.com/app", false, "T", "M"
        );
        assertThat(controller.versionCheck("ANDROID", "0.1.0", "1").get("action")).isEqualTo("FORCE_UPDATE");
        assertThat(controller.versionCheck("ANDROID", "1.0.0", "1").get("action")).isEqualTo("OPTIONAL_UPDATE");
        assertThat(controller.versionCheck("ANDROID", "1.2.0", "2").get("action")).isEqualTo("UP_TO_DATE");

        var maint = new PublicMobileVersionController(
                "1.2.0", "1.0.0", "https://theieltsspells.com/app", true, "T", "M"
        );
        assertThat(maint.versionCheck("IOS", "1.2.0", "2").get("action")).isEqualTo("MAINTENANCE");
    }

    @Test
    void aiMentorAndQuickSpeakingRequireAuthentication() throws NoSuchMethodException {
        Method chat = AiMentorController.class.getMethod("chat", org.springframework.security.oauth2.jwt.Jwt.class,
                org.springframework.security.core.Authentication.class, UUID.class, com.theieltsspells.aimentor.application.dto.AiMentorChatRequest.class);
        Method prompt = QuickSpeakingController.class.getMethod("getPrompt", String.class, String.class);
        assertThat(chat.getAnnotation(PreAuthorize.class).value()).isEqualTo("isAuthenticated()");
        assertThat(prompt.getAnnotation(PreAuthorize.class).value()).isEqualTo("isAuthenticated()");
    }

    @Test
    @SuppressWarnings("unchecked")
    void quickSpeakingRotatesPromptsAndRejectsMissingOrFailedAiWithoutFakeData() {
        var router = mock(AiProviderRouter.class);
        var service = new QuickSpeakingService(router, new ObjectMapper());
        var first = service.getPrompt("B1", null);
        var second = service.getPrompt("B1", first.id());
        assertThat(first.id()).isNotEqualTo(second.id());

        // Missing audio and speech text must be rejected loudly
        assertThatThrownBy(() -> service.evaluate(UUID.randomUUID(),
                new QuickSpeakingService.QuickSpeakingEvaluateRequest("Describe home", "", 1, null, null)))
                .isInstanceOf(IllegalArgumentException.class);

        // When AI provider fails/is unconfigured, must return 503 instead of fake hardcoded transcript/scores
        assertThatThrownBy(() -> service.evaluate(UUID.randomUUID(),
                new QuickSpeakingService.QuickSpeakingEvaluateRequest("Describe home", "", 12, "UklGRgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==", "audio/wav")))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        // When AI returns real evaluation JSON, decode real transcript & scores cleanly
        when(router.execute(any(), any(), any(), any())).thenReturn(Map.of(
                "pronunciationScore", 7.0,
                "fluencyScore", 7.5,
                "overallScore", 7.0,
                "transcript", "I live in Da Nang near the sea.",
                "mispronouncedWords", List.of(),
                "fillerWordsCount", 0,
                "shortFeedbackVi", "Phát âm rõ ràng.",
                "upgradedSampleBand75", "I reside in Da Nang, a coastal city.",
                "provider", "AI_GEMINI"
        ));
        var eval = service.evaluate(UUID.randomUUID(),
                new QuickSpeakingService.QuickSpeakingEvaluateRequest("Describe home", "", 8,
                        "UklGRgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==", "audio/wav"));
        assertThat(eval.get("transcript")).isEqualTo("I live in Da Nang near the sea.");
        assertThat(eval.get("provider")).isEqualTo("AI_GEMINI");
    }

    @Test
    void portalRecordsMobileActivityWithoutTouchingWebGetEndpoints() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var portal = new StudentPortalService(jdbc, new ObjectMapper().findAndRegisterModules());
        UUID uid = UUID.randomUUID();
        var res = portal.recordMobileActivity(uid, Map.of(
                "gameType", "SPEED_VOCAB",
                "score", 180,
                "maxCombo", 6,
                "timeSpentSeconds", 45
        ));
        assertThat(res.get("recorded")).isEqualTo(true);
        assertThat(res.get("xpEarned")).isEqualTo(37);
        verify(jdbc).update(contains("insert into public.student_mobile_activities"),
                any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void economySettlesSurrenderAndChallengeWager() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var wallet = new StudentEconomyService.WalletResponse(
                100, 0, 3, false, null, 0, null, null, List.of(), 120, 0, 0, 1, 1, List.of(), List.of()
        );
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(wallet));

        UUID me = UUID.randomUUID();
        UUID peer = UUID.randomUUID();
        UUID chId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from public.pvp_challenges"), anyString(), any(), any()))
                .thenReturn(List.of(Map.of(
                        "id", chId,
                        "challenger_id", me,
                        "opponent_id", peer,
                        "wager_gems", 25,
                        "status", "ACCEPTED"
                )));
        when(jdbc.update(contains("set status = 'COMPLETED'"), eq(peer), eq(chId))).thenReturn(1);

        var economy = new StudentEconomyService(jdbc, new ObjectMapper());
        economy.recordPvpMatch(me, false, true, true, "duel_abc12345", 55);

        var sqlUpdates = org.mockito.Mockito.mockingDetails(jdbc).getInvocations().stream()
                .filter(inv -> "update".equals(inv.getMethod().getName()))
                .map(inv -> inv.getArgument(0).toString())
                .toList();
        assertThat(sqlUpdates).anyMatch(sql -> sql.contains("pvp_rank_points = greatest(0, pvp_rank_points + ?)"));
        assertThat(sqlUpdates).anyMatch(sql -> sql.contains("set status = 'COMPLETED'"));
        assertThat(sqlUpdates).anyMatch(sql -> sql.contains("gems = greatest(0, gems - ?)"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void friendsServiceReturnsMultiStudentXpLeaderboard() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();
        when(jdbc.queryForList(contains("order by coalesce(w.total_xp, 0) desc")))
                .thenReturn(List.of(
                        Map.of("user_id", u1, "full_name", "Top Student", "avatar_path", "", "total_xp", 950, "streak_days", 9),
                        Map.of("user_id", u2, "full_name", "Second Student", "avatar_path", "", "total_xp", 420, "streak_days", 3)
                ));

        var friends = new StudentFriendsService(
                jdbc, mock(PersonalizedNotificationService.class), mock(StudentEconomyService.class)
        );
        var result = friends.getXpLeaderboard(u2, "GLOBAL");
        assertThat(result.get("myRank")).isEqualTo(2);
        var list = (List<Map<String, Object>>) result.get("leaderboard");
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("name")).isEqualTo("Top Student");
        assertThat(list.get(1).get("isMe")).isEqualTo(true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void friendsChallengeEnforcesCooldownAndSendsPoliteDeclineNotice() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var notice = mock(PersonalizedNotificationService.class);
        var friends = new StudentFriendsService(jdbc, notice, mock(StudentEconomyService.class));

        UUID me = UUID.randomUUID();
        UUID peer = UUID.randomUUID();
        when(jdbc.query(contains("select created_at from public.pvp_challenges"), any(RowMapper.class), eq(me), eq(peer)))
                .thenReturn(List.of(java.time.OffsetDateTime.now().minusSeconds(3)));

        assertThatThrownBy(() -> friends.createChallenge(me, peer, "SPEED_VOCAB", "MEDIUM", 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Vui lòng đợi");

        UUID challengeId = UUID.randomUUID();
        var pending = new StudentFriendsService.ChallengeDto(
                challengeId, peer, "Bạn A", me, "Bạn B",
                "SPEED_VOCAB", "MEDIUM", 0, "PENDING", "duel_12345678",
                java.time.OffsetDateTime.now(), java.time.OffsetDateTime.now().plusMinutes(15)
        );
        var declined = new StudentFriendsService.ChallengeDto(
                challengeId, peer, "Bạn A", me, "Bạn B",
                "SPEED_VOCAB", "MEDIUM", 0, "DECLINED", "duel_12345678",
                java.time.OffsetDateTime.now(), java.time.OffsetDateTime.now().plusMinutes(15)
        );
        when(jdbc.query(contains("where c.id = ?"), any(RowMapper.class), eq(challengeId)))
                .thenReturn(List.of(pending), List.of(declined));
        when(jdbc.update(contains("update public.pvp_challenges set status = ? where id = ? and status = 'PENDING'"),
                any(), eq(challengeId))).thenReturn(1);

        var res = friends.respondChallenge(me, challengeId, false, "Xin lỗi tôi bận rồi, để lần sau nhé!");
        assertThat(res.status()).isEqualTo("DECLINED");
        verify(notice).sendDirectNotice(
                eq(peer),
                eq("PVP_CHALLENGE_DECLINED"),
                contains("tạm từ chối"),
                contains("Xin lỗi tôi bận rồi"),
                contains("\"reason\":\"Xin lỗi tôi bận rồi, để lần sau nhé!\"")
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void mutualChallengeMergesRoomRejectsLowWagerWalletAndProtectsDraw() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var notice = mock(PersonalizedNotificationService.class);
        var economy = mock(StudentEconomyService.class);
        var friends = new StudentFriendsService(jdbc, notice, economy);

        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();
        UUID existingId = UUID.randomUUID();
        when(economy.getWallet(u1)).thenReturn(new StudentEconomyService.WalletResponse(
                50, 0, 0, false, null, 0, null, null, List.of(), 120, 0, 0, 1, 1, List.of(), List.of()
        ));
        when(economy.getWallet(u2)).thenReturn(new StudentEconomyService.WalletResponse(
                5, 0, 0, false, null, 0, null, null, List.of(), 120, 0, 0, 1, 1, List.of(), List.of()
        ));

        // 1. Reverse PENDING invite with matching wager -> auto-merges into ACCEPTED on existing room
        when(jdbc.queryForList(contains("where challenger_id = ? and opponent_id = ?"), eq(u2), eq(u1)))
                .thenReturn(List.of(Map.of("id", existingId, "wager_gems", 20)));
        var pending = new StudentFriendsService.ChallengeDto(
                existingId, u2, "Bạn B", u1, "Bạn A",
                "SPEED_VOCAB", "MEDIUM", 20, "PENDING", "duel_merged1",
                java.time.OffsetDateTime.now(), java.time.OffsetDateTime.now().plusMinutes(2)
        );
        var accepted = new StudentFriendsService.ChallengeDto(
                existingId, u2, "Bạn B", u1, "Bạn A",
                "SPEED_VOCAB", "MEDIUM", 20, "ACCEPTED", "duel_merged1",
                java.time.OffsetDateTime.now(), java.time.OffsetDateTime.now().plusMinutes(2)
        );
        when(jdbc.query(contains("where c.id = ?"), any(RowMapper.class), eq(existingId)))
                .thenReturn(List.of(pending), List.of(accepted));
        when(jdbc.update(contains("update public.pvp_challenges set status = ? where id = ? and status = 'PENDING'"),
                any(), eq(existingId))).thenReturn(1);

        var merged = friends.createChallenge(u1, u2, "SPEED_VOCAB", "MEDIUM", 20);
        assertThat(merged.status()).isEqualTo("ACCEPTED");
        assertThat(merged.roomCode()).isEqualTo("duel_merged1");

        // 2. Opponent with insufficient gems cannot accept 20-gem wager
        UUID chLow = UUID.randomUUID();
        var wagerPending = new StudentFriendsService.ChallengeDto(
                chLow, u1, "Bạn A", u2, "Bạn B",
                "SPEED_VOCAB", "MEDIUM", 20, "PENDING", "duel_wager99",
                java.time.OffsetDateTime.now(), java.time.OffsetDateTime.now().plusMinutes(2)
        );
        when(jdbc.query(contains("where c.id = ?"), any(RowMapper.class), eq(chLow)))
                .thenReturn(List.of(wagerPending));
        assertThatThrownBy(() -> friends.respondChallenge(u2, chLow, true, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("không đủ Kim cương");

        // 3. Tied wager match preserves wallets and sets winner_id = null
        var wallet = new StudentEconomyService.WalletResponse(
                50, 0, 0, false, null, 0, null, null, List.of(), 120, 0, 0, 1, 1, List.of(), List.of()
        );
        when(jdbc.query(contains("from public.student_wallets"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(wallet));
        when(jdbc.queryForList(contains("from public.pvp_challenges"), eq("duel_draw777"), any(), any()))
                .thenReturn(List.of(Map.of(
                        "id", chLow,
                        "challenger_id", u1,
                        "opponent_id", u2,
                        "wager_gems", 20,
                        "status", "ACCEPTED"
                )));
        var economySvc = new StudentEconomyService(jdbc, new ObjectMapper());
        economySvc.recordPvpMatch(u1, false, false, false, true, "duel_draw777", 80);

        var sqlUpdates = org.mockito.Mockito.mockingDetails(jdbc).getInvocations().stream()
                .filter(inv -> "update".equals(inv.getMethod().getName()))
                .map(inv -> inv.getArgument(0).toString())
                .toList();
        assertThat(sqlUpdates).anyMatch(sql -> sql.contains("winner_id = null"));
        assertThat(sqlUpdates).noneMatch(sql -> sql.contains("gems = greatest(0, gems - ?)"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void friendsServiceBlocksInvitingBusyOpponentWithClearReason() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var friends = new StudentFriendsService(
                jdbc, mock(PersonalizedNotificationService.class), mock(StudentEconomyService.class)
        );

        UUID me = UUID.randomUUID();
        UUID peer = UUID.randomUUID();
        when(jdbc.query(contains("select coalesce(full_name"), any(RowMapper.class), eq(peer)))
                .thenReturn(List.of("Đức Võ"));

        friends.updatePresence(peer, "IN_MATCH");
        assertThat(friends.getEffectiveActivity(peer)).isEqualTo("IN_MATCH");
        assertThatThrownBy(() -> friends.createChallenge(me, peer, "SPEED_VOCAB", "MEDIUM", 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Đức Võ hiện đang bận trong một trận đấu khác");

        friends.updatePresence(peer, "IN_PRACTICE");
        assertThatThrownBy(() -> friends.createChallenge(me, peer, "SPEED_VOCAB", "MEDIUM", 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("đang bận luyện nói / làm bài tập");

        friends.updatePresence(peer, "ONLINE");
        assertThat(friends.getEffectiveActivity(peer)).isEqualTo("ONLINE");
    }

    @Test
    @SuppressWarnings("unchecked")
    void economyConsumesFreezeShieldsOnMissedDayAndUsesArenaHint() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var economy = new StudentEconomyService(jdbc, new ObjectMapper());
        UUID uid = UUID.randomUUID();
        java.time.ZoneId vn = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.LocalDate twoDaysAgo = java.time.LocalDate.now(vn).minusDays(2);

        // 1. Missed 1 full day with 3 shields -> automatically consumes 1 shield, preserves streak
        when(jdbc.queryForList(contains("select streak_days, freeze_shields, last_active_date"), eq(uid)))
                .thenReturn(List.of(Map.of(
                        "streak_days", 9,
                        "freeze_shields", 3,
                        "last_active_date", twoDaysAgo
                )));
        StudentEconomyService.syncStreakWithFreezeShields(jdbc, uid, vn);
        verify(jdbc).update(
                contains("set freeze_shields = ?, last_active_date = ?"),
                eq(2),
                eq(java.time.LocalDate.now(vn).minusDays(1)),
                eq(uid)
        );

        // 2. Missed 2 days with only 1 shield -> breaks streak to 0 and clears shields
        java.time.LocalDate threeDaysAgo = java.time.LocalDate.now(vn).minusDays(3);
        when(jdbc.queryForList(contains("select streak_days, freeze_shields, last_active_date"), eq(uid)))
                .thenReturn(List.of(Map.of(
                        "streak_days", 9,
                        "freeze_shields", 1,
                        "last_active_date", threeDaysAgo
                )));
        StudentEconomyService.syncStreakWithFreezeShields(jdbc, uid, vn);
        verify(jdbc).update(contains("set streak_days = 0, freeze_shields = 0"), eq(uid));

        // 3. Using Arena Hint atomically decrements or throws when empty
        when(jdbc.update(contains("set arena_hints = arena_hints - 1"), eq(uid))).thenReturn(0);
        assertThatThrownBy(() -> economy.useArenaHint(uid))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("hết Gợi Ý");
    }
}
