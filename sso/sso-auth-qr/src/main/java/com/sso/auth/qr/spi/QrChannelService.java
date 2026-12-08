package com.sso.auth.qr.spi;

import com.sso.auth.qr.domain.QrSessionState;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.Map;

/**
 * Pure Java service interface for QR login channel (SSE subscription + mobile device actions).
 * Browser-side QR initiation and exchangeToken verification go through {@link com.sso.core.spi.flow.AuthFactorProvider}.
 */
public interface QrChannelService {

    enum MobileAction {
        SCAN,
        APPROVE,
        REJECT
    }

    record QrStatus(String qrId, QrSessionState state, String exchangeToken, Instant expiresAt, Map<String, Object> deviceInfo) {
    }

    SseEmitter subscribe(String qrId);

    QrStatus getStatus(String qrId);

    QrStatus handleMobileAction(String mobileUserId, String qrId, MobileAction action);
}
