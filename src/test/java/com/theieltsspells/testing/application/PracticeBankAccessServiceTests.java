package com.theieltsspells.testing.application;

import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CreateCodeRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PracticeBankAccessServiceTests {
    @Mock JdbcTemplate jdbc;
    private PracticeBankAccessService service;

    @BeforeEach
    void setUp() {
        service = new PracticeBankAccessService(jdbc);
    }

    @Test
    void rejectsInvalidCodeConfigurationBeforePersisting() {
        UUID admin = UUID.randomUUID();
        assertThrows(BusinessRuleException.class, () -> service.create(
                new CreateCodeRequest("Lớp A", "CLASS", null, 20), admin));
        assertThrows(BusinessRuleException.class, () -> service.create(
                new CreateCodeRequest("Lớp A", "INTERNAL", 3, 20), admin));
        assertThrows(BusinessRuleException.class, () -> service.create(
                new CreateCodeRequest("Lớp A", "CLASS", 3, 0), admin));
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsInvalidRedemptionBeforeDatabaseLookup() {
        assertThrows(BusinessRuleException.class, () -> service.redeem("not-a-code", UUID.randomUUID()));
        verifyNoInteractions(jdbc);
    }

    @Test
    void revocationOnlyUpdatesActiveGrant() {
        UUID codeId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(jdbc.update(anyString(), eq(codeId), eq(userId))).thenReturn(1);

        service.revoke(codeId, userId);

        verify(jdbc).update(anyString(), eq(codeId), eq(userId));
    }

    @Test
    void revocationReportsMissingActiveGrant() {
        UUID codeId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(jdbc.update(anyString(), eq(codeId), eq(userId))).thenReturn(0);
        assertThrows(ResourceNotFoundException.class, () -> service.revoke(codeId, userId));
    }
}
