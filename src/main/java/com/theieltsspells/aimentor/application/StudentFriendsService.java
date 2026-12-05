package com.theieltsspells.aimentor.application;

import com.theieltsspells.notification.PersonalizedNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class StudentFriendsService {

    public record FriendSummary(
            UUID userId,
            String fullName,
            String studentCode,
            String mascotType,
            String equippedSkin,
            String equippedTitle,
            int rankPoints,
            int winCount,
            int totalMatches,
            int streakDays,
            String status, // NONE | PENDING_OUT | PENDING_IN | ACCEPTED
            UUID friendshipId,
            String activityStatus // ONLINE | IN_MATCH | IN_PRACTICE | BUSY | OFFLINE
    ) {}

    public record ChallengeDto(
            UUID id,
            UUID challengerId,
            String challengerName,
            UUID opponentId,
            String opponentName,
            String gameMode,
            String difficulty,
            int wagerGems,
            String status,
            String roomCode,
            OffsetDateTime createdAt,
            OffsetDateTime expiresAt
    ) {}

    private record PresenceState(String activity, Instant updatedAt) {}

    private static final int CHALLENGE_INVITE_COOLDOWN_SECONDS = 15;
    private static final long ONLINE_PRESENCE_TTL_SECONDS = 90;
    private static final long BUSY_PRESENCE_TTL_SECONDS = 180;
    private static final String DEFAULT_DECLINE_REASON = "Xin lỗi tôi bận rồi, để lần sau nhé!";

    private final Map<UUID, PresenceState> presenceByUser = new ConcurrentHashMap<>();

    private final JdbcTemplate jdbc;
    private final PersonalizedNotificationService notificationService;
    private final StudentEconomyService economyService;

    @Transactional
    public void updatePresence(UUID user, String activity) {
        if (user == null) return;
        String norm = activity == null ? "ONLINE" : activity.trim().toUpperCase(Locale.ROOT);
        if (!"IN_MATCH".equals(norm) && !"IN_PRACTICE".equals(norm) && !"BUSY".equals(norm) && !"OFFLINE".equals(norm)) {
            norm = "ONLINE";
        }
        int changed = jdbc.update("""
                insert into public.student_presence(student_id,activity,last_seen_at)
                select id,?,now() from public.profiles where id=? and is_active=true
                on conflict(student_id) do update set activity=excluded.activity,last_seen_at=excluded.last_seen_at
                """, norm, user);
        if (changed == 0) {
            List<Boolean> statuses = jdbc.query(
                    "select is_active from public.profiles where id = ?",
                    (rs, rowNum) -> rs.getBoolean(1),
                    user);
            if (!statuses.isEmpty() && !Boolean.TRUE.equals(statuses.getFirst())) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.FORBIDDEN, "Tài khoản không hoạt động.");
            }
        }
        presenceByUser.put(user, new PresenceState(norm, Instant.now()));
    }

    public void heartbeatPoll(UUID userId) {
        if (userId == null) return;
        Instant now = Instant.now();
        presenceByUser.compute(userId, (k, prev) -> {
            if (prev == null) return new PresenceState("ONLINE", now);
            boolean busy = !"ONLINE".equals(prev.activity());
            long ttl = busy ? BUSY_PRESENCE_TTL_SECONDS : ONLINE_PRESENCE_TTL_SECONDS;
            if (prev.updatedAt().plusSeconds(ttl).isBefore(now)) {
                return new PresenceState("ONLINE", now);
            }
            return new PresenceState(prev.activity(), now);
        });
    }

    public String getEffectiveActivity(UUID userId) {
        if (userId == null) return "OFFLINE";
        PresenceState state = presenceByUser.get(userId);
        if (state != null) {
            boolean busy = !"ONLINE".equals(state.activity());
            long ttl = busy ? BUSY_PRESENCE_TTL_SECONDS : ONLINE_PRESENCE_TTL_SECONDS;
            if (!state.updatedAt().plusSeconds(ttl).isBefore(Instant.now())) {
                return state.activity();
            }
            presenceByUser.remove(userId, state);
        }
        try {
            List<String> rows = jdbc.query(
                    "select activity from public.student_presence where student_id = ? and last_seen_at > now() - interval '90 seconds'",
                    (rs, rowNum) -> rs.getString(1),
                    userId);
            if (!rows.isEmpty() && rows.getFirst() != null) {
                return rows.getFirst();
            }
        } catch (Exception ignored) {}
        return "OFFLINE";
    }

    @Transactional(readOnly = true)
    public List<FriendSummary> getFriendsAndRequests(UUID meId) {
        heartbeatPoll(meId);
        return jdbc.query("""
                select f.id as friendship_id,
                       case when f.requester_id = ? then f.addressee_id else f.requester_id end as peer_id,
                       p.full_name,
                       coalesce(sp.student_code, 'HV-' || upper(left(cast(p.id as text), 6))) as student_code,
                       coalesce(scp.mascot_type, 'OWL') as mascot_type,
                       w.equipped_skin,
                       w.equipped_title,
                       coalesce(w.pvp_rank_points, 120) as rank_points,
                       coalesce(w.pvp_wins, 0) as win_count,
                       coalesce(w.pvp_wins, 0) + coalesce(w.pvp_losses, 0) as total_matches,
                       coalesce(w.streak_days, 0) as streak_days,
                       case
                         when f.status = 'ACCEPTED' then 'ACCEPTED'
                         when f.requester_id = ? then 'PENDING_OUT'
                         else 'PENDING_IN'
                       end as rel_status,
                       case when presence.last_seen_at>now()-interval '90 seconds' then presence.activity else 'OFFLINE' end as activity_status
                from public.student_friendships f
                join public.profiles p
                  on p.id = case when f.requester_id = ? then f.addressee_id else f.requester_id end
                left join public.student_profiles sp on sp.user_id = p.id
                left join public.student_companion_profiles scp on scp.student_id = p.id
                left join public.student_wallets w on w.student_id = p.id
                left join public.student_presence presence on presence.student_id = p.id
                where (f.requester_id = ? or f.addressee_id = ?)
                  and f.status in ('ACCEPTED', 'PENDING')
                order by f.updated_at desc
                """,
                (rs, rowNum) -> new FriendSummary(
                        rs.getObject("peer_id", UUID.class),
                        rs.getString("full_name"),
                        rs.getString("student_code"),
                        rs.getString("mascot_type"),
                        rs.getString("equipped_skin"),
                        rs.getString("equipped_title"),
                        rs.getInt("rank_points"),
                        rs.getInt("win_count"),
                        rs.getInt("total_matches"),
                        rs.getInt("streak_days"),
                        rs.getString("rel_status"),
                        rs.getObject("friendship_id", UUID.class),
                        rs.getString("activity_status")
                ),
                meId, meId, meId, meId, meId);
    }

    @Transactional(readOnly = true)
    public List<FriendSummary> searchLearners(UUID meId, String query) {
        String clean = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String like = "%" + clean + "%";
        return jdbc.query("""
                select p.id as peer_id,
                       p.full_name,
                       coalesce(sp.student_code, 'HV-' || upper(left(cast(p.id as text), 6))) as student_code,
                       coalesce(scp.mascot_type, 'OWL') as mascot_type,
                       w.equipped_skin,
                       w.equipped_title,
                       coalesce(w.pvp_rank_points, 120) as rank_points,
                       coalesce(w.pvp_wins, 0) as win_count,
                       coalesce(w.pvp_wins, 0) + coalesce(w.pvp_losses, 0) as total_matches,
                       coalesce(w.streak_days, 0) as streak_days,
                       coalesce(
                         case
                           when f.status = 'ACCEPTED' then 'ACCEPTED'
                           when f.status = 'PENDING' and f.requester_id = ? then 'PENDING_OUT'
                           when f.status = 'PENDING' then 'PENDING_IN'
                           else 'NONE'
                         end,
                         'NONE'
                       ) as rel_status,
                       f.id as friendship_id,
                       case when presence.last_seen_at>now()-interval '90 seconds' then presence.activity else 'OFFLINE' end as activity_status
                from public.profiles p
                left join public.student_profiles sp on sp.user_id = p.id
                left join public.student_companion_profiles scp on scp.student_id = p.id
                left join public.student_wallets w on w.student_id = p.id
                left join public.student_presence presence on presence.student_id = p.id
                left join public.student_friendships f
                  on least(f.requester_id, f.addressee_id) = least(?, p.id)
                 and greatest(f.requester_id, f.addressee_id) = greatest(?, p.id)
                where p.id <> ?
                  and p.is_active = true
                  and (
                    ? = ''
                    or lower(p.full_name) like ?
                    or lower(coalesce(sp.student_code, '')) like ?
                    or lower(coalesce(p.email, '')) like ?
                  )
                order by coalesce(w.pvp_rank_points, 120) desc, p.full_name asc
                limit 25
                """,
                (rs, rowNum) -> new FriendSummary(
                        rs.getObject("peer_id", UUID.class),
                        rs.getString("full_name"),
                        rs.getString("student_code"),
                        rs.getString("mascot_type"),
                        rs.getString("equipped_skin"),
                        rs.getString("equipped_title"),
                        rs.getInt("rank_points"),
                        rs.getInt("win_count"),
                        rs.getInt("total_matches"),
                        rs.getInt("streak_days"),
                        rs.getString("rel_status"),
                        rs.getObject("friendship_id", UUID.class),
                        rs.getString("activity_status")
                ),
                meId, meId, meId, meId, clean, like, like, like);
    }

    @Transactional
    public void sendFriendRequest(UUID meId, UUID targetUserId) {
        if (meId.equals(targetUserId)) {
            throw new IllegalArgumentException("Không thể tự kết bạn với chính mình");
        }
        String myName = jdbc.queryForObject(
                "select coalesce(full_name, 'Học viên') from public.profiles where id = ?",
                String.class, meId);

        List<Map<String, Object>> existing = jdbc.queryForList("""
                select id, status, requester_id from public.student_friendships
                where least(requester_id, addressee_id) = least(?, ?)
                  and greatest(requester_id, addressee_id) = greatest(?, ?)
                """, meId, targetUserId, meId, targetUserId);

        if (existing.isEmpty()) {
            UUID fid = UUID.randomUUID();
            jdbc.update("""
                    insert into public.student_friendships(id, requester_id, addressee_id, status)
                    values (?, ?, ?, 'PENDING')
                    """, fid, meId, targetUserId);

            notificationService.sendDirectNotice(
                    targetUserId,
                    "FRIEND_REQUEST",
                    "Lời mời kết bạn mới",
                    myName + " muốn kết bạn & luyện tập IELTS cùng bạn!",
                    String.format("{\"friendshipId\":\"%s\",\"targetAction\":\"FRIENDS\"}", fid)
            );
        } else {
            UUID fid = (UUID) existing.getFirst().get("id");
            String status = (String) existing.getFirst().get("status");
            if ("DECLINED".equals(status)) {
                jdbc.update("""
                        update public.student_friendships
                        set requester_id = ?, addressee_id = ?, status = 'PENDING', updated_at = now()
                        where id = ?
                        """, meId, targetUserId, fid);
                notificationService.sendDirectNotice(
                        targetUserId,
                        "FRIEND_REQUEST",
                        "Lời mời kết bạn mới",
                        myName + " muốn kết bạn & luyện tập IELTS cùng bạn!",
                        String.format("{\"friendshipId\":\"%s\",\"targetAction\":\"FRIENDS\"}", fid)
                );
            }
        }
    }

    @Transactional
    public void acceptFriendRequest(UUID meId, UUID peerOrFriendshipId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, requester_id, addressee_id from public.student_friendships
                where (id = ? or (requester_id = ? and addressee_id = ?))
                  and addressee_id = ?
                  and status = 'PENDING'
                """, peerOrFriendshipId, peerOrFriendshipId, meId, meId);
        if (rows.isEmpty()) return;

        UUID fid = (UUID) rows.getFirst().get("id");
        UUID requesterId = (UUID) rows.getFirst().get("requester_id");
        jdbc.update("update public.student_friendships set status = 'ACCEPTED', updated_at = now() where id = ?", fid);

        String myName = jdbc.queryForObject(
                "select coalesce(full_name, 'Học viên') from public.profiles where id = ?",
                String.class, meId);
        notificationService.sendDirectNotice(
                requesterId,
                "FRIEND_ACCEPTED",
                "Đã trở thành bạn bè!",
                myName + " đã đồng ý kết bạn. Hãy thách đấu 1v1 ngay nào!",
                String.format("{\"friendshipId\":\"%s\",\"targetAction\":\"FRIENDS\"}", fid)
        );
    }

    @Transactional
    public void removeFriendship(UUID meId, UUID peerOrFriendshipId) {
        jdbc.update("""
                delete from public.student_friendships
                where (id = ? or least(requester_id, addressee_id) = least(?, ?))
                  and (requester_id = ? or addressee_id = ?)
                """, peerOrFriendshipId, meId, peerOrFriendshipId, meId, meId);
    }

    @Transactional(readOnly = true)
    public List<FriendSummary> getRealLeaderboard() {
        return jdbc.query("""
                select p.id as peer_id,
                       p.full_name,
                       coalesce(sp.student_code, 'HV-' || upper(left(cast(p.id as text), 6))) as student_code,
                       coalesce(scp.mascot_type, 'OWL') as mascot_type,
                       w.equipped_skin,
                       w.equipped_title,
                       coalesce(w.pvp_rank_points, 120) as rank_points,
                       coalesce(w.pvp_wins, 0) as win_count,
                       coalesce(w.pvp_wins, 0) + coalesce(w.pvp_losses, 0) as total_matches,
                       coalesce(w.streak_days, 0) as streak_days,
                       case when presence.last_seen_at>now()-interval '90 seconds' then presence.activity else 'OFFLINE' end as activity_status
                from public.profiles p
                left join public.student_profiles sp on sp.user_id = p.id
                left join public.student_companion_profiles scp on scp.student_id = p.id
                left join public.student_wallets w on w.student_id = p.id
                left join public.student_presence presence on presence.student_id = p.id
                where p.is_active = true
                  and (sp.user_id is not null or scp.student_id is not null or w.student_id is not null)
                order by coalesce(w.pvp_rank_points, 120) desc, coalesce(w.pvp_wins, 0) desc, p.full_name asc
                limit 50
                """,
                (rs, rowNum) -> new FriendSummary(
                        rs.getObject("peer_id", UUID.class),
                        rs.getString("full_name"),
                        rs.getString("student_code"),
                        rs.getString("mascot_type"),
                        rs.getString("equipped_skin"),
                        rs.getString("equipped_title"),
                        rs.getInt("rank_points"),
                        rs.getInt("win_count"),
                        rs.getInt("total_matches"),
                        rs.getInt("streak_days"),
                        "NONE",
                        null,
                        rs.getString("activity_status")
                ));
    }

    /** Returns multi-student XP leaderboard for GLOBAL or current student's COURSE scope. */
    @Transactional(readOnly = true)
    public Map<String, Object> getXpLeaderboard(UUID meId, String scope) {
        String normalizedScope = "COURSE".equalsIgnoreCase(scope) ? "COURSE" : "GLOBAL";
        String courseCode = null;
        String courseName = null;
        UUID courseId = null;

        if ("COURSE".equals(normalizedScope)) {
            List<Map<String, Object>> enrollments = jdbc.queryForList("""
                    select c.id, c.code, c.name
                    from public.enrollments e
                    join public.courses c on c.id = e.course_id
                    where e.student_id = ? and e.status <> 'WITHDRAWN'
                    order by e.enrolled_at desc nulls last
                    limit 1
                    """, meId);
            if (!enrollments.isEmpty()) {
                courseId = (UUID) enrollments.getFirst().get("id");
                courseCode = enrollments.getFirst().get("code") != null
                        ? enrollments.getFirst().get("code").toString() : null;
                courseName = enrollments.getFirst().get("name") != null
                        ? enrollments.getFirst().get("name").toString() : null;
            }
        }

        List<Map<String, Object>> rows;
        if ("COURSE".equals(normalizedScope) && courseId != null) {
            rows = jdbc.queryForList("""
                    select p.id as user_id,
                           coalesce(p.full_name, 'Học viên') as full_name,
                           p.avatar_path,
                           coalesce(w.total_xp, 0) as total_xp,
                           coalesce(w.streak_days, 0) as streak_days
                    from public.enrollments e
                    join public.profiles p on p.id = e.student_id
                    left join public.student_wallets w on w.student_id = p.id
                    where e.course_id = ?
                      and e.status <> 'WITHDRAWN'
                      and p.is_active = true
                    order by coalesce(w.total_xp, 0) desc, coalesce(w.streak_days, 0) desc, p.full_name asc
                    limit 50
                    """, courseId);
        } else if ("GLOBAL".equals(normalizedScope)) {
            rows = jdbc.queryForList("""
                    select p.id as user_id,
                           coalesce(p.full_name, 'Học viên') as full_name,
                           p.avatar_path,
                           coalesce(w.total_xp, 0) as total_xp,
                           coalesce(w.streak_days, 0) as streak_days
                    from public.profiles p
                    left join public.student_profiles sp on sp.user_id = p.id
                    left join public.student_companion_profiles scp on scp.student_id = p.id
                    left join public.student_wallets w on w.student_id = p.id
                    where p.is_active = true
                      and (sp.user_id is not null or scp.student_id is not null or w.student_id is not null)
                    order by coalesce(w.total_xp, 0) desc, coalesce(w.streak_days, 0) desc, p.full_name asc
                    limit 50
                    """);
        } else {
            rows = List.of();
        }

        List<Map<String, Object>> entries = new ArrayList<>();
        int myRank = 1;
        int rank = 1;
        for (Map<String, Object> row : rows) {
            Object rawUid = row.get("user_id");
            boolean isMe = meId.equals(rawUid);
            if (isMe) myRank = rank;
            entries.add(Map.of(
                    "rank", rank,
                    "userId", rawUid != null ? rawUid.toString() : "",
                    "name", row.get("full_name") != null ? row.get("full_name").toString() : "Học viên",
                    "xp", row.get("total_xp") instanceof Number n ? n.intValue() : 0,
                    "streak", row.get("streak_days") instanceof Number n ? n.intValue() : 0,
                    "avatarUrl", row.get("avatar_path") != null ? row.get("avatar_path").toString() : "",
                    "isMe", isMe
            ));
            rank++;
        }

        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("scope", normalizedScope);
        out.put("courseId", courseCode != null ? courseCode : (courseId != null ? courseId.toString() : "enrolled_class"));
        out.put("courseName", courseName != null ? courseName
                : (courseCode != null ? "Lớp " + courseCode : "Chưa tham gia lớp học nào"));
        out.put("hasEnrolledClass", courseId != null);
        out.put("weekStartDate", LocalDate.now().toString());
        out.put("myRank", myRank);
        out.put("leaderboard", entries);
        return out;
    }

    @Transactional
    public ChallengeDto createChallenge(UUID challengerId, UUID opponentId, String gameMode, String difficulty, int wagerGems) {
        if (challengerId.equals(opponentId)) {
            throw new IllegalArgumentException("Không thể tự thách đấu chính mình");
        }

        OffsetDateTime now = OffsetDateTime.now();
        int safeWager = Math.max(0, Math.min(100, wagerGems));
        if (safeWager > 0) {
            var wallet = economyService.getWallet(challengerId);
            if (wallet.gems() < safeWager) {
                throw new IllegalStateException("Bạn không đủ Kim cương để đặt cược " + safeWager + " 💎");
            }
        }

        // Prevent mutual duplicate rooms: if opponent already has an active PENDING invite to us, auto-merge!
        List<Map<String, Object>> reversePending = jdbc.queryForList("""
                select id, wager_gems
                from public.pvp_challenges
                where challenger_id = ? and opponent_id = ?
                  and status = 'PENDING'
                  and expires_at > now()
                order by created_at desc
                limit 1
                """, opponentId, challengerId);
        if (!reversePending.isEmpty()) {
            UUID incomingId = (UUID) reversePending.getFirst().get("id");
            int incomingWager = reversePending.getFirst().get("wager_gems") instanceof Number n
                    ? Math.max(0, n.intValue()) : 0;
            if (incomingWager != safeWager) {
                throw new IllegalStateException(
                        incomingWager > 0
                                ? "Bạn ấy đang mời bạn đấu cược " + incomingWager + " 💎. Hãy chấp nhận hoặc từ chối lời mời đang chờ!"
                                : "Bạn ấy đang có lời mời giao hữu chờ bạn phản hồi. Hãy chấp nhận hoặc từ chối trước!"
                );
            }
            return respondChallenge(challengerId, incomingId, true, null);
        }

        // Layer 1 Busy Check: immediately notify Challenger A if Opponent B is in Ranked/PvP or Speaking/Practice!
        String opponentActivity = getEffectiveActivity(opponentId);
        if ("IN_MATCH".equals(opponentActivity)
                || "IN_PRACTICE".equals(opponentActivity)
                || "BUSY".equals(opponentActivity)) {
            List<String> names = jdbc.query(
                    "select coalesce(full_name, 'Người bạn này') from public.profiles where id = ?",
                    (rs, rowNum) -> rs.getString(1),
                    opponentId);
            String oppName = names.isEmpty() ? "Người bạn này" : names.getFirst();
            String busyDetail = switch (opponentActivity) {
                case "IN_MATCH" -> oppName + " hiện đang bận trong một trận đấu khác. Vui lòng thử mời lại sau!";
                case "IN_PRACTICE" -> oppName + " đang bận luyện nói / làm bài tập. Vui lòng thử mời lại sau!";
                default -> oppName + " hiện đang không rảnh để nhận lời mời. Vui lòng thử lại sau!";
            };
            throw new IllegalStateException(busyDetail);
        }

        List<OffsetDateTime> recentCreated = jdbc.query(
                """
                select created_at from public.pvp_challenges
                where challenger_id = ? and opponent_id = ?
                  and status in ('PENDING', 'DECLINED', 'ACCEPTED')
                order by created_at desc
                limit 1
                """,
                (rs, rowNum) -> rs.getObject("created_at", OffsetDateTime.class),
                challengerId, opponentId
        );
        if (!recentCreated.isEmpty() && recentCreated.getFirst() != null) {
            long elapsedSec = java.time.Duration.between(recentCreated.getFirst(), now).getSeconds();
            if (elapsedSec >= 0 && elapsedSec < CHALLENGE_INVITE_COOLDOWN_SECONDS) {
                long remaining = CHALLENGE_INVITE_COOLDOWN_SECONDS - elapsedSec;
                throw new IllegalStateException(
                        "Bạn vừa gửi lời mời cho người bạn này. Vui lòng đợi " + remaining + " giây nữa để gửi lại!");
            }
        }

        // Expire older unresolved PENDING invites between the same pair after cooldown has elapsed
        jdbc.update(
                """
                update public.pvp_challenges
                set status = 'EXPIRED'
                where challenger_id = ? and opponent_id = ? and status = 'PENDING'
                """,
                challengerId, opponentId
        );

        String mode = (gameMode == null || gameMode.isBlank()) ? "SPEED_VOCAB" : gameMode.toUpperCase(Locale.ROOT);
        String diff = (difficulty == null || difficulty.isBlank()) ? "MEDIUM" : difficulty.toUpperCase(Locale.ROOT);
        if (!"SPEED_VOCAB".equals(mode) || !List.of("EASY", "MEDIUM", "HARD").contains(diff)) {
            throw new IllegalArgumentException("Chế độ hoặc trình độ thách đấu không hợp lệ.");
        }
        Integer activePeer = jdbc.queryForObject("select count(*) from public.profiles where id=? and is_active=true", Integer.class, opponentId);
        if (activePeer == null || activePeer != 1) throw new IllegalArgumentException("Không tìm thấy người chơi đang hoạt động.");
        UUID id = UUID.randomUUID();
        String roomCode = "duel_" + id.toString().substring(0, 8);

        jdbc.update("""
                insert into public.pvp_challenges
                  (id, challenger_id, opponent_id, game_mode, difficulty, wager_gems, status, room_code, expires_at)
                values (?, ?, ?, ?, ?, ?, 'PENDING', ?, now() + interval '2 minutes')
                """, id, challengerId, opponentId, mode, diff, safeWager, roomCode);

        String challengerName = jdbc.queryForObject(
                "select coalesce(full_name, 'Bạn học') from public.profiles where id = ?",
                String.class, challengerId);
        notificationService.sendDirectNotice(
                opponentId,
                "PVP_CHALLENGE",
                "⚔️ Lời mời thách đấu 1v1 mới!",
                challengerName + " thách đấu bạn (" + mode + " • " + diff
                        + (safeWager > 0 ? " • Cược " + safeWager + " 💎" : " • Giao hữu") + ")!",
                String.format("{\"challengeId\":\"%s\",\"roomCode\":\"%s\",\"targetAction\":\"PVP_CHALLENGE\"}", id, roomCode)
        );

        return getChallengeById(id);
    }

    @Transactional(readOnly = true)
    public List<ChallengeDto> listMyChallenges(UUID meId) {
        heartbeatPoll(meId);
        return jdbc.query("""
                select c.id, c.challenger_id, cp.full_name as challenger_name,
                       c.opponent_id, op.full_name as opponent_name,
                       c.game_mode, c.difficulty, c.wager_gems, c.status, c.room_code,
                       c.created_at, c.expires_at
                from public.pvp_challenges c
                join public.profiles cp on cp.id = c.challenger_id
                join public.profiles op on op.id = c.opponent_id
                where (c.challenger_id = ? or c.opponent_id = ?)
                  and c.status in ('PENDING', 'ACCEPTED')
                  and c.expires_at > now()
                order by c.created_at desc
                limit 20
                """,
                (rs, rowNum) -> new ChallengeDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("challenger_id", UUID.class),
                        rs.getString("challenger_name"),
                        rs.getObject("opponent_id", UUID.class),
                        rs.getString("opponent_name"),
                        rs.getString("game_mode"),
                        rs.getString("difficulty"),
                        rs.getInt("wager_gems"),
                        rs.getString("status"),
                        rs.getString("room_code"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("expires_at", OffsetDateTime.class)
                ),
                meId, meId);
    }

    @Transactional
    public ChallengeDto respondChallenge(UUID meId, UUID challengeId, boolean accept) {
        return respondChallenge(meId, challengeId, accept, null);
    }

    @Transactional
    public ChallengeDto respondChallenge(UUID meId, UUID challengeId, boolean accept, String declineReason) {
        jdbc.queryForList("select id from public.pvp_challenges where id=? for update", UUID.class, challengeId);
        ChallengeDto challenge = getChallengeById(challengeId);
        if (!challenge.opponentId().equals(meId)) {
            throw new IllegalStateException("Bạn không phải người được thách đấu");
        }
        if (accept && "ACCEPTED".equals(challenge.status())) return challenge;
        if (!"PENDING".equals(challenge.status())
                || (challenge.expiresAt() != null && !challenge.expiresAt().isAfter(OffsetDateTime.now()))) {
            throw new IllegalStateException("Lời mời thách đấu đã hết hạn hoặc bị người gửi hủy.");
        }
        if (accept && challenge.wagerGems() > 0) {
            var wallet = economyService.getWallet(meId);
            if (wallet.gems() < challenge.wagerGems()) {
                throw new IllegalStateException(
                        "Bạn không đủ Kim cương (" + challenge.wagerGems() + " 💎) để nhận trận đấu cược này!");
            }
        }
        String nextStatus = accept ? "ACCEPTED" : "DECLINED";
        int updated = jdbc.update(
                "update public.pvp_challenges set status = ? where id = ? and status = 'PENDING'",
                nextStatus, challengeId);
        if (updated == 0) {
            throw new IllegalStateException("Lời mời thách đấu đã được xử lý trước đó.");
        }

        if (accept) {
            notificationService.sendDirectNotice(
                    challenge.challengerId(),
                    "PVP_CHALLENGE_ACCEPTED",
                    "🔥 " + challenge.opponentName() + " đã nhận lời thách đấu!",
                    "Vào ngay Đấu trường 1v1 phòng " + challenge.roomCode() + " để so tài!",
                    String.format("{\"challengeId\":\"%s\",\"roomCode\":\"%s\",\"targetAction\":\"PVP_CHALLENGE\"}",
                            challengeId, challenge.roomCode())
            );
        } else {
            String safeReason = (declineReason == null || declineReason.isBlank())
                    ? DEFAULT_DECLINE_REASON
                    : declineReason.trim();
            if (safeReason.length() > 160) {
                safeReason = safeReason.substring(0, 160);
            }
            String escapedReason = safeReason.replace("\\", "\\\\").replace("\"", "\\\"");
            notificationService.sendDirectNotice(
                    challenge.challengerId(),
                    "PVP_CHALLENGE_DECLINED",
                    challenge.opponentName() + " tạm từ chối thách đấu",
                    "\"" + safeReason + "\"",
                    String.format("{\"challengeId\":\"%s\",\"reason\":\"%s\",\"targetAction\":\"FRIENDS\"}",
                            challengeId, escapedReason)
            );
        }
        return getChallengeById(challengeId);
    }

    @Transactional(readOnly = true)
    public ChallengeDto getChallenge(UUID meId, UUID id) {
        Integer count = jdbc.queryForObject("select count(*) from public.pvp_challenges where id=? and (challenger_id=? or opponent_id=?)",
                Integer.class, id, meId, meId);
        if (count == null || count == 0) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "Không tìm thấy lời mời của bạn.");
        return getChallengeById(id);
    }

    @Transactional
    public ChallengeDto cancelChallenge(UUID meId, UUID id) {
        jdbc.queryForObject("select pg_advisory_xact_lock(126001)", Object.class);
        ChallengeDto current = getChallenge(meId, id);
        if ("EXPIRED".equals(current.status())) return current;
        int changed = jdbc.update("""
                update public.pvp_challenges set status='EXPIRED' where id=? and status in ('PENDING','ACCEPTED')
                  and not exists (select 1 from public.mobile_pvp_matches where challenge_id=? and player_b is not null and settled_at is null)
                """, id, id);
        if (changed == 0) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "Trận đã bắt đầu hoặc lời mời đã được xử lý.");
        jdbc.update("""
                update public.mobile_pvp_matches set settled_at=now(),expires_at=now()
                where challenge_id=? and player_b is null and settled_at is null
                """, id);
        return getChallengeById(id);
    }

    private ChallengeDto getChallengeById(UUID id) {
        return jdbc.query("""
                select c.id, c.challenger_id, cp.full_name as challenger_name,
                       c.opponent_id, op.full_name as opponent_name,
                       c.game_mode, c.difficulty, c.wager_gems, c.status, c.room_code,
                       c.created_at, c.expires_at
                from public.pvp_challenges c
                join public.profiles cp on cp.id = c.challenger_id
                join public.profiles op on op.id = c.opponent_id
                where c.id = ?
                """,
                (rs, rowNum) -> new ChallengeDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("challenger_id", UUID.class),
                        rs.getString("challenger_name"),
                        rs.getObject("opponent_id", UUID.class),
                        rs.getString("opponent_name"),
                        rs.getString("game_mode"),
                        rs.getString("difficulty"),
                        rs.getInt("wager_gems"),
                        rs.getString("status"),
                        rs.getString("room_code"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("expires_at", OffsetDateTime.class)
                ),
                id).getFirst();
    }
}
