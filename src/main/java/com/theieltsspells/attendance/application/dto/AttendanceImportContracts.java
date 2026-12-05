package com.theieltsspells.attendance.application.dto;

import com.theieltsspells.shared.persistence.enums.AttendanceStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class AttendanceImportContracts {
    private AttendanceImportContracts() {}
    public record Rules(@Min(1) @Max(100) Integer minimumAttendancePercent,
                        @Min(0) @Max(240) Integer lateMinutes, @Min(0) @Max(240) Integer earlyLeaveMinutes,
                        @NotBlank @Size(max=80) String timeZone, boolean confirmed,
                        OffsetDateTime updatedAt) {}
    public record Preview(String fingerprint, boolean alreadyImported, Rules rules,
                          List<Row> rows, List<String> warnings) {}
    public record Row(String key, String displayName, String email, int interactionCount,
                      OffsetDateTime joinedAt, OffsetDateTime leftAt, Integer durationSeconds,
                      UUID suggestedStudentId, AttendanceStatus suggestedStatus, String warning) {}
    public record Choice(@NotBlank String key, UUID studentId, @NotNull AttendanceStatus status) {}
    public record Confirm(@NotBlank String fingerprint, @NotEmpty List<@Valid Choice> choices) {}
    public record Receipt(UUID id, OffsetDateTime importedAt, String source, Object metadata) {}
}
