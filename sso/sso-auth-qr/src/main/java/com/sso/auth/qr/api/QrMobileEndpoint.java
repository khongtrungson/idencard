package com.sso.auth.qr.api;

import com.sso.auth.qr.spi.QrChannelService.MobileAction;
import com.sso.auth.qr.spi.QrChannelService.QrStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Single endpoint for authenticated mobile clients scanning/confirming a browser QR code.
 */
public interface QrMobileEndpoint {

    record MobileQrActionRequest(String qrId, MobileAction action) {
    }

    @PostMapping("/qr/action")
    QrStatus handleAction(@RequestBody MobileQrActionRequest request);
}
