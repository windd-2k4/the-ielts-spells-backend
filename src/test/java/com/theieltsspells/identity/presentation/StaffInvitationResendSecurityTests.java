package com.theieltsspells.identity.presentation;

import com.theieltsspells.identity.application.ProfileAvatarApplicationService;
import com.theieltsspells.identity.application.StaffInvitationApplicationService;
import com.theieltsspells.shared.security.CourseMembershipLookup;
import com.theieltsspells.shared.security.PermissionPolicy;
import com.theieltsspells.shared.web.PublicApiUrlBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class StaffInvitationResendSecurityTests {
    private AnnotationConfigApplicationContext context;
    private StaffInvitationApplicationService service;
    private StaffInvitationController controller;

    @BeforeEach
    void setUp() {
        service = mock(StaffInvitationApplicationService.class);
        context = new AnnotationConfigApplicationContext();
        context.registerBean(StaffInvitationController.class, () -> new StaffInvitationController(
                service, mock(ProfileAvatarApplicationService.class), mock(PublicApiUrlBuilder.class)));
        context.registerBean("permissionPolicy", PermissionPolicy.class,
                () -> new PermissionPolicy(mock(CourseMembershipLookup.class)));
        context.register(MethodSecurity.class);
        context.refresh();
        controller = context.getBean(StaffInvitationController.class);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        context.close();
    }

    @Test
    void adminCanResend() {
        authenticate("admin");
        UUID id = UUID.randomUUID();
        controller.resend(id);
        verify(service).resend(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"student", "teacher", "admissions", "social_media", "student_support"})
    void otherRolesCannotResend(String role) {
        authenticate(role);
        assertThatThrownBy(() -> controller.resend(UUID.randomUUID()))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }

    private void authenticate(String role) {
        Jwt jwt = Jwt.withTokenValue("test-only").header("alg", "none")
                .subject(UUID.randomUUID().toString()).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority(role))));
    }

    @Configuration
    @EnableMethodSecurity
    static class MethodSecurity {}
}
