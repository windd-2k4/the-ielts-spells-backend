package com.theieltsspells.testing.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTestCollectionRequest(@NotBlank @Size(max = 120) String name) { }
