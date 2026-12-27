package com.theieltsspells.admissions.application.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record CreateConsultationRequest(
        @NotBlank @Size(max = 150) String fullName,
        @NotBlank @Pattern(regexp = "\\+?[0-9]{9,15}", message = "Số điện thoại không hợp lệ") String phone,
        @Email @Size(max = 254) String email,
        @NotNull @Pattern(regexp = "0-3\\.0|3\\.0-5\\.0|5\\.0-6\\.0|6\\.0\\+") String currentLevel,
        @NotNull @DecimalMin("0") @DecimalMax("9") @Digits(integer = 1, fraction = 1) BigDecimal targetBand,
        @NotNull @Pattern(regexp = "kickstart|stepping-stone|foundation-lr|sw-intensive|lr-intensive") String interestedProgram,
        @Size(max = 2000) String notes
) {}
