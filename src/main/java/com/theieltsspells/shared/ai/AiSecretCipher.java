package com.theieltsspells.shared.ai;

import com.theieltsspells.shared.application.BusinessRuleException;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

@Component
public class AiSecretCipher {
    private final String master;

    public AiSecretCipher(Environment environment) {
        String configured = environment.getProperty("APP_ENCRYPTION_KEY", "");
        master = configured.isBlank() ? environment.getProperty("SEPAY_MASTER_KEY", "") : configured;
    }

    public boolean available() { return master.length() >= 32 && !master.contains("default-dev-master-key"); }

    public String encrypt(String value) { return crypt(value, true); }
    public String decrypt(String value) { return crypt(value, false); }

    private String crypt(String value, boolean encrypt) {
        if (!available()) throw new BusinessRuleException("Cần cấu hình APP_ENCRYPTION_KEY tối thiểu 32 ký tự trên máy chủ để quản lý API key.");
        try {
            var key = new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(master.getBytes(StandardCharsets.UTF_8)), "AES");
            byte[] iv;
            byte[] input;
            if (encrypt) {
                iv = new byte[12]; new SecureRandom().nextBytes(iv);
                input = value.getBytes(StandardCharsets.UTF_8);
            } else {
                String[] parts = value.split(":");
                if (parts.length != 4 || !parts[0].equals("enc") || !parts[1].equals("v1")) throw new IllegalArgumentException();
                iv = Base64.getDecoder().decode(parts[2]); input = Base64.getDecoder().decode(parts[3]);
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] output = cipher.doFinal(input);
            return encrypt ? "enc:v1:" + Base64.getEncoder().encodeToString(iv) + ":" + Base64.getEncoder().encodeToString(output)
                    : new String(output, StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new BusinessRuleException("Không thể xử lý API key đã mã hóa. Kiểm tra khóa mã hóa trên máy chủ.");
        }
    }
}
