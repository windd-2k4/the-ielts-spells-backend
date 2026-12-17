package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.aimentor.infrastructure.access.AiAccessRepository;
import com.theieltsspells.shared.ai.AiProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiConnectionsEligibilityTests {
    @Mock AiAccessRepository repository;
    @Mock PersonalAiCipher cipher;
    @InjectMocks AiConnectionsService service;
    final UUID owner=UUID.randomUUID();

    @Test void activeSystemLearnerDoesNotNeedAgeOrPersonalSetup() {
        when(repository.isActiveStudent(owner)).thenReturn(true);
        assertThatCode(()->service.requireSystemTutorEligible(owner,AiProvider.OPENAI)).doesNotThrowAnyException();
        verifyNoInteractions(cipher);
        verify(repository).provider(AiProvider.OPENAI);
    }
    @Test void inactiveOrMissingStudentIsStillDeniedForSystemChat() {
        assertThatThrownBy(()->service.requireSystemTutorEligible(owner,AiProvider.OPENAI)).isInstanceOf(AiAccessException.class);
    }
    @Test void legacyMinimumAgeMetadataDoesNotRestrictPersonalAccess() {
        personal(true,true,Instant.now());
        when(repository.isActiveStudent(owner)).thenReturn(true);
        assertThatCode(()->service.requireEligible(owner,AiProvider.OPENAI)).doesNotThrowAnyException();
    }
    @Test void personalAccessKillSwitchStillDenies() {
        personal(false,true,Instant.now());
        assertThatThrownBy(()->service.requireEligible(owner,AiProvider.OPENAI)).isInstanceOf(AiAccessException.class);
    }
    @Test void unreviewedPersonalProviderStillDenies() {
        personal(true,true,null);
        assertThatThrownBy(()->service.requireEligible(owner,AiProvider.OPENAI)).isInstanceOf(AiAccessException.class);
    }
    @Test void disabledPersonalProviderStillDenies() {
        personal(true,false,Instant.now());
        assertThatThrownBy(()->service.requireEligible(owner,AiProvider.OPENAI)).isInstanceOf(AiAccessException.class);
    }
    @Test void inactiveStudentStillDeniedWithApprovedPersonalProvider() {
        personal(true,true,Instant.now());
        assertThatThrownBy(()->service.requireEligible(owner,AiProvider.OPENAI)).isInstanceOf(AiAccessException.class);
    }
    private void personal(boolean enabled,boolean providerEnabled,Instant reviewed) {
        when(repository.configuration(anyBoolean())).thenReturn(new Configuration(enabled,50,100000,2,0,false,"qa",10,20000));
        when(repository.provider(AiProvider.OPENAI)).thenReturn(new ProviderApproval(AiProvider.OPENAI,providerEnabled,100,List.of("qa-model"),"https://example.test/terms","QA",reviewed,0,false));
    }
}
