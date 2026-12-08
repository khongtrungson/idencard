package com.sso.core.spi.flow;

import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.AuthFlow;
import com.sso.core.spi.flow.FlowContracts.AuthFlowResult;
import com.sso.core.spi.flow.FlowContracts.AuthStepRequest;
import com.sso.core.spi.flow.FlowContracts.ChallengePayload;
import com.sso.core.spi.flow.FlowContracts.FlowInitRequest;

import java.util.Map;
import java.util.Optional;

/**
 * Orchestrates multi-step authentication flows across independent factor providers.
 */
public interface AuthFlowEngine {

    AuthFlowResult startFlow(FlowInitRequest request);

    ChallengePayload initiateFactor(String flowId, AuthFactorType factorType, Map<String, Object> params);

    AuthFlowResult submitStep(String flowId, AuthStepRequest request);

    Optional<AuthFlow> getFlow(String flowId);

    Optional<AuthFlowResult> getFlowResult(String flowId);

    void cancelFlow(String flowId);
}
