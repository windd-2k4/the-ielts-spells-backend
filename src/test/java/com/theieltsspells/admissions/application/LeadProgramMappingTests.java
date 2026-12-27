package com.theieltsspells.admissions.application;

import com.theieltsspells.admissions.application.dto.CreateConsultationRequest;
import com.theieltsspells.admissions.domain.Lead;
import com.theieltsspells.admissions.infrastructure.persistence.LeadRepository;
import com.theieltsspells.identity.StudentAccessService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LeadProgramMappingTests {
    @Test
    void kickstartConsultationUsesCurrentCourseNameAndDuration() {
        LeadRepository leads = mock(LeadRepository.class);
        when(leads.saveAndFlush(any(Lead.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var service = new LeadApplicationService(leads, mock(StudentAccessService.class));

        service.createConsultation(new CreateConsultationRequest(
                "Nguyễn An", "0901234567", null, "0-3.0", new BigDecimal("5.0"), "kickstart", null));

        var saved = ArgumentCaptor.forClass(Lead.class);
        verify(leads).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getInterestedProgram()).isEqualTo("IELTS Kickstart (32 buổi)");
    }
}
