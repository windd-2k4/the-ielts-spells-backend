package com.theieltsspells.shared.ai;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class AiSecretCipherTests {
    @Test void authenticatedEncryptionIsRandomAndRejectsWrongKey() {
        var cipher=new AiSecretCipher(new MockEnvironment().withProperty("APP_ENCRYPTION_KEY","test-master-key-at-least-32-characters-long"));
        String first=cipher.encrypt("test-api-key"),second=cipher.encrypt("test-api-key");
        assertThat(first).isNotEqualTo(second).doesNotContain("test-api-key");
        assertThat(cipher.decrypt(first)).isEqualTo("test-api-key");
        var wrong=new AiSecretCipher(new MockEnvironment().withProperty("APP_ENCRYPTION_KEY","different-master-key-at-least-32-characters"));
        assertThatThrownBy(() -> wrong.decrypt(first)).hasMessageNotContaining("test-api-key");
    }
    @Test void failsClosedWithoutARealMasterAndSupportsExistingServerKey() {
        var missing=new AiSecretCipher(new MockEnvironment());
        assertThat(missing.available()).isFalse();
        assertThatThrownBy(() -> missing.encrypt("test-api-key")).hasMessageContaining("APP_ENCRYPTION_KEY");
        var existing=new AiSecretCipher(new MockEnvironment().withProperty("APP_ENCRYPTION_KEY","").withProperty("SEPAY_MASTER_KEY","existing-sepay-master-at-least-32-characters"));
        assertThat(existing.available()).isTrue();
        assertThat(existing.decrypt(existing.encrypt("test-key"))).isEqualTo("test-key");
    }
}
