package com.theieltsspells.testing.application.crawl;

import com.theieltsspells.testing.application.dto.CrawlSourceDto;

import java.util.List;
import java.util.Set;

public interface OpenSourceTestCrawler {

    CrawlBatchResult crawl(CrawlSourceDto source, Set<String> knownSourceTestIds);

    CrawlDiscoverBatchResult discover(CrawlSourceDto source, int page, Set<String> knownSourceTestIds);

    CrawlBatchResult crawlSelected(CrawlSourceDto source, List<String> selectedUrls, Set<String> knownSourceTestIds);
}
