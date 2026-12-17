package com.theieltsspells.attendance.infrastructure.zoom;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.BusinessRuleException;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** Dedicated Zoom encryption key; never depends on payment integration secrets. */
@Component
public class ZoomSettingsStore {
    public record Settings(boolean enabled, String mode, String accountId, String clientId,
                           String clientSecret, String webhookSecret, String hostId) {
        @Override public String toString() { return "ZoomSettings[redacted]"; }
    }
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String master;
    public ZoomSettingsStore(JdbcTemplate jdbc, ObjectMapper json, Environment environment) {
        this.jdbc = jdbc; this.json = json;
        this.master = environment.getProperty("ZOOM_SETTINGS_KEY", "");
    }
    public boolean encryptionReady() { return master.length() >= 32; }
    public Settings read() {
        var values = jdbc.queryForList("select encrypted_settings from zoom_connection_settings where id=1", String.class);
        if (values.isEmpty()) return null;
        try { return json.readValue(crypt(values.getFirst(), false), Settings.class); }
        catch (Exception e) { throw new BusinessRuleException("Không đọc được cấu hình Zoom. Kiểm tra khóa mã hóa Zoom trên máy chủ."); }
    }
    @Transactional
    public void save(Settings settings) {
        try {
            var encrypted = crypt(json.writeValueAsString(settings), true);
            jdbc.update("insert into zoom_connection_settings(id,encrypted_settings) values(1,?) on conflict(id) do update set encrypted_settings=excluded.encrypted_settings,updated_at=now()", encrypted);
        } catch (BusinessRuleException e) { throw e; }
        catch (Exception e) { throw new BusinessRuleException("Không lưu được cấu hình Zoom."); }
    }
    private String crypt(String value, boolean encrypt) throws Exception {
        if (!encryptionReady()) throw new BusinessRuleException("Cần đặt ZOOM_SETTINGS_KEY tối thiểu 32 ký tự trên máy chủ để lưu kết nối Zoom.");
        byte[] iv = new byte[12], input;
        if (encrypt) { new SecureRandom().nextBytes(iv); input = value.getBytes(StandardCharsets.UTF_8); }
        else { var parts = value.split(":"); iv = Base64.getDecoder().decode(parts[0]); input = Base64.getDecoder().decode(parts[1]); }
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(master.getBytes(StandardCharsets.UTF_8)), "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD("zoom-connection-v1".getBytes(StandardCharsets.UTF_8));
        var output = cipher.doFinal(input);
        return encrypt ? Base64.getEncoder().encodeToString(iv) + ":" + Base64.getEncoder().encodeToString(output) : new String(output, StandardCharsets.UTF_8);
    }
}
