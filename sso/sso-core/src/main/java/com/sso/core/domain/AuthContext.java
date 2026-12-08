package com.sso.core.domain;

import java.util.Set;

/**
 * Contextual information passed to factor providers and policies during an authentication step.
 */
public record AuthContext(
        String flowId,
        String tenantId,
        String userId,
        String ipAddress,
        String userAgent,
        int failedAttempts,
        Set<AuthFactorType> completedFactors
) {
}
