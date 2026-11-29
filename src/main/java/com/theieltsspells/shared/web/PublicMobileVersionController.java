package com.theieltsspells.shared.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/public/mobile")
@Tag(name = "Public - Mobile App Version")
public class PublicMobileVersionController {

    private final String latestVersion;
    private final String minSupportedVersion;
    private final String storeUrl;
    private final boolean underMaintenance;
    private final String maintenanceTitle;
    private final String maintenanceMessage;

    public PublicMobileVersionController(
            @Value("${app.mobile.latest-version:1.0.0}") String latestVersion,
            @Value("${app.mobile.min-supported-version:1.0.0}") String minSupportedVersion,
            @Value("${app.mobile.store-url:https://theieltsspells.com/app}") String storeUrl,
            @Value("${app.mobile.maintenance:false}") boolean underMaintenance,
            @Value("${app.mobile.maintenance-title:Hệ thống đang bảo trì}") String maintenanceTitle,
            @Value("${app.mobile.maintenance-message:The IELTS Spells đang nâng cấp hạ tầng. Vui lòng quay lại sau.}") String maintenanceMessage
    ) {
        this.latestVersion = latestVersion;
        this.minSupportedVersion = minSupportedVersion;
        this.storeUrl = storeUrl;
        this.underMaintenance = underMaintenance;
        this.maintenanceTitle = maintenanceTitle;
        this.maintenanceMessage = maintenanceMessage;
    }

    @GetMapping("/version-check")
    @Operation(summary = "Kiểm tra phiên bản & trạng thái bảo trì cho ứng dụng Mobile/Web Companion")
    public Map<String, Object> versionCheck(
            @RequestParam(defaultValue = "WEB") String platform,
            @RequestParam(defaultValue = "1.0.0") String currentVersion,
            @RequestParam(defaultValue = "1") String buildNumber
    ) {
        String action;
        if (underMaintenance) {
            action = "MAINTENANCE";
        } else if (compareVersions(currentVersion, minSupportedVersion) < 0) {
            action = "FORCE_UPDATE";
        } else if (compareVersions(currentVersion, latestVersion) < 0) {
            action = "OPTIONAL_UPDATE";
        } else {
            action = "UP_TO_DATE";
        }

        return Map.of(
                "action", action,
                "platform", platform,
                "currentVersion", currentVersion,
                "latestVersion", latestVersion,
                "minSupportedVersion", minSupportedVersion,
                "storeUrl", storeUrl,
                "isUnderMaintenance", underMaintenance,
                "maintenanceTitle", maintenanceTitle,
                "maintenanceMessage", maintenanceMessage,
                "releaseNotes", "• Đồng bộ Ignis & Spellie AI Companion\n• Lộ trình học tập 3 chặng hằng ngày"
        );
    }

    /** Compares dotted semantic version strings such as "0.1.0" and "1.0.0". */
    static int compareVersions(String left, String right) {
        String[] a = sanitizeVersion(left).split("\\.");
        String[] b = sanitizeVersion(right).split("\\.");
        int max = Math.max(a.length, b.length);
        for (int i = 0; i < max; i++) {
            int ai = i < a.length ? parsePart(a[i]) : 0;
            int bi = i < b.length ? parsePart(b[i]) : 0;
            if (ai != bi) {
                return Integer.compare(ai, bi);
            }
        }
        return 0;
    }

    private static String sanitizeVersion(String raw) {
        if (raw == null || raw.isBlank()) return "0.0.0";
        int plus = raw.indexOf('+');
        String core = plus >= 0 ? raw.substring(0, plus) : raw;
        int dash = core.indexOf('-');
        return dash >= 0 ? core.substring(0, dash) : core;
    }

    private static int parsePart(String part) {
        try {
            return Integer.parseInt(part.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
