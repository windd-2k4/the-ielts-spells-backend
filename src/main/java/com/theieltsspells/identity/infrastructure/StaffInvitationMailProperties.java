package com.theieltsspells.identity.infrastructure;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Staff-only SMTP settings. Never registers or reconfigures the shared billing sender. */
@Getter
@Setter
@Component
@ConfigurationProperties("app.staff-invitation-mail")
public class StaffInvitationMailProperties {
    private String host = "";
    private int port = 587;
    private String username = "";
    private String password = "";
    private String from = "";
    private boolean auth = true;
    private boolean starttls = true;
    private boolean ssl;
}
