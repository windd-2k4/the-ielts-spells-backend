package com.theieltsspells.testing.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record CrawlSelectedRequest(
        @NotEmpty(message = "Vui lòng chọn ít nhất một bài để crawl")
        List<@NotBlank(message = "URL bài viết không hợp lệ") String> urls
) {}
