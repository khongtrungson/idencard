package com.sso.auth.qr;

import com.sso.auth.qr.api.QrMobileEndpoint;
import com.sso.auth.qr.spi.QrChannelService;
import com.sso.auth.qr.spi.QrChannelService.QrStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile-facing controller for scanning and confirming QR login sessions.
 */
@RestController
public class QrMobileController implements QrMobileEndpoint {

    private final QrChannelService qrChannelService;

    public QrMobileController(QrChannelService qrChannelService) {
        this.qrChannelService = qrChannelService;
    }

    @Override
    public QrStatus handleAction(MobileQrActionRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new IllegalStateException("Mobile client must be authenticated");
        }
        return qrChannelService.handleMobileAction(auth.getName(), request.qrId(), request.action());
    }
}
