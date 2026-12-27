package com.theieltsspells.testing.application.dto;

import jakarta.validation.constraints.NotBlank;

public record TestCollectionRequest(@NotBlank String collection) { }
