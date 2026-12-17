package com.theieltsspells.aimentor.application.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.util.Base64;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class PersonalAiCipherTests {
    static final String KEY=Base64.getEncoder().encodeToString(new byte[32]);
    PersonalAiCipher cipher(String active,String keys) {
        return new PersonalAiCipher(new MockEnvironment().withProperty("AI_PERSONAL_ACTIVE_KEY_ID",active)
                .withProperty("AI_PERSONAL_ENCRYPTION_KEYS",keys),new ObjectMapper());
    }
    @Test void authenticatedEncryptionBindsOwnerConnectionAndProvider() {
        var c=cipher("test","{\"test\":\""+KEY+"\"}"); var owner=UUID.randomUUID();var id=UUID.randomUUID();
        var first=c.encrypt(owner,id,"OPENAI","fake-canary-credential");
        assertThat(first).doesNotContain("fake-canary-credential").isNotEqualTo(c.encrypt(owner,id,"OPENAI","fake-canary-credential"));
        assertThat(c.decrypt(owner,id,"OPENAI","test",first)).isEqualTo("fake-canary-credential");
        assertThatThrownBy(()->c.decrypt(UUID.randomUUID(),id,"OPENAI","test",first)).isInstanceOf(AiAccessException.class);
        assertThatThrownBy(()->c.decrypt(owner,UUID.randomUUID(),"OPENAI","test",first)).isInstanceOf(AiAccessException.class);
        assertThatThrownBy(()->c.decrypt(owner,id,"GEMINI","test",first)).isInstanceOf(AiAccessException.class);
    }
    @Test void rotationReadsOldKeysAndWritesActiveKey() {
        var old=cipher("old","{\"old\":\""+KEY+"\"}");var id=UUID.randomUUID();var owner=UUID.randomUUID();
        var encrypted=old.encrypt(owner,id,"OPENAI","fake-canary-credential");
        var rotated=cipher("new","{\"old\":\""+KEY+"\",\"new\":\""+KEY+"\"}");
        assertThat(rotated.activeKeyId()).isEqualTo("new");
        assertThat(rotated.decrypt(owner,id,"OPENAI","old",encrypted)).isEqualTo("fake-canary-credential");
        assertThatThrownBy(()->cipher("new","{\"new\":\""+KEY+"\"}").decrypt(owner,id,"OPENAI","old",encrypted)).isInstanceOf(AiAccessException.class);
    }
    @Test void financialOrSystemSecretsAreNeverFallbackKeys() {
        var env=new MockEnvironment().withProperty("SEPAY_MASTER_KEY","fake-financial-test-key-at-least-32-characters")
                .withProperty("APP_ENCRYPTION_KEY","fake-system-test-key-at-least-32-characters");
        assertThat(new PersonalAiCipher(env,new ObjectMapper()).available()).isFalse();
        assertThat(cipher("test","{}").available()).isFalse();
        assertThat(cipher("test","null").available()).isFalse();
        assertThat(cipher("test","{\"test\":null}").available()).isFalse();
    }
}
