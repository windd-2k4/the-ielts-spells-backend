package com.theieltsspells.aimentor.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StudentEconomyService {

    public record ShopItem(
            String id,
            String name,
            String description,
            String category, // UTILITY | SKIN | TITLE
            int priceGems,
            boolean consumable,
            String badgeEmoji,
            String imageAsset,
            String rarity // COMMON | RARE | EPIC | LEGENDARY
    ) {
        public ShopItem(
                String id,
                String name,
                String description,
                String category,
                int priceGems,
                boolean consumable,
                String badgeEmoji
        ) {
            this(id, name, description, category, priceGems, consumable, badgeEmoji, null, "COMMON");
        }
    }

    public record AchievementReward(
            String milestoneId,
            String label,
            int rewardGems,
            String exclusiveTitleId,
            String exclusiveTitleName
    ) {}

    public record WalletResponse(
            int gems,
            int freezeShields,
            int maxFreezeShields,
            boolean doubleGemActive,
            OffsetDateTime doubleGemUntil,
            int arenaHints,
            String equippedSkin,
            String equippedTitle,
            List<String> ownedItems,
            int pvpRankPoints,
            int pvpWins,
            int pvpLosses,
            int streakDays,
            int longestStreak,
            List<String> claimedRoutineKeysToday,
            List<ShopItem> catalog,
            boolean xpBoostActive,
            OffsetDateTime xpBoostUntil,
            int rankShields,
            int maxRankShields,
            List<String> claimedAchievements
    ) {
        public WalletResponse(
                int gems,
                int freezeShields,
                int maxFreezeShields,
                boolean doubleGemActive,
                OffsetDateTime doubleGemUntil,
                int arenaHints,
                String equippedSkin,
                String equippedTitle,
                List<String> ownedItems,
                int pvpRankPoints,
                int pvpWins,
                int pvpLosses,
                int streakDays,
                int longestStreak,
                List<String> claimedRoutineKeysToday,
                List<ShopItem> catalog
        ) {
            this(gems, freezeShields, maxFreezeShields, doubleGemActive, doubleGemUntil,
                    arenaHints, equippedSkin, equippedTitle, ownedItems, pvpRankPoints,
                    pvpWins, pvpLosses, streakDays, longestStreak, claimedRoutineKeysToday,
                    catalog, false, null, 0, 5, List.of());
        }

        public WalletResponse(
                int gems,
                int freezeShields,
                int maxFreezeShields,
                boolean doubleGemActive,
                OffsetDateTime doubleGemUntil,
                int arenaHints,
                String equippedSkin,
                String equippedTitle,
                List<String> ownedItems,
                int pvpRankPoints,
                int pvpWins,
                int pvpLosses,
                int streakDays,
                int longestStreak,
                List<String> claimedRoutineKeysToday,
                List<ShopItem> catalog,
                int rankShields,
                int maxRankShields
        ) {
            this(gems, freezeShields, maxFreezeShields, doubleGemActive, doubleGemUntil,
                    arenaHints, equippedSkin, equippedTitle, ownedItems, pvpRankPoints,
                    pvpWins, pvpLosses, streakDays, longestStreak, claimedRoutineKeysToday,
                    catalog, false, null, rankShields, maxRankShields, List.of());
        }
    }

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final List<ShopItem> CATALOG = List.of(
            // Vật phẩm Hỗ trợ (UTILITY — long-term Gem Sinks)
            new ShopItem("FREEZE_SHIELD", "Khiên Đóng Băng",
                    "Tự động bảo vệ chuỗi ngày học nếu bạn lỡ bận 1 ngày (tối đa 3 khiên).",
                    "UTILITY", 50, true, "🛡️", "assets/shop/freeze_shield.png", "RARE"),
            new ShopItem("DOUBLE_GEM_15M", "Tinh Thể x2 Kim Cương",
                    "Nhân đôi toàn bộ Kim cương kiếm được trong 15 phút tới.",
                    "UTILITY", 40, true, "💎", "assets/shop/double_gem.png", "RARE"),
            new ShopItem("DOUBLE_XP_30M", "Tinh Thể x2 XP (30p)",
                    "Nhân đôi toàn bộ XP học tập & mini-game trong 30 phút để bứt phá cấp độ.",
                    "UTILITY", 35, true, "⚡", "assets/shop/double_xp.png", "RARE"),
            new ShopItem("ARENA_HINT_PACK", "Gói 3 Gợi Ý Đấu Trường",
                    "Loại bỏ 2 đáp án nhiễu trong Đấu trường PvP & Mini-Game.",
                    "UTILITY", 30, true, "🔍", "assets/shop/arena_hint.png", "COMMON"),
            new ShopItem("RANK_SHIELD", "Khiên Bảo Vệ Rank PvP",
                    "Giữ nguyên điểm RP khi lỡ thua 1 trận Đấu trường Xếp hạng (tối đa 5 khiên).",
                    "UTILITY", 45, true, "⚜️", "assets/shop/rank_shield.png", "EPIC"),

            // Trang phục & Phụ kiện Linh vật (8 bộ đồng bộ cho Spellie & Ignis)
            new ShopItem("SCHOLAR_HAT", "Mũ Học Giả Hoàng Kim",
                    "Mũ nhung tím hồng viền vàng, ngôi sao pha lê và tua rua học giả.",
                    "SKIN", 80, false, "🎓", "assets/shop/scholar_hat_v2.png", "COMMON"),
            new ShopItem("FLAME_CAPE", "Áo Choàng Tinh Tú Hoàng Gia",
                    "Áo choàng tinh tú dệt chỉ vàng tỏa sáng ở Home, Luyện tập & AI Chat.",
                    "SKIN", 120, false, "🧥", "assets/shop/flame_cape.png", "RARE"),
            new ShopItem("CYBER_VISOR", "Kính Tri Thức Pha Lê",
                    "Mắt kính học giả pha lê ánh lam giúp linh vật thêm uyên bác khi giải đề.",
                    "SKIN", 150, false, "👓", "assets/shop/cyber_visor.png", "RARE"),
            new ShopItem("ACADEMIC_QUILL", "Bút Lông Học Thuật",
                    "Ngòi bút ánh hồng, cùng linh vật ghi lại từng điều mới học.",
                    "SKIN", 140, false, "🪶", "assets/shop/academic_quill.png", "RARE"),
            new ShopItem("CROWN_85", "Vương Miện Band 8.5+",
                    "Vương miện vàng nạm sapphire hiển thị trên đầu linh vật & Bảng xếp hạng.",
                    "SKIN", 200, false, "👑", "assets/shop/crown_85.png", "EPIC"),
            new ShopItem("WING_AURA", "Đôi Cánh Khai Sáng",
                    "Đôi cánh pha lê ánh tím vàng biểu tượng cho hành trình bứt phá IELTS.",
                    "SKIN", 260, false, "🪽", "assets/shop/wing_aura.png", "EPIC"),
            new ShopItem("STAR_STAFF", "Trượng Chấm Bài Ánh Sao",
                    "Trượng ngôi sao với pha lê tím, vừa vặn trong từng tư thế.",
                    "SKIN", 300, false, "🪄", "assets/shop/star_staff.png", "EPIC"),
            new ShopItem("ARCHMAGE_ROBE", "Lễ Phục Pháp Sư Tối Thượng",
                    "Trang phục sử thi tối thượng kèm huy hiệu pha lê tím dành cho bậc thầy IELTS.",
                    "SKIN", 330, false, "✨", "assets/shop/archmage_robe.png", "LEGENDARY"),

            // Danh hiệu hiển thị dưới tên (TITLE)
            new ShopItem("TITLE_VOCAB_MASTER", "Danh hiệu: Thợ Săn Từ Vựng",
                    "Danh hiệu hiển thị dưới tên bạn ở Mục Bạn Bè & Đấu Trường 1v1.",
                    "TITLE", 90, false, "📜", "assets/shop/title_scroll.png", "COMMON"),
            new ShopItem("TITLE_COLLOCATION_KING", "Danh hiệu: Bậc Thầy Collocation",
                    "Khẳng định khả năng ghép cụm tự nhiên chuẩn Academic IELTS.",
                    "TITLE", 110, false, "🧩", "assets/shop/title_scroll.png", "RARE"),
            new ShopItem("TITLE_ARENA_LEGEND", "Danh hiệu: Chiến Thần Phản Xạ",
                    "Danh hiệu cao cấp dành cho cao thủ tốc độ Đấu Trường 1v1.",
                    "TITLE", 140, false, "⚔️", "assets/shop/title_crest.png", "RARE"),
            new ShopItem("TITLE_FLUENCY_ACE", "Danh hiệu: Sứ Giả Phát Âm",
                    "Danh hiệu tôn vinh sự tự tin & trôi chảy trong Speaking.",
                    "TITLE", 170, false, "🎙️", "assets/shop/title_crest.png", "EPIC"),
            new ShopItem("TITLE_IELTS_GRANDMASTER", "Danh hiệu: Chinh Phục Band 8.0+",
                    "Danh hiệu danh dự gắn viền vàng dành cho sĩ tử mục tiêu cao.",
                    "TITLE", 220, false, "🏆", "assets/shop/title_crest.png", "EPIC"),
            new ShopItem("TITLE_CELESTIAL_SCHOLAR", "Danh hiệu: Hiền Triết Tinh Tú",
                    "Danh hiệu sử thi tỏa sáng nổi bật nhất trên Bảng Xếp Hạng.",
                    "TITLE", 260, false, "🌟", "assets/shop/title_crest.png", "LEGENDARY")
    );

    private static final List<AchievementReward> ACHIEVEMENTS = List.of(
            // Streak (3 -> 7 -> 30 -> 90 ngày)
            new AchievementReward("STREAK_T1", "Ngọn Lửa Khởi Đầu (3 ngày)", 15, null, null),
            new AchievementReward("STREAK_T2", "Thói Quen Bền Bỉ (7 ngày)", 25, null, null),
            new AchievementReward("STREAK_T3", "Chiến Binh Kỷ Luật (30 ngày)", 45, null, null),
            new AchievementReward("STREAK_T4", "Huyền Thoại Kiên Trì (90 ngày)", 80, "ACH_TITLE_ETERNAL_FLAME", "Người Giữ Lửa Vĩnh Cửu"),

            // Vocab mastery / learning (20 -> 100 -> 300 -> 800)
            new AchievementReward("VOCAB_T1", "Khởi Động Từ Vựng (20 từ)", 15, null, null),
            new AchievementReward("VOCAB_T2", "Săn Từ Học Thuật (100 từ)", 25, null, null),
            new AchievementReward("VOCAB_T3", "Học Giả Ngôn Từ (300 từ)", 45, null, null),
            new AchievementReward("VOCAB_T4", "Kho Tàng Từ Vựng (800 từ)", 80, "ACH_TITLE_WORD_ORACLE", "Kho Tàng Ngôn Từ"),

            // Mini-game mastery (30 -> 150 -> 400 -> 1000)
            new AchievementReward("GAME_T1", "Tia Chớp Tập Sự (30 câu)", 15, null, null),
            new AchievementReward("GAME_T2", "Phản Xạ Sắc Bén (150 câu)", 25, null, null),
            new AchievementReward("GAME_T3", "Bậc Thầy Phản Xạ (400 câu)", 45, null, null),
            new AchievementReward("GAME_T4", "Phản Xạ Siêu Phàm (1000 câu)", 80, "ACH_TITLE_LIGHTNING", "Phản Xạ Siêu Phàm"),

            // PvP Victories (1 -> 10 -> 30 -> 75)
            new AchievementReward("PVP_WIN_T1", "Chiến Thắng Đầu Tay (1 trận)", 15, null, null),
            new AchievementReward("PVP_WIN_T2", "Đấu Sĩ Bất Khuất (10 trận)", 25, null, null),
            new AchievementReward("PVP_WIN_T3", "Thống Lĩnh Đấu Trường (30 trận)", 50, null, null),
            new AchievementReward("PVP_WIN_T4", "Độc Cô Cầu Bại 1v1 (75 trận)", 90, "ACH_TITLE_UNDEFEATED", "Độc Cô Cầu Bại 1v1"),

            // Quick Speaking / Shadowing (3 -> 15 -> 40 -> 100)
            new AchievementReward("SPEAK_T1", "Mở Lời Tự Tin (3 bài nói)", 15, null, null),
            new AchievementReward("SPEAK_T2", "Giọng Nói Lưu Loát (15 bài nói)", 25, null, null),
            new AchievementReward("SPEAK_T3", "Diễn Giả IELTS (40 bài nói)", 45, null, null),
            new AchievementReward("SPEAK_T4", "Hùng Biện Bản Xứ (100 bài nói)", 80, "ACH_TITLE_ORATOR", "Hùng Biện Bản Xứ"),

            // Bilingual Stories (2 -> 8 -> 20 -> 50)
            new AchievementReward("STORY_T1", "Độc Giả Tò Mò (2 truyện)", 15, null, null),
            new AchievementReward("STORY_T2", "Mọt Sách Song Ngữ (8 truyện)", 25, null, null),
            new AchievementReward("STORY_T3", "Khám Phá Văn Hóa (20 truyện)", 45, null, null),
            new AchievementReward("STORY_T4", "Học Giả Đa Văn Hóa (50 truyện)", 80, "ACH_TITLE_STORYTELLER", "Học Giả Đa Văn Hóa"),

            // PvP Rank Tiers (300 -> 600 -> 1000 -> 1500)
            new AchievementReward("RANK_T1", "Đấu Sĩ Bậc Bạc (300 RP)", 20, null, null),
            new AchievementReward("RANK_T2", "Đấu Sĩ Bậc Vàng (600 RP)", 35, null, null),
            new AchievementReward("RANK_T3", "Đấu Sĩ Bạch Kim (1000 RP)", 60, null, null),
            new AchievementReward("RANK_T4", "Vinh Quang Cao Thủ (1500 RP)", 100, "ACH_TITLE_GRAND_CHAMPION", "Huyền Thoại Đấu Trường")
    );

    private static final Map<String, ShopItem> CATALOG_MAP = new HashMap<>();
    private static final Map<String, AchievementReward> ACHIEVEMENT_MAP = new HashMap<>();
    private static final Map<String, String> EXCLUSIVE_TITLES = new HashMap<>();
    static {
        for (ShopItem item : CATALOG) {
            CATALOG_MAP.put(item.id(), item);
        }
        for (AchievementReward ach : ACHIEVEMENTS) {
            ACHIEVEMENT_MAP.put(ach.milestoneId(), ach);
            if (ach.exclusiveTitleId() != null && ach.exclusiveTitleName() != null) {
                EXCLUSIVE_TITLES.put(ach.exclusiveTitleId(), ach.exclusiveTitleName());
            }
        }
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    @PostConstruct
    void ensureExtendedWalletColumns() {
        try {
            jdbc.execute("""
                    alter table if exists public.student_wallets
                      add column if not exists xp_boost_until timestamptz,
                      add column if not exists rank_shields integer not null default 0,
                      add column if not exists claimed_achievements jsonb not null default '[]'::jsonb
                    """);
        } catch (Exception ignored) {}
    }

    @Transactional
    public WalletResponse getWallet(UUID studentId) {
        ensureWalletExists(studentId);
        syncStreakWithFreezeShields(jdbc, studentId, VN_ZONE);
        String todayKey = LocalDate.now(VN_ZONE).toString();
        return jdbc.query("""
                select gems, freeze_shields, double_gem_until, arena_hints,
                       equipped_skin, equipped_title, owned_items::text as owned_json,
                       pvp_rank_points, pvp_wins, pvp_losses,
                       daily_routine_claims::text as claims_json,
                       streak_days, longest_streak,
                       xp_boost_until, rank_shields,
                       claimed_achievements::text as achievements_json
                from public.student_wallets
                where student_id = ?
                """,
                (rs, rowNum) -> {
                    OffsetDateTime doubleUntil = rs.getObject("double_gem_until", OffsetDateTime.class);
                    boolean doubleActive = doubleUntil != null && doubleUntil.isAfter(OffsetDateTime.now());
                    OffsetDateTime xpBoostUntil = rs.getObject("xp_boost_until", OffsetDateTime.class);
                    boolean xpBoostActive = xpBoostUntil != null && xpBoostUntil.isAfter(OffsetDateTime.now());
                    List<String> owned = parseStringList(rs.getString("owned_json"));
                    List<String> claimedAch = parseStringList(rs.getString("achievements_json"));
                    Map<String, List<String>> claims = parseClaimsMap(rs.getString("claims_json"));
                    return new WalletResponse(
                            rs.getInt("gems"),
                            rs.getInt("freeze_shields"),
                            3,
                            doubleActive,
                            doubleUntil,
                            rs.getInt("arena_hints"),
                            rs.getString("equipped_skin"),
                            rs.getString("equipped_title"),
                            owned,
                            rs.getInt("pvp_rank_points"),
                            rs.getInt("pvp_wins"),
                            rs.getInt("pvp_losses"),
                            rs.getInt("streak_days"),
                            rs.getInt("longest_streak"),
                            claims.getOrDefault(todayKey, List.of()),
                            CATALOG,
                            xpBoostActive,
                            xpBoostUntil,
                            rs.getInt("rank_shields"),
                            5,
                            claimedAch
                    );
                },
                studentId).getFirst();
    }

    @Transactional
    public Map<String, Object> claimRoutineReward(UUID studentId, String stepKey) {
        ensureWalletExists(studentId);
        String key = stepKey == null ? "" : stepKey.trim().toUpperCase(Locale.ROOT);
        if (!List.of("GAME", "STORY", "SPEAK", "CHEST", "QUEST_1", "QUEST_2", "QUEST_3").contains(key)) {
            throw new IllegalArgumentException("Invalid routine step key");
        }

        WalletResponse current = getWallet(studentId);
        if (current.claimedRoutineKeysToday().contains(key)) {
            return Map.of("awardedGems", 0, "alreadyClaimed", true, "wallet", current);
        }

        int baseGems = "CHEST".equals(key) ? 25 : 10;
        int multiplier = current.doubleGemActive() ? 2 : 1;
        int awarded = baseGems * multiplier;

        String todayKey = LocalDate.now(VN_ZONE).toString();
        List<String> updatedToday = new ArrayList<>(current.claimedRoutineKeysToday());
        updatedToday.add(key);

        Map<String, List<String>> nextClaims = new LinkedHashMap<>();
        nextClaims.put(todayKey, updatedToday);

        String claimsJson;
        try {
            claimsJson = objectMapper.writeValueAsString(nextClaims);
        } catch (Exception ex) {
            claimsJson = "{}";
        }

        jdbc.update("""
                update public.student_wallets
                set gems = gems + ?,
                    daily_routine_claims = ?::jsonb,
                    streak_days = case
                      when last_active_date = ? then streak_days
                      when last_active_date = ? then streak_days + 1
                      else 1
                    end,
                    longest_streak = greatest(
                      longest_streak,
                      case
                        when last_active_date = ? then streak_days
                        when last_active_date = ? then streak_days + 1
                        else 1
                      end
                    ),
                    last_active_date = ?,
                    updated_at = now()
                where student_id = ?
                """,
                awarded,
                claimsJson,
                LocalDate.now(VN_ZONE),
                LocalDate.now(VN_ZONE).minusDays(1),
                LocalDate.now(VN_ZONE),
                LocalDate.now(VN_ZONE).minusDays(1),
                LocalDate.now(VN_ZONE),
                studentId);

        logTx(studentId, awarded, "ROUTINE_" + key, "Hoàn thành chặng " + key);
        return Map.of("awardedGems", awarded, "alreadyClaimed", false, "wallet", getWallet(studentId));
    }

    @Transactional
    public WalletResponse buyItem(UUID studentId, String itemId) {
        ensureWalletExists(studentId);
        jdbc.queryForObject("select gems from public.student_wallets where student_id=? for update", Integer.class, studentId);
        ShopItem item = CATALOG_MAP.get(itemId);
        if (item == null) {
            throw new IllegalArgumentException("Vật phẩm không tồn tại");
        }
        WalletResponse wallet = getWallet(studentId);
        if (wallet.gems() < item.priceGems()) {
            throw new IllegalStateException("Bạn chưa đủ Kim cương (" + wallet.gems() + "/" + item.priceGems() + " 💎)");
        }

        if ("FREEZE_SHIELD".equals(item.id())) {
            if (wallet.freezeShields() >= wallet.maxFreezeShields()) {
                throw new IllegalStateException("Khiên Đóng Băng đã đạt tối đa (3/3)");
            }
            jdbc.update("""
                    update public.student_wallets
                    set gems = gems - ?, freeze_shields = freeze_shields + 1, updated_at = now()
                    where student_id = ?
                    """, item.priceGems(), studentId);
        } else if ("RANK_SHIELD".equals(item.id())) {
            if (wallet.rankShields() >= 5) throw new IllegalStateException("Đã đạt tối đa 5 Khiên Bảo Vệ Rank.");
            jdbc.update("update public.student_wallets set gems=gems-?,rank_shields=rank_shields+1,updated_at=now() where student_id=?",
                    item.priceGems(), studentId);
        } else if ("DOUBLE_GEM_15M".equals(item.id())) {
            jdbc.update("""
                    update public.student_wallets
                    set gems = gems - ?,
                        double_gem_until = greatest(coalesce(double_gem_until, now()), now()) + interval '15 minutes',
                        updated_at = now()
                    where student_id = ?
                    """, item.priceGems(), studentId);
        } else if ("DOUBLE_XP_30M".equals(item.id())) {
            jdbc.update("""
                    update public.student_wallets
                    set gems = gems - ?,
                        xp_boost_until = greatest(coalesce(xp_boost_until, now()), now()) + interval '30 minutes',
                        updated_at = now()
                    where student_id = ?
                    """, item.priceGems(), studentId);
        } else if ("ARENA_HINT_PACK".equals(item.id())) {
            jdbc.update("""
                    update public.student_wallets
                    set gems = gems - ?, arena_hints = arena_hints + 3, updated_at = now()
                    where student_id = ?
                    """, item.priceGems(), studentId);
        } else {
            if (wallet.ownedItems().contains(item.id())) {
                throw new IllegalStateException("Bạn đã sở hữu vật phẩm này");
            }
            List<String> updatedOwned = new ArrayList<>(wallet.ownedItems());
            updatedOwned.add(item.id());
            String ownedJson;
            try {
                ownedJson = objectMapper.writeValueAsString(updatedOwned);
            } catch (Exception ex) {
                ownedJson = "[]";
            }
            if ("SKIN".equals(item.category())) {
                jdbc.update("""
                        update public.student_wallets
                        set gems = gems - ?, owned_items = ?::jsonb, equipped_skin = ?, updated_at = now()
                        where student_id = ?
                        """, item.priceGems(), ownedJson, item.id(), studentId);
            } else {
                jdbc.update("""
                        update public.student_wallets
                        set gems = gems - ?, owned_items = ?::jsonb, equipped_title = ?, updated_at = now()
                        where student_id = ?
                        """, item.priceGems(), ownedJson, item.name().replace("Danh hiệu: ", ""), studentId);
            }
        }

        logTx(studentId, -item.priceGems(), "SHOP_BUY_" + item.id(), "Mua " + item.name());
        return getWallet(studentId);
    }

    @Transactional
    public WalletResponse useArenaHint(UUID studentId) {
        ensureWalletExists(studentId);
        int updated = jdbc.update("""
                update public.student_wallets
                set arena_hints = arena_hints - 1, updated_at = now()
                where student_id = ? and arena_hints > 0
                """, studentId);
        if (updated == 0) {
            throw new IllegalStateException("Bạn đã hết Gợi Ý Đấu Trường! Hãy ghé Cửa Hàng để mua thêm.");
        }
        logTx(studentId, 0, "ARENA_HINT_USED", "Dùng 1 Gợi ý 50/50 loại bỏ 2 đáp án sai");
        return getWallet(studentId);
    }

    /**
     * Evaluates missed calendar days against Freeze Shields so shields are actually consumed when
     * protecting an active streak, and streaks break cleanly if shields are insufficient.
     */
    public static void syncStreakWithFreezeShields(JdbcTemplate jdbc, UUID studentId, ZoneId zone) {
        if (jdbc == null || studentId == null) return;
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select streak_days, freeze_shields, last_active_date
                from public.student_wallets
                where student_id = ?
                """, studentId);
        if (rows == null || rows.isEmpty()) return;

        Map<String, Object> row = rows.getFirst();
        int streakDays = row.get("streak_days") instanceof Number n ? n.intValue() : 0;
        int shields = row.get("freeze_shields") instanceof Number n ? Math.max(0, n.intValue()) : 0;
        LocalDate lastActive = parseLocalDate(row.get("last_active_date"));
        if (streakDays <= 0 || lastActive == null) return;

        LocalDate today = LocalDate.now(zone != null ? zone : VN_ZONE);
        LocalDate yesterday = today.minusDays(1);
        if (!lastActive.isBefore(yesterday)) return;

        long missedDays = ChronoUnit.DAYS.between(lastActive, today) - 1;
        if (missedDays <= 0) return;

        if (shields >= missedDays) {
            int remaining = shields - (int) missedDays;
            jdbc.update("""
                    update public.student_wallets
                    set freeze_shields = ?, last_active_date = ?, updated_at = now()
                    where student_id = ?
                    """, remaining, yesterday, studentId);
            jdbc.update("""
                    insert into public.gem_transactions (student_id, amount, source, note)
                    values (?, 0, 'FREEZE_SHIELD_USED', ?)
                    """, studentId, "Tự động dùng " + missedDays + " Khiên Đóng Băng bảo vệ chuỗi " + streakDays + " ngày");
        } else {
            jdbc.update("""
                    update public.student_wallets
                    set streak_days = 0, freeze_shields = 0, last_active_date = null, updated_at = now()
                    where student_id = ?
                    """, studentId);
            String note = shields > 0
                    ? "Đã dùng hết " + shields + " khiên nhưng nghỉ " + missedDays + " ngày nên chuỗi " + streakDays + " ngày bị đứt"
                    : "Nghỉ " + missedDays + " ngày không có khiên bảo vệ nên chuỗi " + streakDays + " ngày bị đứt";
            jdbc.update("""
                    insert into public.gem_transactions (student_id, amount, source, note)
                    values (?, 0, 'STREAK_BROKEN', ?)
                    """, studentId, note);
        }
    }

    private static LocalDate parseLocalDate(Object raw) {
        if (raw == null) return null;
        if (raw instanceof LocalDate ld) return ld;
        if (raw instanceof java.sql.Date sd) return sd.toLocalDate();
        try {
            return LocalDate.parse(raw.toString().trim().substring(0, 10));
        } catch (Exception ignored) {
            return null;
        }
    }

    @Transactional
    public WalletResponse equipItem(UUID studentId, String itemId) {
        ensureWalletExists(studentId);
        WalletResponse wallet = getWallet(studentId);
        if (itemId == null || itemId.isBlank() || "NONE".equalsIgnoreCase(itemId)) {
            jdbc.update("update public.student_wallets set equipped_skin = null, updated_at = now() where student_id = ?", studentId);
            return getWallet(studentId);
        }
        if ("NONE_TITLE".equalsIgnoreCase(itemId)) {
            jdbc.update("update public.student_wallets set equipped_title = null, updated_at = now() where student_id = ?", studentId);
            return getWallet(studentId);
        }
        if (EXCLUSIVE_TITLES.containsKey(itemId)) {
            if (!wallet.ownedItems().contains(itemId)) {
                throw new IllegalStateException("Bạn chưa mở khóa danh hiệu thành tựu này");
            }
            jdbc.update("update public.student_wallets set equipped_title = ?, updated_at = now() where student_id = ?",
                    EXCLUSIVE_TITLES.get(itemId), studentId);
            return getWallet(studentId);
        }
        ShopItem item = CATALOG_MAP.get(itemId);
        if (item == null || !wallet.ownedItems().contains(item.id())) {
            throw new IllegalStateException("Bạn chưa sở hữu trang bị này");
        }
        if ("SKIN".equals(item.category())) {
            jdbc.update("update public.student_wallets set equipped_skin = ?, updated_at = now() where student_id = ?",
                    item.id(), studentId);
        } else if ("TITLE".equals(item.category())) {
            jdbc.update("update public.student_wallets set equipped_title = ?, updated_at = now() where student_id = ?",
                    item.name().replace("Danh hiệu: ", ""), studentId);
        }
        return getWallet(studentId);
    }

    @Transactional
    public WalletResponse applyVerifiedPvpResult(
            UUID studentId,
            boolean isVictory,
            boolean isRankedMatch,
            boolean isDraw,
            boolean isSurrender,
            boolean participated
    ) {
        ensureWalletExists(studentId);
        boolean effectiveDraw = !isSurrender && isDraw;
        boolean effectiveVictory = !isSurrender && !effectiveDraw && isVictory;
        int deltaRp = isRankedMatch && !effectiveDraw ? (effectiveVictory ? 25 : -10) : 0;
        if (effectiveVictory && !participated) deltaRp = 0;
        int winInc = (isRankedMatch && effectiveVictory && participated) ? 1 : 0;
        int lossInc = (isRankedMatch && !effectiveVictory && !effectiveDraw) ? 1 : 0;
        int bonusGems = isRankedMatch ? (effectiveVictory ? 15 : 5) : (effectiveVictory ? 5 : 2);
        if (isSurrender || effectiveDraw || !participated) bonusGems = 0;

        Integer shields = jdbc.queryForObject(
                "select rank_shields from public.student_wallets where student_id=? for update",
                Integer.class, studentId);
        WalletResponse current = getWallet(studentId);
        boolean consumeShield = deltaRp < 0 && !isSurrender && shields != null && shields > 0;
        if (consumeShield) deltaRp = 0;
        if (current.doubleGemActive() && bonusGems > 0) bonusGems *= 2;

        jdbc.update("""
                update public.student_wallets
                set gems = gems + ?,
                    pvp_rank_points = greatest(0, pvp_rank_points + ?),
                    pvp_wins = pvp_wins + ?,
                    pvp_losses = pvp_losses + ?,
                    rank_shields = greatest(0, rank_shields - ?),
                    updated_at = now()
                where student_id = ?
                """, bonusGems, deltaRp, winInc, lossInc, consumeShield ? 1 : 0, studentId);

        if (consumeShield) {
            logTx(studentId, 0, "RANK_SHIELD_USED", "Khiên Bảo Vệ Rank tự động giữ nguyên RP sau trận thua 1v1");
        }

        if (bonusGems > 0) {
            String note = isRankedMatch
                    ? (effectiveVictory ? "Thắng trận Đấu trường Xếp hạng" : "Hoàn thành Đấu trường Xếp hạng")
                    : "Đấu giao hữu 1v1";
            logTx(studentId, bonusGems, isRankedMatch ? "PVP_RANKED" : "PVP_FRIENDLY", note);
        }
        return getWallet(studentId);
    }

    /** Legacy helper retained for backward-compatible unit tests & wager settlement. */
    @Transactional
    public WalletResponse recordPvpMatch(
            UUID studentId,
            boolean isVictory,
            boolean isRankedMatch,
            boolean isSurrender,
            String roomCode,
            Integer myScore
    ) {
        return recordPvpMatch(studentId, isVictory, isRankedMatch, isSurrender, false, roomCode, myScore);
    }

    @Transactional
    public WalletResponse recordPvpMatch(
            UUID studentId,
            boolean isVictory,
            boolean isRankedMatch,
            boolean isSurrender,
            boolean isDraw,
            String roomCode,
            Integer myScore
    ) {
        ensureWalletExists(studentId);
        boolean effectiveDraw = !isSurrender && isDraw;
        boolean effectiveVictory = !isSurrender && !effectiveDraw && isVictory;
        int deltaRp = isRankedMatch ? (effectiveVictory ? 25 : (effectiveDraw ? 0 : -10)) : 0;
        int winInc = (isRankedMatch && effectiveVictory) ? 1 : 0;
        int lossInc = (isRankedMatch && !effectiveVictory && !effectiveDraw) ? 1 : 0;
        int bonusGems = isSurrender ? 0 : (isRankedMatch ? (effectiveVictory ? 15 : 5) : (effectiveVictory ? 5 : 2));

        WalletResponse current = getWallet(studentId);
        boolean consumeShield = isRankedMatch && !effectiveVictory && !effectiveDraw && !isSurrender && current.rankShields() > 0;
        if (consumeShield) deltaRp = 0;
        if (current.doubleGemActive() && bonusGems > 0) bonusGems *= 2;

        jdbc.update("""
                update public.student_wallets
                set gems = gems + ?,
                    pvp_rank_points = greatest(0, pvp_rank_points + ?),
                    pvp_wins = pvp_wins + ?,
                    pvp_losses = pvp_losses + ?,
                    rank_shields = greatest(0, rank_shields - ?),
                    updated_at = now()
                where student_id = ?
                """, bonusGems, deltaRp, winInc, lossInc, consumeShield ? 1 : 0, studentId);

        if (consumeShield) {
            logTx(studentId, 0, "RANK_SHIELD_USED", "Khiên Bảo Vệ Rank tự động giữ nguyên RP sau trận thua 1v1");
        }
        if (bonusGems > 0) {
            String note = isRankedMatch
                    ? (effectiveVictory ? "Thắng trận Đấu trường Xếp hạng" : "Hoàn thành Đấu trường Xếp hạng")
                    : "Đấu giao hữu 1v1";
            logTx(studentId, bonusGems, isRankedMatch ? "PVP_RANKED" : "PVP_FRIENDLY", note);
        }
        if (roomCode != null && !roomCode.isBlank()) {
            settleChallengeWagerIfApplicable(studentId, effectiveVictory, effectiveDraw, roomCode.trim(), myScore);
        }
        return getWallet(studentId);
    }

    private void settleChallengeWagerIfApplicable(
            UUID studentId,
            boolean isVictory,
            boolean isDraw,
            String roomCode,
            Integer myScore
    ) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, challenger_id, opponent_id, wager_gems, status
                from public.pvp_challenges
                where room_code = ?
                  and (challenger_id = ? or opponent_id = ?)
                order by created_at desc
                limit 1
                """, roomCode, studentId, studentId);
        if (rows.isEmpty()) return;

        Map<String, Object> ch = rows.getFirst();
        UUID challengeId = (UUID) ch.get("id");
        UUID challengerId = (UUID) ch.get("challenger_id");
        UUID opponentId = (UUID) ch.get("opponent_id");
        String status = String.valueOf(ch.get("status"));
        int wager = ch.get("wager_gems") instanceof Number n ? Math.max(0, n.intValue()) : 0;

        if (myScore != null) {
            if (studentId.equals(challengerId)) {
                jdbc.update("update public.pvp_challenges set challenger_score = ? where id = ?", myScore, challengeId);
            } else {
                jdbc.update("update public.pvp_challenges set opponent_score = ? where id = ?", myScore, challengeId);
            }
        }

        if (!"ACCEPTED".equals(status) && !"PENDING".equals(status)) return;
        if (isDraw) {
            jdbc.update("""
                    update public.pvp_challenges
                    set status = 'COMPLETED', winner_id = null
                    where id = ? and status in ('ACCEPTED', 'PENDING')
                    """, challengeId);
            return;
        }
        UUID winnerId = isVictory ? studentId : (studentId.equals(challengerId) ? opponentId : challengerId);
        UUID loserId = winnerId.equals(challengerId) ? opponentId : challengerId;

        int settled = jdbc.update("""
                update public.pvp_challenges
                set status = 'COMPLETED', winner_id = ?
                where id = ? and status in ('ACCEPTED', 'PENDING')
                """, winnerId, challengeId);

        if (settled > 0 && wager > 0) {
            addGems(winnerId, wager, "PVP_WAGER_WIN", "Thắng cược thách đấu " + roomCode);
            ensureWalletExists(loserId);
            jdbc.update("""
                    update public.student_wallets
                    set gems = greatest(0, gems - ?), updated_at = now()
                    where student_id = ?
                    """, wager, loserId);
            logTx(loserId, -wager, "PVP_WAGER_LOSS", "Cược thách đấu " + roomCode);
        }
    }

    @Transactional
    public Map<String, Object> claimAchievementReward(UUID studentId, String milestoneId) {
        ensureWalletExists(studentId);
        String key = milestoneId == null ? "" : milestoneId.trim().toUpperCase(Locale.ROOT);
        AchievementReward reward = ACHIEVEMENT_MAP.get(key);
        if (reward == null) {
            throw new IllegalArgumentException("Cột mốc thành tựu không tồn tại");
        }
        WalletResponse current = getWallet(studentId);
        if (current.claimedAchievements().contains(key)) {
            return Map.of(
                    "awardedGems", 0,
                    "alreadyClaimed", true,
                    "unlockedTitle", "",
                    "wallet", current
            );
        }

        List<String> updatedAch = new ArrayList<>(current.claimedAchievements());
        updatedAch.add(key);

        List<String> updatedOwned = new ArrayList<>(current.ownedItems());
        String unlockedTitle = "";
        if (reward.exclusiveTitleId() != null && !updatedOwned.contains(reward.exclusiveTitleId())) {
            updatedOwned.add(reward.exclusiveTitleId());
            unlockedTitle = reward.exclusiveTitleName() != null ? reward.exclusiveTitleName() : "";
        }

        String achJson;
        String ownedJson;
        try {
            achJson = objectMapper.writeValueAsString(updatedAch);
            ownedJson = objectMapper.writeValueAsString(updatedOwned);
        } catch (Exception ex) {
            achJson = "[]";
            ownedJson = "[]";
        }

        jdbc.update("""
                update public.student_wallets
                set gems = gems + ?,
                    claimed_achievements = ?::jsonb,
                    owned_items = ?::jsonb,
                    updated_at = now()
                where student_id = ?
                """, reward.rewardGems(), achJson, ownedJson, studentId);

        logTx(studentId, reward.rewardGems(), "ACHIEVEMENT_" + key, "Nhận thưởng thành tựu: " + reward.label());
        return Map.of(
                "awardedGems", reward.rewardGems(),
                "alreadyClaimed", false,
                "unlockedTitle", unlockedTitle,
                "wallet", getWallet(studentId)
        );
    }

    @Transactional
    public void addGems(UUID studentId, int delta, String source, String note) {
        ensureWalletExists(studentId);
        jdbc.update("update public.student_wallets set gems = greatest(0, gems + ?), updated_at = now() where student_id = ?",
                delta, studentId);
        logTx(studentId, delta, source, note);
    }

    private void ensureWalletExists(UUID studentId) {
        jdbc.update("""
                insert into public.student_wallets (student_id, gems)
                values (?, 30)
                on conflict (student_id) do nothing
                """, studentId);
    }

    private void logTx(UUID studentId, int amount, String source, String note) {
        jdbc.update("""
                insert into public.gem_transactions (student_id, amount, source, note)
                values (?, ?, ?, ?)
                """, studentId, amount, source, note);
    }

    private List<String> parseStringList(String json) {
        try {
            if (json != null && !json.isBlank()) {
                return objectMapper.readValue(json, new TypeReference<>() {});
            }
        } catch (Exception ignored) {}
        return List.of();
    }

    private Map<String, List<String>> parseClaimsMap(String json) {
        try {
            if (json != null && !json.isBlank()) {
                return objectMapper.readValue(json, new TypeReference<>() {});
            }
        } catch (Exception ignored) {}
        return Map.of();
    }
}
