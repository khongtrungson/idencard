package com.sso.core.spi.flow;

import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.spi.flow.FlowContracts.ChallengePayload;
import com.sso.core.spi.flow.FlowContracts.FactorVerifyResult;

import java.util.Map;

/**
 * Plug-in SPI implemented by every authentication module (Password, Passkey, QR, MFA).
 */
public interface AuthFactorProvider {

    boolean supports(AuthFactorType factorType);

    default ChallengePayload initiate(AuthContext context, Map<String, Object> params) {
        return new ChallengePayload(null, null, Map.of());
    }

    FactorVerifyResult verify(AuthContext context, Map<String, Object> payload);
}
