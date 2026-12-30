package com.theieltsspells.testing.application.crawl;

import java.util.List;

public record CrawlDiscoverBatchResult(
        int page,
        boolean hasMorePages,
        List<DiscoveredCrawlCandidate> items
) {
    public CrawlDiscoverBatchResult {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
