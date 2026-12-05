package com.theieltsspells.aimentor.application;

import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StudentMobileActivityService {
    public record ActivityRequest(@NotNull UUID eventId, @NotBlank @Size(max=64) String gameType,
                                  @Min(0) @Max(100000) int score,
                                  @Min(0) @Max(500) int maxCombo,
                                  @Min(0) @Max(7200) int timeSpentSeconds) {}
    public record ActivitySummary(int totalXp, int todayXp, int streakDays, int longestStreak,
                                  LocalDate activityDate) {}
    public record ActivityReceipt(UUID eventId, boolean success, boolean alreadyRecorded,
                                  int xpEarned, ActivitySummary summary) {}
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> TYPES = Set.of("SPEED_VOCAB", "COLLOCATION_HUNTER",
            "GRAMMAR_DETECTIVE", "SMART_REVIEW", "CURATED_VOCAB_SESSION", "BILINGUAL_STORY",
            "PVP_PRACTICE_BOT", "PVP_BOT_FALLBACK");
    private final JdbcTemplate jdbc;
    private final StudentEconomyService economy;

    @Transactional
    public ActivityReceipt record(UUID user, ActivityRequest request) {
        if (!TYPES.contains(request.gameType())) throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Loại hoạt động không hợp lệ; PvP online phải dùng kết quả trận đã xác thực.");
        requireActiveProfile(user);
        economy.getWallet(user);
        jdbc.queryForObject("select total_xp from public.student_wallets where student_id=? for update", Integer.class, user);
        var existing = jdbc.queryForList("""
                select activity_type,score,max_combo,duration_seconds,xp_earned
                from public.student_mobile_activities where student_id=? and client_event_id=?
                """, user, request.eventId());
        if (!existing.isEmpty()) {
            var old = existing.getFirst();
            if (!request.gameType().equals(old.get("activity_type"))
                    || request.score() != ((Number) old.get("score")).intValue()
                    || request.maxCombo() != ((Number) old.get("max_combo")).intValue()
                    || request.timeSpentSeconds() != ((Number) old.get("duration_seconds")).intValue()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã hoạt động đã được dùng cho dữ liệu khác.");
            }
            return new ActivityReceipt(request.eventId(), true, true,
                    ((Number) old.get("xp_earned")).intValue(), summary(user));
        }
        LocalDate today = LocalDate.now(ZONE);
        // Client practice scores are not ranked results. Bound rewards per event/day.
        int earned = Math.min(request.timeSpentSeconds() == 0 ? 0 : 25 + Math.min(request.maxCombo(), 50) * 2,
                Math.max(0, 2000 - todayXp(user, today)));
        jdbc.update("""
                insert into public.student_mobile_activities
                (student_id,client_event_id,activity_type,score,max_combo,duration_seconds,xp_earned)
                values(?,?,?,?,?,?,?)
                """, user, request.eventId(), request.gameType(), request.score(), request.maxCombo(), request.timeSpentSeconds(), earned);
        jdbc.update("""
                update public.student_wallets set total_xp=total_xp+?,
                  streak_days=case when last_active_date=? then streak_days
                    when last_active_date=? then streak_days+1 else 1 end,
                  longest_streak=greatest(longest_streak,case when last_active_date=? then streak_days
                    when last_active_date=? then streak_days+1 else 1 end),
                  last_active_date=?,updated_at=now() where student_id=?
                """, earned, today, today.minusDays(1), today, today.minusDays(1), today, user);
        return new ActivityReceipt(request.eventId(), true, false, earned, summary(user));
    }

    @Transactional
    public ActivitySummary summary(UUID user) {
        requireActiveProfile(user);
        economy.getWallet(user);
        LocalDate today = LocalDate.now(ZONE);
        return jdbc.queryForObject("""
                select total_xp,streak_days,longest_streak,last_active_date from public.student_wallets where student_id=?
                """, (rs, row) -> {
            LocalDate last = rs.getObject("last_active_date", LocalDate.class);
            int streak = last != null && !last.isBefore(today.minusDays(1)) ? rs.getInt("streak_days") : 0;
            return new ActivitySummary(rs.getInt("total_xp"), todayXp(user, today), streak, rs.getInt("longest_streak"), today);
        }, user);
    }

    private int todayXp(UUID user, LocalDate date) {
        return jdbc.queryForObject("""
                select coalesce(sum(xp_earned),0)::int from public.student_mobile_activities
                where student_id=? and created_at>=? and created_at<?
                """, Integer.class, user, date.atStartOfDay(ZONE).toOffsetDateTime(), date.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());
    }

    private void requireActiveProfile(UUID user) {
        if (jdbc.queryForObject("select count(*) from public.profiles where id=? and is_active=true", Integer.class, user) != 1) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tài khoản không hoạt động.");
        }
    }
}
