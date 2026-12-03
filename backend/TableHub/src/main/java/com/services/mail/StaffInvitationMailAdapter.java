package com.services.mail;

import com.services.operations.port.NotificationMailPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Primary
public class StaffInvitationMailAdapter implements NotificationMailPort {

    private final MailService mailService;
    private final String frontendBaseUrl;

    public StaffInvitationMailAdapter(MailService mailService,
                                      @Value("${app.frontend.base-url}") String frontendBaseUrl) {
        this.mailService = mailService;
        this.frontendBaseUrl = frontendBaseUrl.endsWith("/")
            ? frontendBaseUrl.substring(0, frontendBaseUrl.length() - 1) : frontendBaseUrl;
    }

    @Override
    public void sendStaffInvitationEmail(String toEmail, Long restaurantId, String invitedRole, String rawToken) {
        String link = frontendBaseUrl + "/invitations/" + rawToken + "/accept";
        String html = "<p>You have been invited to join a restaurant on TableHub as <b>" + invitedRole + "</b>.</p>"
            + "<p><a href=\"" + link + "\">Accept the invitation</a></p>"
            + "<p>This link is valid for 48 hours. You need to sign in with this email address ("
            + toEmail + ") to accept it.</p>";
        mailService.sendHtml(toEmail, "You are invited to join a restaurant on TableHub", html, Map.of());
    }
}
