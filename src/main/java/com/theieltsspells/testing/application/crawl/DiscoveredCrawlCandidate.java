package com.theieltsspells.testing.application.crawl;

public record DiscoveredCrawlCandidate(
        String sourceTestId,
        String title,
        String sourceUrl,
        boolean alreadyCrawled
) {}
