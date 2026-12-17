package com.theieltsspells.dictionary.infrastructure;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.dictionary")
@Getter
@Setter
public class DictionaryProperties {
    private String seedPath = "./data/dictionary/dictionary_entries.jsonl.gz";
    private String sqliteBundlePath = "./data/dictionary/ielts_dict.sqlite";
    private String libretranslateUrl = "http://localhost:5000";
    private String libretranslateApiKey = "";
    private boolean seedOnStartup = true;
    // Public LLM calls have no anonymous Hybrid identity/consent contract; fail closed by default.
    private boolean publicAiFallbackEnabled = false;
    private boolean publicOnlineEnabled = true;
    private int publicOnlineRequestsPerMinute = 30;
    private int publicOnlineConcurrentRequests = 2;
}
