package com.theieltsspells.attendance.application;

import com.theieltsspells.attendance.infrastructure.zoom.*;
import com.theieltsspells.shared.application.BusinessRuleException;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service @RequiredArgsConstructor
public class ZoomConnectionService {
    private final ZoomProperties props;
    private final ZoomSettingsStore store;
    private final ZoomApiClient zoom;
    public record View(boolean enabled, String mode, boolean configured, boolean apiConfigured,
                       boolean encryptionReady, String accountId, String clientId, String hostId,
                       boolean hasClientSecret, boolean hasWebhookSecret) {}
    public record Update(boolean enabled, @NotBlank @Pattern(regexp="BASIC|CLOUD") String mode,
                         @NotBlank @Size(max=200) String accountId, @NotBlank @Size(max=200) String clientId,
                         @Size(max=2000) String clientSecret, @Size(max=2000) String webhookSecret,
                         @NotBlank @Size(max=254) String hostId) {
        @Override public String toString() { return "ZoomConnectionUpdate[redacted]"; }
    }
    public View view() {
        return new View(props.isEnabled(), props.getMode(), props.configured(), props.apiConfigured(), store.encryptionReady(),
                props.getAccountId(), props.getClientId(), props.getHostId(), !props.getClientSecret().isBlank(), !props.getWebhookSecret().isBlank());
    }
    public View save(Update request) {
        String secret = request.clientSecret() == null || request.clientSecret().isBlank() ? props.getClientSecret() : request.clientSecret();
        String webhook = request.webhookSecret() == null || request.webhookSecret().isBlank() ? props.getWebhookSecret() : request.webhookSecret();
        if (secret.isBlank() || webhook.isBlank()) throw new BusinessRuleException("Cần Client Secret và Webhook Secret khi kết nối lần đầu.");
        store.save(new ZoomSettingsStore.Settings(request.enabled(), request.mode(), request.accountId().strip(), request.clientId().strip(), secret, webhook, request.hostId().strip()));
        return view();
    }
    public void check() {
        try { zoom.host(); }
        catch (ZoomApiClient.Failure e) { throw failure(e); }
    }
    static BusinessRuleException failure(ZoomApiClient.Failure e) {
        return new BusinessRuleException(switch (e.code) {
            case "NOT_CONFIGURED", "NO_HOST" -> "Cần hoàn tất kết nối Zoom và chọn tài khoản chủ trì trong Cấu hình → Zoom.";
            case "ZOOM_AUTH" -> "Zoom từ chối xác thực. Kiểm tra thông tin ứng dụng và trạng thái kích hoạt.";
            case "ZOOM_PERMISSION" -> "Ứng dụng Zoom thiếu quyền thực hiện thao tác này. Kiểm tra quyền tài khoản và scopes.";
            case "WRONG_HOST" -> "Phòng không thuộc tài khoản chủ trì đã cấu hình. Hãy mở bằng tài khoản Zoom phù hợp.";
            default -> "Chưa thực hiện được yêu cầu với Zoom. Kiểm tra kết nối và thử lại.";
        });
    }
}
