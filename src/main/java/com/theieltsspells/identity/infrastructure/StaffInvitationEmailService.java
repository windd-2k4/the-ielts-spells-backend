package com.theieltsspells.identity.infrastructure;

import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.persistence.enums.AppRole;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

@Service
@Slf4j
public class StaffInvitationEmailService {
    private final JavaMailSender mailSender;
    private final StaffInvitationMailProperties properties;

    @Autowired
    public StaffInvitationEmailService(StaffInvitationMailProperties properties) {
        this(properties, createSender(properties));
    }

    StaffInvitationEmailService(StaffInvitationMailProperties properties, JavaMailSender sender) {
        this.properties = properties;
        this.mailSender = sender;
    }

    private static JavaMailSender createSender(StaffInvitationMailProperties properties) {
        var sender = new JavaMailSenderImpl();
        sender.setHost(properties.getHost());
        sender.setPort(properties.getPort());
        sender.setUsername(properties.getUsername());
        sender.setPassword(properties.getPassword());
        var smtp = new java.util.Properties();
        smtp.setProperty("mail.smtp.auth", Boolean.toString(properties.isAuth()));
        smtp.setProperty("mail.smtp.starttls.enable", Boolean.toString(properties.isStarttls() && !properties.isSsl()));
        smtp.setProperty("mail.smtp.starttls.required", Boolean.toString(properties.isStarttls() && !properties.isSsl()));
        smtp.setProperty("mail.smtp.ssl.enable", Boolean.toString(properties.isSsl()));
        smtp.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        smtp.setProperty("mail.smtp.connectiontimeout", "5000");
        smtp.setProperty("mail.smtp.timeout", "10000");
        smtp.setProperty("mail.smtp.writetimeout", "10000");
        sender.setJavaMailProperties(smtp);
        return sender;
    }

    public void checkConfiguration() {
        if (properties.getHost().isBlank() || properties.getFrom().isBlank())
            throw new BusinessRuleException("Chưa cấu hình SMTP riêng để gửi mail nhân sự thật (STAFF_INVITATION_MAIL_*)");
        String host = properties.getHost().trim().toLowerCase(java.util.Locale.ROOT);
        if (java.util.Set.of("localhost", "127.0.0.1", "::1", "0.0.0.0", "mailpit", "mailhog").contains(host))
            throw new BusinessRuleException("Mail nhân sự đang trỏ tới hộp thư thử, không thể gửi đến Gmail. Hãy cấu hình SMTP gửi thật");
        if (properties.isAuth() && (properties.getUsername().isBlank() || properties.getPassword().isBlank()))
            throw new BusinessRuleException("Chưa cấu hình tài khoản hoặc mật khẩu ứng dụng cho mail nhân sự");
        if (properties.isAuth() && !properties.isStarttls() && !properties.isSsl())
            throw new BusinessRuleException("Mail nhân sự cần kết nối SMTP bảo mật STARTTLS hoặc SSL");
    }

    public void send(String email, String fullName, AppRole role, String actionLink) {
        checkConfiguration();
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(properties.getFrom(), "The IELTS Spells");
            helper.setTo(email);
            helper.setSubject("Bạn được mời gia nhập The IELTS Spells");
            helper.setText(template(fullName, roleLabel(role), actionLink), true);
            mailSender.send(message);
        } catch (Exception exception) {
            String category = failureCategory(exception);
            // SMTP exception messages can contain recipients, credentials or message content.
            // Keep diagnostics specific to staff invitations and never log the raw exception.
            log.warn("Staff invitation email delivery failed: {}", category);
            throw new BusinessRuleException(switch (category) {
                case "SMTP_AUTHENTICATION" -> "Không thể xác thực máy chủ gửi mail nhân sự. Vui lòng kiểm tra tài khoản SMTP";
                case "SMTP_CONNECTION" -> "Không kết nối được máy chủ gửi mail nhân sự. Vui lòng kiểm tra dịch vụ SMTP";
                case "SMTP_TIMEOUT" -> "Máy chủ gửi mail nhân sự phản hồi quá lâu. Vui lòng thử lại";
                case "SMTP_TLS" -> "Không thiết lập được kết nối bảo mật với máy chủ gửi mail nhân sự";
                default -> "Không thể gửi email lời mời. Vui lòng kiểm tra cấu hình SMTP";
            });
        }
    }

    private String failureCategory(Throwable exception) {
        var pending = new java.util.ArrayDeque<Throwable>();
        var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable, Boolean>());
        pending.add(exception);
        while (!pending.isEmpty() && seen.size() < 32) {
            Throwable current = pending.removeFirst();
            if (!seen.add(current)) continue;
            if (current instanceof MailAuthenticationException || current instanceof AuthenticationFailedException)
                return "SMTP_AUTHENTICATION";
            if (current instanceof java.net.SocketTimeoutException) return "SMTP_TIMEOUT";
            if (current instanceof javax.net.ssl.SSLException) return "SMTP_TLS";
            if (current instanceof java.net.ConnectException || current instanceof java.net.UnknownHostException)
                return "SMTP_CONNECTION";
            if (current.getCause() != null) pending.add(current.getCause());
            if (current instanceof MessagingException mail && mail.getNextException() != null)
                pending.add(mail.getNextException());
        }
        return "SMTP_DELIVERY";
    }

    private String template(String fullName, String role, String actionLink) {
        String name = HtmlUtils.htmlEscape(fullName);
        String safeRole = HtmlUtils.htmlEscape(role);
        String link = HtmlUtils.htmlEscape(actionLink);
        return """
                <!doctype html>
                <html lang="vi"><body style="margin:0;background:#F7F5F4;font-family:Arial,'Segoe UI',sans-serif;color:#292528">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="background:#F7F5F4;padding:32px 12px">
                    <tr><td align="center">
                      <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:620px;background:#FFFFFF;border:1px solid #DED7DA;border-radius:22px;overflow:hidden">
                        <tr><td style="height:8px;background:#C85F78"></td></tr>
                        <tr><td style="padding:34px 38px 12px">
                          <div style="font-size:22px;font-weight:700;letter-spacing:-.4px;color:#AD4C64">The IELTS Spells</div>
                          <div style="margin-top:5px;font-size:13px;color:#6F676C">Learn with clarity. Grow with confidence.</div>
                        </td></tr>
                        <tr><td style="padding:18px 38px 38px">
                          <div style="display:inline-block;padding:7px 11px;border-radius:999px;background:#F7E5EA;color:#AD4C64;font-size:12px;font-weight:700">LỜI MỜI NHÂN SỰ</div>
                          <h1 style="margin:20px 0 14px;font-size:28px;line-height:1.25;letter-spacing:-.6px">Chào %s,</h1>
                          <p style="margin:0 0 18px;font-size:16px;line-height:1.65;color:#4F494D">Bạn được mời tham gia không gian quản trị của The IELTS Spells với vai trò <strong style="color:#292528">%s</strong>.</p>
                          <p style="margin:0 0 26px;font-size:16px;line-height:1.65;color:#4F494D">Hãy xác nhận lời mời và hoàn tất hồ sơ để bắt đầu làm việc cùng đội ngũ.</p>
                          <a href="%s" style="display:inline-block;background:#AD4C64;color:#FFFFFF;text-decoration:none;font-size:15px;font-weight:700;padding:14px 24px;border-radius:12px">Kích hoạt tài khoản</a>
                          <div style="margin-top:28px;padding:18px;border-radius:12px;background:#F2ECEE;color:#6F676C;font-size:13px;line-height:1.6">
                            Liên kết có hiệu lực trong 48 giờ và chỉ dành cho địa chỉ email này. Nếu bạn không mong đợi lời mời, có thể bỏ qua email.
                          </div>
                        </td></tr>
                        <tr><td style="padding:20px 38px;border-top:1px solid #DED7DA;color:#8A8085;font-size:12px;line-height:1.6">The IELTS Spells · Đồng hành cùng hành trình IELTS của bạn</td></tr>
                      </table>
                    </td></tr>
                  </table>
                </body></html>
                """.formatted(name, safeRole, link);
    }

    private String roleLabel(AppRole role) {
        return switch (role) {
            case ADMIN -> "Chủ doanh nghiệp / Quản trị viên";
            case TEACHER -> "Giáo viên";
            case ADMISSIONS -> "Tuyển sinh";
            case SOCIAL_MEDIA -> "Social Media";
            case STUDENT_SUPPORT -> "Hỗ trợ học viên";
            default -> role.name();
        };
    }
}
