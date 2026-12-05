package com.theieltsspells.attendance.domain;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity @Table(name="zoom_attendance_sync_jobs") @Getter @Setter
public class ZoomSyncJob {
    @Id private UUID id;
    private String meetingUuid;
    private String meetingId;
    private OffsetDateTime meetingStartedAt;
    private UUID sessionId;
    private String status;
    private String source = "CLOUD";
    private OffsetDateTime endedAt;
    @JdbcTypeCode(SqlTypes.JSON) private JsonNode chatEvidence;
    private OffsetDateTime autoDraftedAt;
    private int attempts;
    private OffsetDateTime nextAttemptAt;
    private UUID leaseToken;
    private String errorCode;
    @JdbcTypeCode(SqlTypes.JSON) private JsonNode evidence;
    private String evidenceHash;
    @Column(insertable=false,updatable=false) private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
