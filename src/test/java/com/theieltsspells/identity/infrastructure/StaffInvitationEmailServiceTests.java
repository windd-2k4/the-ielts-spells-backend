package com.theieltsspells.identity.infrastructure;

import com.theieltsspells.shared.persistence.enums.AppRole;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StaffInvitationEmailServiceTests {
    @Test
    void refusesCaptureSmtpAndMissingRealCredentials() {
        var properties = configured();
        properties.setHost("localhost");
        assertThatThrownBy(() -> new StaffInvitationEmailService(properties).checkConfiguration())
                .hasMessageContaining("hộp thư thử");
        properties.setHost("smtp.gmail.com");
        properties.setPassword("");
        assertThatThrownBy(() -> new StaffInvitationEmailService(properties).checkConfiguration())
                .hasMessageContaining("mật khẩu ứng dụng");
    }

    @Test
    void dedicatedStaffSenderLeavesSharedMailBeanUntouched() {
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            var shared = new org.springframework.mail.javamail.JavaMailSenderImpl();
            shared.setHost("existing-mail-server.example.invalid");
            shared.setPort(1025);
            context.registerBean("mailSender", JavaMailSender.class, () -> shared);
            context.registerBean(StaffInvitationMailProperties.class, this::configured);
            context.register(StaffInvitationEmailService.class);
            context.refresh();
            var service = context.getBean(StaffInvitationEmailService.class);
            var dedicated = (org.springframework.mail.javamail.JavaMailSenderImpl)
                    ReflectionTestUtils.getField(service, "mailSender");
            assertThat(context.getBeansOfType(JavaMailSender.class)).hasSize(1);
            assertThat(dedicated).isNotSameAs(shared);
            assertThat(shared.getHost()).isEqualTo("existing-mail-server.example.invalid");
            assertThat(shared.getPort()).isEqualTo(1025);
            assertThat(dedicated.getHost()).isEqualTo("smtp.example.invalid");
            assertThat(dedicated.getJavaMailProperties())
                    .containsEntry("mail.smtp.starttls.required", "true")
                    .containsEntry("mail.smtp.ssl.checkserveridentity", "true")
                    .containsEntry("mail.smtp.connectiontimeout", "5000");
        }
    }

    @Test
    void missingSmtpConfigurationFailsWithoutSending() {
        var service = new StaffInvitationEmailService(new StaffInvitationMailProperties());
        assertThatThrownBy(() -> service.send("test@example.invalid", "Test", AppRole.TEACHER, "https://example.invalid"))
                .hasMessageContaining("Chưa cấu hình SMTP riêng");
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> smtpFailures() {
        return java.util.stream.Stream.of(
                org.junit.jupiter.params.provider.Arguments.of(new org.springframework.mail.MailAuthenticationException("private credential"), "xác thực"),
                org.junit.jupiter.params.provider.Arguments.of(new org.springframework.mail.MailSendException("private recipient", new java.net.ConnectException()), "Không kết nối"),
                org.junit.jupiter.params.provider.Arguments.of(new org.springframework.mail.MailSendException("private recipient", new java.net.SocketTimeoutException()), "quá lâu"),
                org.junit.jupiter.params.provider.Arguments.of(new org.springframework.mail.MailSendException("private recipient", new javax.net.ssl.SSLHandshakeException("private detail")), "bảo mật"),
                org.junit.jupiter.params.provider.Arguments.of(new org.springframework.mail.MailSendException("private recipient", new jakarta.mail.MessagingException("wrapper", new java.net.ConnectException())), "Không kết nối"),
                org.junit.jupiter.params.provider.Arguments.of(new org.springframework.mail.MailSendException("private recipient"), "kiểm tra cấu hình SMTP"));
    }

    @ParameterizedTest
    @MethodSource("smtpFailures")
    void reportsSafeActionableSmtpFailures(RuntimeException failure, String expected) {
        var sender = mock(JavaMailSender.class);
        var service = new StaffInvitationEmailService(configured(), sender);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(failure).when(sender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> service.send("test@example.invalid", "Test", AppRole.TEACHER, "https://example.invalid"))
                .hasMessageContaining(expected).hasMessageNotContaining("private");
    }

    private StaffInvitationMailProperties configured() {
        var properties = new StaffInvitationMailProperties();
        properties.setHost("smtp.example.invalid");
        properties.setUsername("sender@example.invalid");
        properties.setPassword("test-only-password");
        properties.setFrom("sender@example.invalid");
        return properties;
    }

    @Test
    void sendsBrandedInvitationWithActivationLink() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        StaffInvitationEmailService service = new StaffInvitationEmailService(configured(), mailSender);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);

        service.send("teacher@example.com", "Nguyễn Thị Thu", AppRole.ADMIN,
                "https://project.supabase.co/auth/v1/verify?token=test");

        String html = message.getContent().toString();
        assertThat(message.getSubject()).isEqualTo("Bạn được mời gia nhập The IELTS Spells");
        assertThat(html)
                .contains("The IELTS Spells")
                .contains("Nguyễn Thị Thu")
                .contains("Chủ doanh nghiệp / Quản trị vi&ecirc;n")
                .contains("https://project.supabase.co/auth/v1/verify?token=test")
                .contains("#C85F78");
    }
}
