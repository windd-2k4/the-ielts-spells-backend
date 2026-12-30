package com.theieltsspells.testing.application.dto;

import java.util.List;

public record CrawlSelectedResponse(
        CrawlSourceDto source,
        int requestedCount,
        int crawledCount,
        int skippedKnownCount,
        int skippedIncompleteCount,
        List<String> warnings
) {}
