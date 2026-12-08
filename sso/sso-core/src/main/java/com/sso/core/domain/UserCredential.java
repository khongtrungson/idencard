package com.sso.core.domain;

import java.time.Instant;
import java.util.Map;

/**
 * Generic user credential record (password hash, WebAuthn public key, TOTP secret, etc.).
 */
public record UserCredential(
        String credentialId,
        String userId,
        AuthFactorType type,
        String secretOrPublicKey,
        Map<String, Object> metadata,
        Instant createdAt,
        boolean revoked
) {
}
