package com.sso.core.spi.flow;

import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.FlowState;

import java.util.Map;
import java.util.Set;

/**
 * Request/response contracts for {@link AuthFlowEngine} and {@link AuthFactorProvider}.
 */
public final class FlowContracts {

    private FlowContracts() {
    }

    public record FlowInitRequest(
            String tenantId,
            String ipAddress,
            String userAgent,
            Map<String, Object> clientContext
    ) {
    }

    public record AuthStepRequest(
            AuthFactorType factorType,
            Map<String, Object> payload,
            String captchaChallengeId,
            String captchaAnswer
    ) {
    }

    public record AuthFlowResult(
            String flowId,
            FlowState state,
            String userId,
            Set<AuthFactorType> completedFactors,
            Set<AuthFactorType> nextAvailableFactors,
            boolean captchaRequired,
            String failureReason,
            Map<String, Object> data
    ) {
    }

    public record ChallengePayload(
            String challengeId,
            AuthFactorType factorType,
            Map<String, Object> data
    ) {
    }

    public record FactorVerifyResult(
            boolean verified,
            String userId,
            String amrValue,
            String failureReason,
            Map<String, Object> metadata
    ) {
    }
}
