package com.sso.auth.mfa;

import com.sso.core.domain.AuthFactorType;
import com.sso.core.spi.store.ChallengeStore;
import com.sso.core.spi.store.CredentialStore;
import org.springframework.stereotype.Component;

/**
 * Demo Email OTP MFA provider that logs the generated 6-digit OTP to console.
 */
@Component
public class ConsoleEmailOtpMfaProvider extends AbstractConsoleOtpMfaProvider {

    public ConsoleEmailOtpMfaProvider(ChallengeStore challengeStore, CredentialStore credentialStore) {
        super(challengeStore, credentialStore);
    }

    @Override
    public AuthFactorType methodType() {
        return AuthFactorType.MFA_EMAIL_OTP;
    }

    @Override
    protected String challengeKeyPrefix() {
        return "mfa:email-otp:";
    }

    @Override
    protected String logChannel() {
        return "EMAIL";
    }
}
