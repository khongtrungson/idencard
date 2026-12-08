package com.sso.captcha;

import com.sso.core.domain.AuthContext;
import com.sso.core.spi.captcha.CaptchaPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configurable captcha policy supporting "always", "never", and "risk-based" (after N failures).
 */
@Component
public class RiskBasedCaptchaPolicy implements CaptchaPolicy {

    private final String policyMode;
    private final int failedAttemptsThreshold;

    public RiskBasedCaptchaPolicy(
            @Value("${sso.captcha.policy:risk-based}") String policyMode,
            @Value("${sso.captcha.failed-attempts-threshold:3}") int failedAttemptsThreshold
    ) {
        this.policyMode = policyMode;
        this.failedAttemptsThreshold = failedAttemptsThreshold;
    }

    @Override
    public boolean isRequired(AuthContext context) {
        if ("always".equalsIgnoreCase(policyMode)) {
            return true;
        }
        if ("never".equalsIgnoreCase(policyMode)) {
            return false;
        }
        return context != null && context.failedAttempts() >= failedAttemptsThreshold;
    }
}
