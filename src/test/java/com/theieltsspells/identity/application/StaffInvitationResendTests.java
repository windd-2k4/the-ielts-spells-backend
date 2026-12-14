package com.theieltsspells.identity.application;

import com.theieltsspells.identity.domain.*;
import com.theieltsspells.identity.infrastructure.*;
import com.theieltsspells.identity.infrastructure.persistence.*;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.persistence.enums.AppRole;
import org.junit.jupiter.api.Test;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class StaffInvitationResendTests {
    private final StaffProfileRepository staff = mock(StaffProfileRepository.class);
    private final StaffInvitationRepository invitations = mock(StaffInvitationRepository.class);
    private final ProfileRepository profiles = mock(ProfileRepository.class);
    private final SupabaseAdminClient supabase = mock(SupabaseAdminClient.class);
    private final StaffInvitationEmailService email = mock(StaffInvitationEmailService.class);
    private final StaffInvitationApplicationService service = new StaffInvitationApplicationService(
            staff, invitations, profiles, mock(UserRoleRepository.class), mock(TeacherProfileRepository.class), supabase, email);

    private StaffInvitation pending() {
        var invitation = new StaffInvitation();
        invitation.setId(UUID.randomUUID());
        invitation.setStaffProfileId(UUID.randomUUID());
        invitation.setEmail("staff@example.invalid");
        invitation.setSupabaseUserId(UUID.randomUUID());
        invitation.setStatus(InvitationStatus.PENDING);
        invitation.setIntendedRole(AppRole.TEACHER);
        invitation.setInvitedAt(OffsetDateTime.now().minusDays(3));
        invitation.setExpiresAt(OffsetDateTime.now().minusDays(1));
        var profile = new StaffProfile();
        profile.setId(invitation.getStaffProfileId());
        profile.setFullName("Staff");
        profile.setEmail(invitation.getEmail());
        profile.setStatus(StaffStatus.INVITED);
        when(invitations.findByIdForUpdate(invitation.getId())).thenReturn(Optional.of(invitation));
        lenient().when(staff.findById(invitation.getStaffProfileId())).thenReturn(Optional.of(profile));
        return invitation;
    }

    @Test
    void resendsPendingInvitationWithoutDeletingOrRecreatingStaff() {
        var invitation = pending();
        when(supabase.inviteStaff(invitation.getEmail(), "Staff"))
                .thenReturn(new SupabaseAdminClient.StaffInvite(invitation.getSupabaseUserId(), "https://example.invalid/new-link"));
        var response = service.resend(invitation.getId());
        verify(email).send(invitation.getEmail(), "Staff", AppRole.TEACHER, "https://example.invalid/new-link");
        assertThat(response.id()).isEqualTo(invitation.getId());
        assertThat(response.staffProfileId()).isEqualTo(invitation.getStaffProfileId());
        assertThat(response.expiresAt()).isAfter(OffsetDateTime.now().plusHours(47));
        verify(staff, never()).save(any());
        verify(staff, never()).delete(any());
        verify(supabase, never()).deleteUser(any());
    }

    @Test
    void failedDeliveryKeepsOldExpiryAndDoesNotDeleteAuthUser() {
        var invitation = pending();
        var expiry = invitation.getExpiresAt();
        when(supabase.inviteStaff(anyString(), anyString()))
                .thenReturn(new SupabaseAdminClient.StaffInvite(invitation.getSupabaseUserId(), "https://example.invalid/new-link"));
        doThrow(new BusinessRuleException("SMTP failed")).when(email).send(anyString(), anyString(), any(), anyString());
        assertThatThrownBy(() -> service.resend(invitation.getId())).hasMessage("SMTP failed");
        assertThat(invitation.getExpiresAt()).isEqualTo(expiry);
        verify(supabase, never()).deleteUser(any());
    }

    @Test
    void doesNotResendAcceptedInvitationOrAMismatchedAuthAccount() {
        var invitation = pending();
        invitation.setStatus(InvitationStatus.ACCEPTED);
        assertThatThrownBy(() -> service.resend(invitation.getId())).hasMessageContaining("đang chờ");
        verifyNoInteractions(supabase);
        invitation.setStatus(InvitationStatus.PENDING);
        when(supabase.inviteStaff(anyString(), anyString()))
                .thenReturn(new SupabaseAdminClient.StaffInvite(UUID.randomUUID(), "https://example.invalid/new-link"));
        assertThatThrownBy(() -> service.resend(invitation.getId())).hasMessageContaining("không khớp");
        verify(email, never()).send(anyString(), anyString(), any(), anyString());
    }

    @Test
    void missingMailConfigurationFailsBeforeCreatingAnyAuthOrBusinessRecord() {
        doThrow(new BusinessRuleException("missing staff SMTP")).when(email).checkConfiguration();
        var request = new com.theieltsspells.identity.application.dto.CreateStaffInvitationRequest(
                "Staff", "staff@example.invalid", null, null, null, null, null, null, AppRole.TEACHER, null, null, null, null);
        assertThatThrownBy(() -> service.createAndInvite(request, UUID.randomUUID(), "admin@example.invalid", "Admin"))
                .hasMessage("missing staff SMTP");
        verifyNoInteractions(staff, invitations, profiles, supabase);
    }
}
