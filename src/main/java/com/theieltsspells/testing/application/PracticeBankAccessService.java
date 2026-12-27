package com.theieltsspells.testing.application;

import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.web.PageResponse;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.AccessStatus;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CodeCounts;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CodeDetail;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CodeSummary;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CodeUser;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CreateCodeRequest;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CreatedCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PracticeBankAccessService {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String SUMMARY_SELECT = """
            select code.id, code.code_prefix, code.class_name, code.kind,
              code.duration_months, code.max_users, code.first_activated_at,
              code.expires_at, code.created_at,
              (select count(*) from public.practice_bank_access_grants grant_row
               where grant_row.code_id = code.id and grant_row.revoked_at is null) active_users
            from public.practice_bank_access_codes code
            """;

    private final JdbcTemplate jdbc;

    @Transactional
    public CreatedCode create(CreateCodeRequest request, UUID actorId) {
        String kind = request.kind() == null ? "" : request.kind().trim().toUpperCase(Locale.ROOT);
        if (!kind.equals("CLASS") && !kind.equals("INTERNAL")) {
            throw new BusinessRuleException("Loại mã không hợp lệ");
        }
        if (kind.equals("CLASS") && request.durationMonths() == null) {
            throw new BusinessRuleException("Mã lớp cần thời hạn từ 1 đến 24 tháng");
        }
        if (kind.equals("INTERNAL") && request.durationMonths() != null) {
            throw new BusinessRuleException("Mã nội bộ không có thời hạn");
        }
        String className = request.className() == null ? "" : request.className().trim();
        if (className.isEmpty() || className.length() > 160) {
            throw new BusinessRuleException("Cần nhập tên lớp hoặc nhóm tối đa 160 ký tự");
        }
        if (request.maxUsers() == null || request.maxUsers() < 1 || request.maxUsers() > 10000) {
            throw new BusinessRuleException("Số tài khoản tối đa phải từ 1 đến 10000");
        }
        if (kind.equals("CLASS") && (request.durationMonths() < 1 || request.durationMonths() > 24)) {
            throw new BusinessRuleException("Thời hạn mã lớp phải từ 1 đến 24 tháng");
        }
        String code = newCode();
        UUID id = jdbc.queryForObject("""
                insert into public.practice_bank_access_codes
                  (code_hash, code_prefix, class_name, kind, duration_months, max_users, created_by)
                values (?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, hash(code), code.substring(0, 7), className, kind,
                request.durationMonths(), request.maxUsers(), actorId);
        return new CreatedCode(detailSummary(id), code);
    }

    @Transactional(readOnly = true)
    public CodeCounts counts() {
        return jdbc.queryForObject("""
                select count(*) total, count(*) filter (
                  where (expires_at is null or expires_at > now()) and active_users < max_users
                ) available
                from (
                """ + SUMMARY_SELECT + ") codes",
                (rs, row) -> new CodeCounts(rs.getLong("total"), rs.getLong("available")));
    }

    @Transactional(readOnly = true)
    public PageResponse<CodeSummary> list(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(50, Math.max(1, size));
        Long total = jdbc.queryForObject("select count(*) from public.practice_bank_access_codes", Long.class);
        List<CodeSummary> items = jdbc.query(SUMMARY_SELECT + " order by code.created_at desc, code.id limit ? offset ?",
                this::mapSummary, safeSize, safePage * safeSize);
        long count = total == null ? 0 : total;
        int totalPages = (int) Math.ceil((double) count / safeSize);
        return new PageResponse<>(items, safePage, safeSize, count, totalPages,
                safePage == 0, safePage + 1 >= totalPages);
    }

    @Transactional(readOnly = true)
    public CodeDetail detail(UUID id) {
        CodeSummary summary = detailSummary(id);
        List<CodeUser> users = jdbc.query("""
                select grant_row.user_id, profile.full_name, profile.email,
                  grant_row.redeemed_at, grant_row.revoked_at
                from public.practice_bank_access_grants grant_row
                join public.profiles profile on profile.id = grant_row.user_id
                where grant_row.code_id = ?
                order by grant_row.redeemed_at desc
                """, (rs, ignored) -> new CodeUser(
                rs.getObject("user_id", UUID.class), rs.getString("full_name"), rs.getString("email"),
                rs.getObject("redeemed_at", OffsetDateTime.class),
                rs.getObject("revoked_at", OffsetDateTime.class)), id);
        return new CodeDetail(summary, users);
    }

    @Transactional
    public AccessStatus redeem(String enteredCode, UUID userId) {
        String normalized = normalize(enteredCode);
        var codes = jdbc.query("""
                select id, kind, duration_months, max_users, first_activated_at, expires_at
                from public.practice_bank_access_codes where code_hash = ? for update
                """, (rs, ignored) -> new RedeemableCode(
                rs.getObject("id", UUID.class), rs.getString("kind"),
                rs.getObject("duration_months", Integer.class), rs.getInt("max_users"),
                rs.getObject("first_activated_at", OffsetDateTime.class),
                rs.getObject("expires_at", OffsetDateTime.class)), hash(normalized));
        if (codes.isEmpty()) throw new BusinessRuleException("Mã không hợp lệ");
        RedeemableCode code = codes.getFirst();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (code.expiresAt() != null && !code.expiresAt().isAfter(now)) {
            throw new ConflictException("Mã đã hết hạn");
        }
        List<OffsetDateTime> existing = jdbc.query("""
                select revoked_at from public.practice_bank_access_grants
                where code_id = ? and user_id = ?
                """, (rs, ignored) -> rs.getObject("revoked_at", OffsetDateTime.class), code.id(), userId);
        if (!existing.isEmpty()) {
            if (existing.getFirst() != null) throw new ConflictException("Tài khoản này đã bị thu hồi quyền từ mã này");
            return status(userId);
        }
        Integer activeUsers = jdbc.queryForObject("""
                select count(*) from public.practice_bank_access_grants
                where code_id = ? and revoked_at is null
                """, Integer.class, code.id());
        if (activeUsers != null && activeUsers >= code.maxUsers()) {
            throw new ConflictException("Mã đã đủ số lượng người dùng");
        }
        if (code.firstActivatedAt() == null) {
            OffsetDateTime expiresAt = code.kind().equals("CLASS") ? now.plusMonths(code.durationMonths()) : null;
            jdbc.update("""
                    update public.practice_bank_access_codes
                    set first_activated_at = ?, expires_at = ? where id = ?
                    """, now, expiresAt, code.id());
        }
        jdbc.update("""
                insert into public.practice_bank_access_grants (code_id, user_id, redeemed_at)
                values (?, ?, ?)
                """, code.id(), userId, now);
        return status(userId);
    }

    @Transactional
    public void revoke(UUID codeId, UUID userId) {
        int updated = jdbc.update("""
                update public.practice_bank_access_grants set revoked_at = now()
                where code_id = ? and user_id = ? and revoked_at is null
                """, codeId, userId);
        if (updated == 0) throw new ResourceNotFoundException("Không tìm thấy quyền đang hoạt động của tài khoản này");
    }

    @Transactional(readOnly = true)
    public AccessStatus status(UUID userId) {
        var rows = jdbc.query("""
                select code.class_name, code.kind, code.expires_at
                from public.practice_bank_access_grants grant_row
                join public.practice_bank_access_codes code on code.id = grant_row.code_id
                where grant_row.user_id = ? and grant_row.revoked_at is null
                  and (code.kind = 'INTERNAL' or code.expires_at > now())
                order by case when code.kind = 'INTERNAL' then 0 else 1 end,
                  code.expires_at desc nulls last limit 1
                """, (rs, ignored) -> new AccessStatus(true, rs.getString("class_name"),
                rs.getString("kind"), rs.getObject("expires_at", OffsetDateTime.class)), userId);
        return rows.isEmpty() ? new AccessStatus(false, null, null, null) : rows.getFirst();
    }

    @Transactional(readOnly = true)
    public void requireAccess(UUID userId) {
        if (!status(userId).hasAccess()) {
            throw new AccessDeniedException("Nhập mã để mở ngân hàng đề Reading và Listening");
        }
    }

    private CodeSummary detailSummary(UUID id) {
        var rows = jdbc.query(SUMMARY_SELECT + " where code.id = ?", this::mapSummary, id);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy mã truy cập");
        return rows.getFirst();
    }

    private CodeSummary mapSummary(ResultSet rs, int ignored) throws SQLException {
        return new CodeSummary(rs.getObject("id", UUID.class), rs.getString("code_prefix"),
                rs.getString("class_name"), rs.getString("kind"),
                rs.getObject("duration_months", Integer.class), rs.getInt("max_users"),
                rs.getInt("active_users"), rs.getObject("first_activated_at", OffsetDateTime.class),
                rs.getObject("expires_at", OffsetDateTime.class), rs.getObject("created_at", OffsetDateTime.class));
    }

    private static String newCode() {
        StringBuilder result = new StringBuilder("LR-");
        for (int index = 0; index < 12; index++) {
            if (index == 4 || index == 8) result.append('-');
            result.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return result.toString();
    }

    private static String normalize(String value) {
        String result = value == null ? "" : value.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        if (!result.matches("LR[A-HJ-NP-Z2-9]{12}")) throw new BusinessRuleException("Mã không hợp lệ");
        return "LR-" + result.substring(2, 6) + "-" + result.substring(6, 10) + "-" + result.substring(10);
    }

    private static String hash(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    private record RedeemableCode(UUID id, String kind, Integer durationMonths, int maxUsers,
                                  OffsetDateTime firstActivatedAt, OffsetDateTime expiresAt) {}
}
