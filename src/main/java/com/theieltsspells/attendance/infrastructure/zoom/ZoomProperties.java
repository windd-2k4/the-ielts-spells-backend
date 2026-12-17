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
    private String hostId = "";
    private ZoomSettingsStore settingsStore;
    @org.springframework.beans.factory.annotation.Autowired
    public void useSettingsStore(ZoomSettingsStore store) { this.settingsStore = store; }
    private ZoomSettingsStore.Settings saved() { return settingsStore == null ? null : settingsStore.read(); }
    public boolean isEnabled() { var s = saved(); return s == null ? enabled : s.enabled(); }
    public String getMode() { var s = saved(); return s == null ? mode : s.mode(); }
    public String getAccountId() { var s = saved(); return s == null ? accountId : s.accountId(); }
    public String getClientId() { var s = saved(); return s == null ? clientId : s.clientId(); }
    public String getClientSecret() { var s = saved(); return s == null ? clientSecret : s.clientSecret(); }
    public String getWebhookSecret() { var s = saved(); return s == null ? webhookSecret : s.webhookSecret(); }
    public String getHostId() { var s = saved(); return s == null ? hostId : s.hostId(); }
    private List<String> downloadHosts = List.of("zoom.us", "zoom.com");
    public boolean apiConfigured() { return isEnabled() && !getAccountId().isBlank() && !getClientId().isBlank() && !getClientSecret().isBlank(); }
    public boolean configured() { return isEnabled() && !getAccountId().isBlank() && !getWebhookSecret().isBlank() && (basic() || apiConfigured()); }
    public boolean basic() { return "BASIC".equalsIgnoreCase(getMode()); }
}
