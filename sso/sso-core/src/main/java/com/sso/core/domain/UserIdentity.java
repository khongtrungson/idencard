package com.sso.core.domain;

import java.util.Map;

/**
 * Core user identity model decoupled from any persistence implementation.
 */
public record UserIdentity(
        String userId,
        String tenantId,
        String username,
        String email,
        boolean enabled,
        boolean mfaEnabled,
        Map<String, Object> attributes
) {
}
