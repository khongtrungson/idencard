package com.sso.auth.qr;

import com.sso.auth.qr.DefaultQrChannelService.QrSessionRecord;
import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.spi.flow.AuthFactorProvider;
import com.sso.core.spi.flow.FlowContracts.ChallengePayload;
import com.sso.core.spi.flow.FlowContracts.FactorVerifyResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * {@link AuthFactorProvider} for cross-device QR code authentication.
 */
@Component
public class QrAuthFactorProvider implements AuthFactorProvider {

    private static final String DEFAULT_QR_BASE_URL = "http://localhost:8080/qr-login";

    private final DefaultQrChannelService qrChannelService;
    private final String qrBaseUrl;

    public QrAuthFactorProvider(DefaultQrChannelService qrChannelService) {
        this(qrChannelService, DEFAULT_QR_BASE_URL);
    }

    @Autowired
    public QrAuthFactorProvider(
            DefaultQrChannelService qrChannelService,
            @Value("${sso.qr.base-url:" + DEFAULT_QR_BASE_URL + "}") String qrBaseUrl
    ) {
        this.qrChannelService = qrChannelService;
        this.qrBaseUrl = (qrBaseUrl != null && !qrBaseUrl.isBlank()) ? qrBaseUrl.replaceAll("/+$", "") : DEFAULT_QR_BASE_URL;
    }

    @Override
    public boolean supports(AuthFactorType factorType) {
        return factorType == AuthFactorType.QR;
    }

    @Override
    public ChallengePayload initiate(AuthContext context, Map<String, Object> params) {
        Map<String, Object> deviceInfo = Map.of(
                "ipAddress", context.ipAddress() != null ? context.ipAddress() : "unknown",
                "userAgent", context.userAgent() != null ? context.userAgent() : "unknown"
        );
        QrSessionRecord session = qrChannelService.createSession(context.flowId(), deviceInfo);
        String resolvedBaseUrl = (params != null && params.get("qrBaseUrl") instanceof String customBaseUrl && !customBaseUrl.isBlank())
                ? customBaseUrl.replaceAll("/+$", "")
                : qrBaseUrl;
        String qrPayload = resolvedBaseUrl + "?qrId=" + session.qrId();
        String qrImageDataUri = QrCodeSvgRenderer.toDataUri(qrPayload, 200);
        return new ChallengePayload(
                session.qrId(),
                AuthFactorType.QR,
                Map.of(
                        "qrId", session.qrId(),
                        "qrPayload", qrPayload,
                        "qrImageDataUri", qrImageDataUri,
                        "expiresAt", session.expiresAt().toString()
                )
        );
    }

    @Override
    public FactorVerifyResult verify(AuthContext context, Map<String, Object> payload) {
        String exchangeToken = payload.get("exchangeToken") != null ? payload.get("exchangeToken").toString() : null;
        String userId = qrChannelService.consumeExchangeToken(exchangeToken);
        if (userId == null) {
            return new FactorVerifyResult(false, null, null, "Invalid or expired QR exchange token", Map.of());
        }
        return new FactorVerifyResult(true, userId, "qr", null, Map.of());
    }
}
