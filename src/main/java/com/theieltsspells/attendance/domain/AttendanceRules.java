package com.theieltsspells.attendance.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "attendance_rules")
@Getter @Setter
public class AttendanceRules {
    @Id private UUID courseId;
    private Integer minimumAttendancePercent;
    private Integer lateMinutes;
    private Integer earlyLeaveMinutes;
    private String timeZone = "Asia/Ho_Chi_Minh";
    private boolean confirmed;
    private UUID updatedBy;
    private OffsetDateTime updatedAt;
}
