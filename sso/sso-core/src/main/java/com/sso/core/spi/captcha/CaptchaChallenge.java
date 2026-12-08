package com.sso.core.spi.captcha;

import java.time.Instant;
import java.util.Map;

/**
 * Represents a generated captcha challenge returned to the client.
 */
public record CaptchaChallenge(
        String challengeId,
        String providerId,
        String type,
        Map<String, Object> payload,
        Instant expiresAt
) {
}
