package com.theieltsspells.testing.application.dto;

import com.theieltsspells.testing.application.crawl.DiscoveredCrawlCandidate;

import java.util.List;
import java.util.UUID;

public record CrawlDiscoverResponse(
        UUID sourceId,
        String sourceName,
        int page,
        boolean hasMorePages,
        List<DiscoveredCrawlCandidate> items
) {}
