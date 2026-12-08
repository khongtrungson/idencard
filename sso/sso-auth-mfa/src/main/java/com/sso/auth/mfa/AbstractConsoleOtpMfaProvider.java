package com.sso.auth.mfa;

import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.spi.mfa.MfaFactorProvider;
import com.sso.core.spi.store.ChallengeStore;
import com.sso.core.spi.store.CredentialStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Shared base for demo OTP MFA providers that store 6-digit codes in {@link ChallengeStore}
 * and log delivery to the console.
 */
abstract class AbstractConsoleOtpMfaProvider implements MfaFactorProvider {

    private static final Duration OTP_TTL = Duration.ofMinutes(5);

    private final Logger log = LoggerFactory.getLogger(getClass());
    private final ChallengeStore challengeStore;
    private final CredentialStore credentialStore;
    private final SecureRandom random = new SecureRandom();

    protected AbstractConsoleOtpMfaProvider(ChallengeStore challengeStore, CredentialStore credentialStore) {
        this.challengeStore = challengeStore;
        this.credentialStore = credentialStore;
    }

    protected abstract String challengeKeyPrefix();

    protected abstract String logChannel();

    @Override
    public Map<String, Object> initiateChallenge(AuthContext context) {
        String code = generateSixDigitCode();
        challengeStore.put(challengeKeyPrefix() + context.flowId() + ":" + context.userId(), code, OTP_TTL);
        log.info("[DEMO {} OTP] userId={} flowId={} code={}", logChannel(), context.userId(), context.flowId(), code);
        return Map.of("method", methodType().name(), "ttlSeconds", OTP_TTL.toSeconds());
    }

    @Override
    public boolean verifyCode(AuthContext context, String code) {
        if (code == null) {
            return false;
        }
        return challengeStore.getAndConsume(challengeKeyPrefix() + context.flowId() + ":" + context.userId(), String.class)
                .map(expected -> expected.equals(code.trim()))
                .orElse(false);
    }

    @Override
    public Map<String, Object> beginEnrollment(String userId) {
        String code = generateSixDigitCode();
        challengeStore.put(challengeKeyPrefix() + "enroll:" + userId, code, OTP_TTL);
        log.info("[DEMO {} OTP ENROLL] userId={} code={}", logChannel(), userId, code);
        return Map.of("sent", true);
    }

    @Override
    public boolean confirmEnrollment(String userId, String code) {
        return challengeStore.getAndConsume(challengeKeyPrefix() + "enroll:" + userId, String.class)
                .filter(expected -> expected.equals(code != null ? code.trim() : null))
                .map(ok -> {
                    credentialStore.save(new UserCredential(
                            UUID.randomUUID().toString(),
                            userId,
                            methodType(),
                            "enabled",
                            Map.of(),
                            Instant.now(),
                            false
                    ));
                    return true;
                })
                .orElse(false);
    }

    private String generateSixDigitCode() {
        return String.format("%06d", random.nextInt(1_000_000));
    }
}
