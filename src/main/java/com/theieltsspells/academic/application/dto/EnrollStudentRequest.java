package com.theieltsspells.academic.application.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record EnrollStudentRequest(
        @NotNull UUID courseId,
        @NotNull UUID studentId,
        @Size(max = 2000) String notes,
        com.theieltsspells.shared.persistence.enums.EnrollmentStatus status
) {
    public EnrollStudentRequest(UUID courseId, UUID studentId, String notes) {
        this(courseId, studentId, notes, null);
    }
}
