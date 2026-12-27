package com.theieltsspells.testing.application.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class PracticeBankAccessDtos {
    private PracticeBankAccessDtos() {}

    public record CreateCodeRequest(
            @NotBlank @Size(max = 160) String className,
            @NotBlank String kind,
            @Min(1) @Max(24) Integer durationMonths,
            @NotNull @Min(1) @Max(10000) Integer maxUsers
    ) {}

    public record RedeemCodeRequest(@NotBlank String code) {}

    public record CodeCounts(long total, long available) {}

    public record CodeSummary(
            UUID id, String codePrefix, String className, String kind,
            Integer durationMonths, int maxUsers, int activeUsers,
            OffsetDateTime firstActivatedAt, OffsetDateTime expiresAt, OffsetDateTime createdAt
    ) {}

    public record CreatedCode(CodeSummary details, String code) {}

    public record CodeUser(
            UUID userId, String fullName, String email,
            OffsetDateTime redeemedAt, OffsetDateTime revokedAt
    ) {}

    public record CodeDetail(CodeSummary details, List<CodeUser> users) {}

    public record AccessStatus(boolean hasAccess, String className, String kind,
                               OffsetDateTime expiresAt) {}
}
