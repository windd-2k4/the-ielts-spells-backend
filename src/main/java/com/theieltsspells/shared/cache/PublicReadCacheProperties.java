package com.theieltsspells.shared.cache;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Data
@Component
@ConfigurationProperties("app.public-read-cache")
public class PublicReadCacheProperties {
    private boolean enabled;
    private String host = "localhost";
    private int port = 6379;
    private String username = "";
    private String password = "";
    private boolean ssl;
    private String namespace = "ielts:public-read:v1";
    private Duration timeout = Duration.ofMillis(300);
    private Duration retryDelay = Duration.ofSeconds(5);
    private Duration cmsTtl = Duration.ofSeconds(60);
    private Duration dictionaryTtl = Duration.ofHours(6);
    private Duration suggestTtl = Duration.ofMinutes(5);
}
