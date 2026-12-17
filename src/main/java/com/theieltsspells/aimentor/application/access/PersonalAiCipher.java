package com.theieltsspells.aimentor.application.access;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

/** Dedicated BYOK key ring. Never reads financial encryption configuration. */
@Component
public class PersonalAiCipher {
    private final String active;
    private final Map<String,String> keys;
    public PersonalAiCipher(Environment environment, ObjectMapper json) {
        active=environment.getProperty("AI_PERSONAL_ACTIVE_KEY_ID", "");
        Map<String,String> parsed;
        try {
            parsed=json.readValue(environment.getProperty("AI_PERSONAL_ENCRYPTION_KEYS", "{}"),new TypeReference<>() { });
            parsed=parsed==null?Map.of():Map.copyOf(parsed);
        }
        catch(Exception ignored) { parsed=Map.of(); }
        keys=parsed;
    }
    public boolean available() {
        try { return active.matches("[a-zA-Z0-9_-]{1,64}") && key(active).length==32; }
        catch(Exception ignored) { return false; }
    }
    public String activeKeyId() { return active; }
    public String encrypt(UUID owner, UUID id, String provider, String value) {
        if(!available()) throw unavailable();
        try {
            byte[] iv=new byte[12]; new SecureRandom().nextBytes(iv);
            Cipher cipher=cipher(Cipher.ENCRYPT_MODE,active,iv,owner,id,provider);
            return Base64.getEncoder().encodeToString(iv)+":"+Base64.getEncoder().encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch(Exception ignored) { throw unavailable(); }
    }
    public String decrypt(UUID owner, UUID id, String provider, String keyId, String ciphertext) {
        try {
            var parts=ciphertext.split(":",-1);
            if(parts.length!=2) throw new IllegalArgumentException();
            return new String(cipher(Cipher.DECRYPT_MODE,keyId,Base64.getDecoder().decode(parts[0]),owner,id,provider)
                    .doFinal(Base64.getDecoder().decode(parts[1])),StandardCharsets.UTF_8);
        } catch(Exception ignored) { throw unavailable(); }
    }
    private byte[] key(String keyId) { return Base64.getDecoder().decode(keys.getOrDefault(keyId,"")); }
    private Cipher cipher(int mode,String keyId,byte[] iv,UUID owner,UUID id,String provider) throws Exception {
        if(iv.length!=12 || key(keyId).length!=32) throw new IllegalArgumentException();
        var cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode,new SecretKeySpec(key(keyId),"AES"),new GCMParameterSpec(128,iv));
        cipher.updateAAD((owner+":"+id+":"+provider).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
    private AiAccessException unavailable() {
        return new AiAccessException(HttpStatus.SERVICE_UNAVAILABLE,"CREDENTIAL_DISABLED","Máy chủ chưa sẵn sàng xử lý khóa AI cá nhân.");
    }
}
