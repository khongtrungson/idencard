package com.sso.core.domain;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

/**
 * Stateful representation of an active authentication session before SSO token issuance.
 */
public record AuthFlow(
        String flowId,
        String tenantId,
        String userId,
        FlowState state,
        Set<AuthFactorType> completedFactors,
        Set<AuthFactorType> requiredFactors,
        int failedAttempts,
        Map<String, Object> metadata,
        Instant expiresAt
) {
}
