package com.sso.auth.mfa;

import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.spi.flow.AuthFactorProvider;
import com.sso.core.spi.flow.FlowContracts.ChallengePayload;
import com.sso.core.spi.flow.FlowContracts.FactorVerifyResult;
import com.sso.core.spi.mfa.MfaFactorProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Bridges {@link MfaFactorProvider} implementations into {@link com.sso.core.spi.flow.AuthFlowEngine}.
 */
@Component
public class MfaAuthFactorProvider implements AuthFactorProvider {

    private final List<MfaFactorProvider> mfaProviders;

    public MfaAuthFactorProvider(List<MfaFactorProvider> mfaProviders) {
        this.mfaProviders = mfaProviders;
    }

    @Override
    public boolean supports(AuthFactorType factorType) {
        return mfaProviders.stream().anyMatch(p -> p.methodType() == factorType);
    }

    @Override
    public ChallengePayload initiate(AuthContext context, Map<String, Object> params) {
        AuthFactorType requested = resolveFactorType(params);
        if (requested == null) {
            return new ChallengePayload(null, AuthFactorType.MFA_TOTP, Map.of());
        }
        Map<String, Object> data = findProvider(requested).initiateChallenge(context);
        return new ChallengePayload(null, requested, data);
    }

    @Override
    public FactorVerifyResult verify(AuthContext context, Map<String, Object> payload) {
        if (context.userId() == null) {
            return new FactorVerifyResult(false, null, null, "User must complete primary factor first", Map.of());
        }
        AuthFactorType methodType = resolveFactorType(payload);
        String code = payload.get("code") != null ? payload.get("code").toString() : null;
        if (methodType == null || code == null) {
            return new FactorVerifyResult(false, context.userId(), null, "Missing MFA methodType or code", Map.of());
        }

        boolean valid = findProvider(methodType).verifyCode(context, code);
        if (!valid) {
            return new FactorVerifyResult(false, context.userId(), null, "Invalid MFA code", Map.of());
        }
        return new FactorVerifyResult(true, context.userId(), "otp", null, Map.of("mfaMethod", methodType.name()));
    }

    private AuthFactorType resolveFactorType(Map<String, Object> params) {
        Object raw = params.get("methodType");
        if (raw instanceof AuthFactorType type) {
            return type;
        }
        if (raw instanceof String s && !s.isBlank()) {
            return AuthFactorType.valueOf(s);
        }
        return null;
    }

    private MfaFactorProvider findProvider(AuthFactorType type) {
        return mfaProviders.stream()
                .filter(p -> p.methodType() == type)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported MFA method: " + type));
    }
}
