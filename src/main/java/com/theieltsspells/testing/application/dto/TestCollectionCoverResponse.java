package com.theieltsspells.testing.application.dto;

import java.time.OffsetDateTime;

public record TestCollectionCoverResponse(String collection, String label, String imageUrl, OffsetDateTime updatedAt) {}
