package com.theieltsspells.attendance.infrastructure.zoom;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import java.util.List;

@Component @ConfigurationProperties(prefix="app.zoom") @Getter @Setter
public class ZoomProperties {
    private boolean enabled;
    private String mode = "CLOUD";
    private boolean workerEnabled = true;
    private String accountId = "";
    private String clientId = "";
    private String clientSecret = "";
    private String webhookSecret = "";
    private List<String> downloadHosts = List.of("zoom.us", "zoom.com");
    public boolean configured() { return enabled && !accountId.isBlank() && !webhookSecret.isBlank() && (basic() || (!clientId.isBlank() && !clientSecret.isBlank())); }
    public boolean basic() { return "BASIC".equalsIgnoreCase(mode); }
}
