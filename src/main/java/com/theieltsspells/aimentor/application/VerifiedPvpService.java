package com.theieltsspells.aimentor.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.*;

/** Only this service can turn an authenticated game into rank/reward changes. */
@Service
public class VerifiedPvpService {
    private static final Logger log = LoggerFactory.getLogger(VerifiedPvpService.class);
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final StudentEconomyService economy;
    private final JsonNode bank;

    public VerifiedPvpService(JdbcTemplate jdbc, ObjectMapper json, StudentEconomyService economy) throws java.io.IOException {
        this.jdbc = jdbc;
        this.json = json;
        this.economy = economy;
        try (var input = new ClassPathResource("pvp/speed-vocab.json").getInputStream()) {
            bank = json.readTree(input);
        }
    }

    private record Match(UUID id, UUID a, UUID b, String difficulty, boolean ranked,
                         UUID challenge, ArrayNode questions, ObjectNode sa, ObjectNode sb,
                         OffsetDateTime start, OffsetDateTime expiry, OffsetDateTime settled, UUID winner) {}

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    @Transactional
    public Map<String, Object> join(UUID user, String difficulty, UUID challengeId) {
        if (!Set.of("EASY", "MEDIUM", "HARD").contains(difficulty)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trình độ không hợp lệ.");
        }
        // Serialize only matchmaking; gameplay locks its own match row.
        jdbc.queryForObject("select pg_advisory_xact_lock(126001)", Object.class);
        for (UUID expired : jdbc.queryForList("""
                select id from public.mobile_pvp_matches where (player_a=? or player_b=?)
                and player_b is not null and settled_at is null and expires_at<=now()
                """, UUID.class, user, user)) settleIfDue(lock(expired, user));
        var activeLive = jdbc.queryForList("""
                select id from public.mobile_pvp_matches where (player_a=? or player_b=?)
                  and player_b is not null and settled_at is null and expires_at > now()
                order by expires_at desc limit 1
                """, UUID.class, user, user);
        if (!activeLive.isEmpty()) return view(lock(activeLive.getFirst(), user), user);

        UUID opponent = null;
        if (challengeId != null) {
            var invites = jdbc.queryForList("""
                    select challenger_id, opponent_id, difficulty from public.pvp_challenges
                    where id=? and status='ACCEPTED' and expires_at>now()
                      and (challenger_id=? or opponent_id=?) for update
                    """, challengeId, user, user);
            if (invites.isEmpty()) throw conflict("Lời mời chưa được chấp nhận hoặc đã hết hạn.");
            var invite = invites.getFirst();
            UUID a = (UUID) invite.get("challenger_id"), b = (UUID) invite.get("opponent_id");
            opponent = user.equals(a) ? b : a;
            difficulty = invite.get("difficulty").toString();
        }
        List<UUID> waiting = challengeId == null
                ? jdbc.queryForList("""
                    select id from public.mobile_pvp_matches where player_b is null
                      and player_a<>? and ranked=true and difficulty=? and settled_at is null
                      and expires_at>now() order by expires_at limit 1 for update
                    """, UUID.class, user, difficulty)
                : jdbc.queryForList("""
                    select id from public.mobile_pvp_matches where challenge_id=? for update
                    """, UUID.class, challengeId);
        if (!waiting.isEmpty()) {
            Match match = read(waiting.getFirst());
            if (match.settled != null || match.expiry.isBefore(OffsetDateTime.now())) throw conflict("Trận đã kết thúc.");
            if (match.b == null && !match.a.equals(user)) {
                if (opponent != null && !match.a.equals(opponent)) throw conflict("Sai người chơi.");
                jdbc.update("""
                        update public.mobile_pvp_matches
                        set settled_at=now(), expires_at=now()
                        where player_a=? and player_b is null and settled_at is null and id<>?
                          and (challenge_id is null or not exists (
                              select 1 from public.pvp_challenges c
                              where c.id=challenge_id and c.status='ACCEPTED' and c.expires_at>now()
                          ))
                        """, user, match.id);
                var start = OffsetDateTime.now().plusNanos(3_300_000_000L);
                if (challengeId != null) reserveWager(match, user);
                jdbc.update("update public.mobile_pvp_matches set player_b=?, started_at=?, expires_at=? where id=?",
                        user, start, start.plusSeconds(45), match.id);
                log.info("PvP matched: matchId={}, difficulty={}, playerA={}, playerB={}", match.id, difficulty, match.a, user);
            }
            return view(lock(match.id, user), user);
        }
        if (challengeId == null) {
            jdbc.update("""
                    update public.mobile_pvp_matches
                    set settled_at=now(), expires_at=now()
                    where player_a=? and player_b is null and settled_at is null
                      and (
                          (ranked=true and difficulty<>?)
                          or (challenge_id is not null and not exists (
                              select 1 from public.pvp_challenges c
                              where c.id=challenge_id and c.status='ACCEPTED' and c.expires_at>now()
                          ))
                      )
                    """, user, difficulty);
            var existingWaiting = jdbc.queryForList("""
                    select id from public.mobile_pvp_matches
                    where player_a=? and player_b is null and ranked=true and difficulty=?
                      and settled_at is null and expires_at > now()
                    order by expires_at desc limit 1
                    """, UUID.class, user, difficulty);
            if (!existingWaiting.isEmpty()) {
                return view(lock(existingWaiting.getFirst(), user), user);
            }
        } else {
            jdbc.update("""
                    update public.mobile_pvp_matches
                    set settled_at=now(), expires_at=now()
                    where player_a=? and player_b is null and settled_at is null and challenge_id is null
                    """, user);
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into public.mobile_pvp_matches(id,player_a,difficulty,ranked,challenge_id,questions,expires_at)
                values (?,?,?,?,?,?::jsonb,now()+interval '60 seconds')
                """, id, user, difficulty, challengeId == null, challengeId, questions(difficulty).toString());
        log.info("PvP waiting room created: matchId={}, difficulty={}, ranked={}, playerA={}", id, difficulty, challengeId == null, user);
        return view(read(id), user);
    }

    private ArrayNode questions(String difficulty) {
        List<JsonNode> pool = new ArrayList<>();
        for (String level : switch (difficulty) {
            case "EASY" -> List.of("A1", "A2");
            case "HARD" -> List.of("C1", "C2");
            default -> List.of("B1", "B2");
        }) bank.path(level).forEach(pool::add);
        Collections.shuffle(pool);
        ArrayNode chosen = json.createArrayNode();
        pool.stream().limit(100).forEach(q -> {
            ObjectNode copy = q.deepCopy();
            List<JsonNode> options = new ArrayList<>();
            copy.path("options").forEach(options::add);
            Collections.shuffle(options);
            copy.set("options", json.valueToTree(options));
            chosen.add(copy);
        });
        if (chosen.isEmpty()) throw conflict("Chưa có câu hỏi cho trình độ này.");
        return chosen;
    }

    @Transactional
    public Map<String, Object> get(UUID user, UUID id) {
        Match match = lock(id, user);
        settleIfDue(match);
        return view(read(id), user);
    }

    @Transactional
    public Map<String, Object> answer(UUID user, UUID id, int index, String option) {
        Match match = lock(id, user);
        settleIfDue(match);
        match = read(id);
        ObjectNode state = state(match, user);
        int currentIndex = state.path("index").asInt();
        if (index == currentIndex - 1 && option.equals(state.path("lastOption").asText())) {
            return view(match, user); // Response lost: replay without scoring twice.
        }
        long now = System.currentTimeMillis();
        if (match.start == null || now < match.start.toInstant().toEpochMilli()
                || match.settled != null || now >= match.expiry.toInstant().toEpochMilli()
                || index != currentIndex || index >= match.questions.size()
                || now < state.path("nextAt").asLong()) throw conflict("Câu trả lời không còn hợp lệ.");
        JsonNode question = match.questions.get(index);
        boolean offered = false;
        for (JsonNode value : question.path("options")) offered |= option.equals(value.asText());
        if (!offered) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Đáp án không hợp lệ.");
        boolean correct = option.equals(question.path("correctMeaning").asText());
        int combo = correct ? state.path("combo").asInt() + 1 : 0;
        int wrong = correct ? 0 : state.path("wrong").asInt() + 1;
        int score = Math.max(0, state.path("score").asInt() + (correct ? 15 + Math.min(15, combo * 3) : -10));
        state.put("index", index + 1).put("score", score).put("combo", combo).put("wrong", wrong)
                .put("maxCombo", Math.max(combo, state.path("maxCombo").asInt()))
                .put("correct", state.path("correct").asInt() + (correct ? 1 : 0))
                .put("lastCorrect", correct).put("lastOption", option)
                .put("nextAt", now + (correct ? 280 : wrong >= 2 ? 1800 : 1200));
        saveState(match, user, state);
        return view(read(id), user);
    }

    @Transactional
    public Map<String, Object> leave(UUID user, UUID id) {
        Match match = lock(id, user);
        if (match.settled == null) {
            if (match.b == null) {
                jdbc.update("update public.mobile_pvp_matches set settled_at=now(),expires_at=now() where id=?", id);
            } else if (match.expiry.isAfter(OffsetDateTime.now())) {
                saveState(match, user, state(match, user).put("surrender", true));
                settle(read(id));
            } else settle(match);
        }
        return view(read(id), user);
    }

    @Transactional
    public Map<String, Object> cancelWaiting(UUID user, UUID id) {
        Match match = lock(id, user);
        if (match.b != null) {
            settleIfDue(match);
            return view(read(id), user);
        }
        return leave(user, id);
    }

    private void settleIfDue(Match match) {
        if (match.b != null && match.settled == null && !match.expiry.isAfter(OffsetDateTime.now())) settle(match);
    }

    private int finalScore(ObjectNode state) {
        int answered = state.path("index").asInt(), correct = state.path("correct").asInt();
        return state.path("score").asInt() + (correct >= 5 && correct >= answered * .8 ? 20 : 0);
    }

    private void settle(Match match) {
        if (match.settled != null) return;
        boolean sa = match.sa.path("surrender").asBoolean(), sb = match.sb.path("surrender").asBoolean();
        int a = finalScore(match.sa), b = finalScore(match.sb);
        UUID winner = sa ? match.b : sb ? match.a : a == b ? null : a > b ? match.a : match.b;
        // Stable lock order also protects wager reservation/settlement under concurrent calls.
        for (UUID uid : List.of(match.a, match.b).stream().sorted().toList()) {
            economy.getWallet(uid);
            jdbc.queryForObject("select gems from public.student_wallets where student_id=? for update", Integer.class, uid);
        }
        economy.applyVerifiedPvpResult(match.a, match.a.equals(winner), match.ranked, winner == null, sa, match.sa.path("index").asInt() > 0);
        economy.applyVerifiedPvpResult(match.b, match.b.equals(winner), match.ranked, winner == null, sb, match.sb.path("index").asInt() > 0);
        if (match.challenge != null) {
            int wager = wager(match.challenge);
            if (wager > 0) {
                if (winner == null) {
                    economy.addGems(match.a, wager, "PVP_WAGER_RETURN", "Hoàn cược trận hòa");
                    economy.addGems(match.b, wager, "PVP_WAGER_RETURN", "Hoàn cược trận hòa");
                } else economy.addGems(winner, wager * 2, "PVP_WAGER_WIN", "Kết quả trận đã được xác thực");
            }
            UUID challenger = jdbc.queryForObject("select challenger_id from public.pvp_challenges where id=?", UUID.class, match.challenge);
            jdbc.update("update public.pvp_challenges set status='COMPLETED',challenger_score=?,opponent_score=?,winner_id=? where id=?",
                    match.a.equals(challenger) ? a : b, match.a.equals(challenger) ? b : a, winner, match.challenge);
        }
        jdbc.update("update public.mobile_pvp_matches set settled_at=now(),winner_id=? where id=?", winner, match.id);
    }

    private int wager(UUID challenge) {
        return jdbc.queryForObject("select wager_gems from public.pvp_challenges where id=?", Integer.class, challenge);
    }

    private void reserveWager(Match match, UUID second) {
        int wager = wager(match.challenge);
        if (wager == 0) return;
        for (UUID uid : List.of(match.a, second).stream().sorted().toList()) {
            economy.getWallet(uid);
            int gems = jdbc.queryForObject("select gems from public.student_wallets where student_id=? for update", Integer.class, uid);
            if (gems < wager) throw conflict("Một người chơi không đủ Kim cương cược.");
        }
        for (UUID uid : List.of(match.a, second)) economy.addGems(uid, -wager, "PVP_WAGER_HOLD", "Giữ cược cho trận đã chấp nhận");
    }

    private Match lock(UUID id, UUID user) {
        var ids = jdbc.queryForList("select id from public.mobile_pvp_matches where id=? and (player_a=? or player_b=?) for update",
                UUID.class, id, user, user);
        if (ids.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy trận của bạn.");
        return read(id);
    }

    @Transactional
    public Map<String, Object> hint(UUID user, UUID id) {
        Match match = lock(id, user);
        settleIfDue(match);
        match = read(id);
        ObjectNode mine = state(match, user);
        int index = mine.path("index").asInt();
        if (match.b == null || match.settled != null || match.start.isAfter(OffsetDateTime.now())
                || index >= match.questions.size() || mine.path("hintCount").asInt() >= 2
                || mine.path("hintIndex").asInt(-1) == index) throw conflict("Không thể dùng gợi ý ở câu này.");
        economy.getWallet(user);
        int count = jdbc.update("update public.student_wallets set arena_hints=arena_hints-1 where student_id=? and arena_hints>0", user);
        if (count != 1) throw conflict("Bạn đã hết Gợi ý Đấu trường.");
        JsonNode question = match.questions.get(index);
        ArrayNode eliminated = json.createArrayNode();
        for (JsonNode option : question.path("options")) {
            if (!option.asText().equals(question.path("correctMeaning").asText()) && eliminated.size() < 2) eliminated.add(option);
        }
        mine.put("hintCount", mine.path("hintCount").asInt() + 1).put("hintIndex", index).set("eliminated", eliminated);
        saveState(match, user, mine);
        return view(read(id), user);
    }

    private Match read(UUID id) {
        return jdbc.queryForObject("select * from public.mobile_pvp_matches where id=?", (rs, n) -> {
            try {
                return new Match(id, rs.getObject("player_a", UUID.class), rs.getObject("player_b", UUID.class),
                        rs.getString("difficulty"), rs.getBoolean("ranked"), rs.getObject("challenge_id", UUID.class),
                        (ArrayNode) json.readTree(rs.getString("questions")), (ObjectNode) json.readTree(rs.getString("state_a")),
                        (ObjectNode) json.readTree(rs.getString("state_b")), rs.getObject("started_at", OffsetDateTime.class),
                        rs.getObject("expires_at", OffsetDateTime.class), rs.getObject("settled_at", OffsetDateTime.class),
                        rs.getObject("winner_id", UUID.class));
            } catch (java.io.IOException e) { throw new IllegalStateException("Invalid saved PvP state", e); }
        }, id);
    }

    private ObjectNode state(Match match, UUID user) { return user.equals(match.a) ? match.sa : match.sb; }
    private void saveState(Match match, UUID user, ObjectNode state) {
        jdbc.update("update public.mobile_pvp_matches set " + (user.equals(match.a) ? "state_a" : "state_b") + "=?::jsonb where id=?",
                state.toString(), match.id);
    }

    private Map<String, Object> view(Match match, UUID user) {
        ObjectNode mine = state(match, user), theirs = user.equals(match.a) ? match.sb : match.sa;
        UUID opponent = user.equals(match.a) ? match.b : match.a;
        boolean finished = match.settled != null;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", match.id);
        result.put("status", finished ? "FINISHED" : match.b == null ? "WAITING" : "PLAYING");
        result.put("ranked", match.ranked);
        result.put("score", finished ? finalScore(mine) : mine.path("score").asInt());
        result.put("opponentScore", finished ? finalScore(theirs) : theirs.path("score").asInt());
        result.put("combo", mine.path("combo").asInt());
        result.put("maxCombo", mine.path("maxCombo").asInt());
        result.put("correctCount", mine.path("correct").asInt());
        result.put("wrongCount", mine.path("index").asInt() - mine.path("correct").asInt());
        result.put("accuracyBonus", finished ? finalScore(mine) - mine.path("score").asInt() : 0);
        result.put("surrendered", mine.path("surrender").asBoolean());
        result.put("opponentCombo", theirs.path("combo").asInt());
        result.put("index", mine.path("index").asInt());
        result.put("lastCorrect", mine.path("lastCorrect").asBoolean());
        result.put("opponentSurrendered", theirs.path("surrender").asBoolean());
        result.put("eliminatedOptions", mine.path("hintIndex").asInt(-1) == mine.path("index").asInt()
                ? mine.path("eliminated") : json.createArrayNode());
        result.put("lockMs", Math.max(0, mine.path("nextAt").asLong() - System.currentTimeMillis()));
        if (opponent != null) {
            result.put("opponentId", opponent);
            String opponentName = jdbc.queryForList(
                    "select nullif(trim(full_name), '') from public.profiles where id=?",
                    String.class, opponent
            ).stream().filter(Objects::nonNull).findFirst().orElse("Bạn học");
            result.put("opponentName", opponentName);
        }
        if (match.start != null) result.put("startsAt", match.start);
        result.put("startsInMs", match.start == null ? 0 : Math.max(0, match.start.toInstant().toEpochMilli() - System.currentTimeMillis()));
        result.put("remainingMs", Math.max(0, match.expiry.toInstant().toEpochMilli() - System.currentTimeMillis()));
        result.put("expiresAt", match.expiry);
        if (!finished && match.b != null && mine.path("index").asInt() < match.questions.size()) {
            ObjectNode question = match.questions.get(mine.path("index").asInt()).deepCopy();
            question.remove("correctMeaning");
            result.put("question", question);
        }
        if (finished) {
            result.put("draw", match.winner == null);
            result.put("victory", user.equals(match.winner));
            result.put("wallet", economy.getWallet(user));
        }
        return result;
    }
}
