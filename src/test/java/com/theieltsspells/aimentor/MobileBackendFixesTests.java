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
        Method chat = AiMentorController.class.getMethod("chat", com.theieltsspells.aimentor.application.dto.AiMentorChatRequest.class);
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
}
