package com.sso.core.spi.flow;

import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.AuthFlow;
import com.sso.core.domain.FlowState;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.captcha.CaptchaPolicy;
import com.sso.core.spi.captcha.CaptchaProvider;
import com.sso.core.spi.flow.FlowContracts.AuthFlowResult;
import com.sso.core.spi.flow.FlowContracts.AuthStepRequest;
import com.sso.core.spi.flow.FlowContracts.ChallengePayload;
import com.sso.core.spi.flow.FlowContracts.FactorVerifyResult;
import com.sso.core.spi.flow.FlowContracts.FlowInitRequest;
import com.sso.core.spi.store.AuthFlowStore;
import com.sso.core.spi.store.IdentityStore;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Default {@link AuthFlowEngine} implementation orchestrating factor providers,
 * captcha verification, and MFA step-up transitions.
 */
public class DefaultAuthFlowEngine implements AuthFlowEngine {

    private static final Duration DEFAULT_FLOW_TTL = Duration.ofMinutes(10);
    private static final Set<AuthFactorType> PRIMARY_FACTORS = Set.of(
            AuthFactorType.PASSWORD,
            AuthFactorType.PASSKEY,
            AuthFactorType.QR
    );
    private static final Set<AuthFactorType> MFA_FACTORS = Set.of(
            AuthFactorType.MFA_TOTP,
            AuthFactorType.MFA_EMAIL_OTP,
            AuthFactorType.MFA_SMS_OTP,
            AuthFactorType.MFA_RECOVERY_CODE,
            AuthFactorType.PASSKEY
    );

    private final AuthFlowStore flowStore;
    private final IdentityStore identityStore;
    private final List<AuthFactorProvider> factorProviders;
    private final CaptchaProvider captchaProvider;
    private final CaptchaPolicy captchaPolicy;

    public DefaultAuthFlowEngine(
            AuthFlowStore flowStore,
            IdentityStore identityStore,
            List<AuthFactorProvider> factorProviders,
            CaptchaProvider captchaProvider,
            CaptchaPolicy captchaPolicy
    ) {
        this.flowStore = flowStore;
        this.identityStore = identityStore;
        this.factorProviders = factorProviders;
        this.captchaProvider = captchaProvider;
        this.captchaPolicy = captchaPolicy;
    }

    @Override
    public AuthFlowResult startFlow(FlowInitRequest request) {
        String tenantId = request != null && request.tenantId() != null ? request.tenantId() : "default";
        Map<String, Object> metadata = new HashMap<>();
        if (request != null) {
            if (request.ipAddress() != null) metadata.put("ipAddress", request.ipAddress());
            if (request.userAgent() != null) metadata.put("userAgent", request.userAgent());
        }

        AuthFlow flow = new AuthFlow(
                UUID.randomUUID().toString(),
                tenantId,
                null,
                FlowState.INIT,
                Set.of(),
                Set.of(),
                0,
                metadata,
                Instant.now().plus(DEFAULT_FLOW_TTL)
        );
        flowStore.save(flow);
        return toResult(flow, null, Map.of());
    }

    @Override
    public ChallengePayload initiateFactor(String flowId, AuthFactorType factorType, Map<String, Object> params) {
        AuthFlow flow = requireActiveFlow(flowId);
        AuthFactorProvider provider = findProvider(factorType);
        return provider.initiate(toContext(flow), params != null ? params : Map.of());
    }

    @Override
    public AuthFlowResult submitStep(String flowId, AuthStepRequest request) {
        AuthFlow flow = requireActiveFlow(flowId);
        if (flow.state() == FlowState.AUTHENTICATED
                || flow.state() == FlowState.FAILED
                || flow.state() == FlowState.EXPIRED) {
            throw new IllegalStateException("Auth flow is already in terminal state: " + flow.state());
        }
        if (flow.state() == FlowState.MFA_REQUIRED && !MFA_FACTORS.contains(request.factorType())) {
            return recordFailure(flow, "MFA verification required");
        }
        if ((flow.state() == FlowState.INIT || flow.state() == FlowState.CHALLENGE_REQUIRED)
                && !PRIMARY_FACTORS.contains(request.factorType())) {
            return recordFailure(flow, "Primary authentication factor required");
        }

        AuthContext context = toContext(flow);

        if (flow.state() == FlowState.INIT && captchaPolicy != null && captchaPolicy.isRequired(context)) {
            if (request.captchaChallengeId() == null || request.captchaAnswer() == null
                    || !captchaProvider.verify(request.captchaChallengeId(), request.captchaAnswer())) {
                return recordFailure(flow, "Invalid or missing captcha");
            }
        }

        AuthFactorProvider provider = findProvider(request.factorType());
        FactorVerifyResult verifyResult = provider.verify(context, request.payload() != null ? request.payload() : Map.of());
        if (!verifyResult.verified()) {
            return recordFailure(flow, verifyResult.failureReason());
        }

        String resolvedUserId = verifyResult.userId() != null ? verifyResult.userId() : flow.userId();
        Set<AuthFactorType> completed = new HashSet<>(flow.completedFactors());
        completed.add(request.factorType());

        Map<String, Object> updatedMetadata = new HashMap<>(flow.metadata());
        if (verifyResult.amrValue() != null) {
            @SuppressWarnings("unchecked")
            Set<String> amr = new HashSet<>((Set<String>) updatedMetadata.getOrDefault("amr", Set.of()));
            amr.add(verifyResult.amrValue());
            updatedMetadata.put("amr", Set.copyOf(amr));
        }

        boolean needsMfa = shouldRequireMfa(flow.state(), request.factorType(), resolvedUserId, completed);
        FlowState nextState = needsMfa ? FlowState.MFA_REQUIRED : FlowState.AUTHENTICATED;

        AuthFlow updated = new AuthFlow(
                flow.flowId(),
                flow.tenantId(),
                resolvedUserId,
                nextState,
                Set.copyOf(completed),
                needsMfa ? MFA_FACTORS : Set.of(),
                flow.failedAttempts(),
                Map.copyOf(updatedMetadata),
                flow.expiresAt()
        );
        flowStore.save(updated);
        return toResult(updated, null, updatedMetadata);
    }

    @Override
    public Optional<AuthFlow> getFlow(String flowId) {
        return flowStore.findById(flowId).filter(flow -> !isExpired(flow));
    }

    @Override
    public Optional<AuthFlowResult> getFlowResult(String flowId) {
        return getFlow(flowId).map(flow -> toResult(flow, null, flow.metadata()));
    }

    @Override
    public void cancelFlow(String flowId) {
        if (flowId != null) {
            flowStore.delete(flowId);
        }
    }

    private boolean shouldRequireMfa(
            FlowState currentState,
            AuthFactorType justVerified,
            String userId,
            Set<AuthFactorType> completed
    ) {
        if (currentState == FlowState.MFA_REQUIRED && MFA_FACTORS.contains(justVerified)) {
            return false;
        }
        // Passkey (FIDO2) already satisfies possession + biometric/PIN (multi-factor by design)
        if (justVerified == AuthFactorType.PASSKEY || completed.size() > 1) {
            return false;
        }
        return identityStore.findById(userId)
                .map(UserIdentity::mfaEnabled)
                .orElse(false);
    }

    private AuthFlowResult recordFailure(AuthFlow flow, String reason) {
        AuthFlow updated = new AuthFlow(
                flow.flowId(),
                flow.tenantId(),
                flow.userId(),
                flow.state(),
                flow.completedFactors(),
                flow.requiredFactors(),
                flow.failedAttempts() + 1,
                flow.metadata(),
                flow.expiresAt()
        );
        flowStore.save(updated);
        return toResult(updated, reason != null ? reason : "Authentication failed", Map.of());
    }

    private AuthFlow requireActiveFlow(String flowId) {
        AuthFlow flow = flowStore.findById(flowId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown auth flow: " + flowId));
        if (isExpired(flow)) {
            flowStore.delete(flowId);
            throw new IllegalStateException("Auth flow expired: " + flowId);
        }
        return flow;
    }

    private boolean isExpired(AuthFlow flow) {
        return flow.expiresAt() != null && Instant.now().isAfter(flow.expiresAt());
    }

    private AuthFactorProvider findProvider(AuthFactorType factorType) {
        return factorProviders.stream()
                .filter(p -> p.supports(factorType))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported auth factor: " + factorType));
    }

    private AuthContext toContext(AuthFlow flow) {
        return new AuthContext(
                flow.flowId(),
                flow.tenantId(),
                flow.userId(),
                (String) flow.metadata().get("ipAddress"),
                (String) flow.metadata().get("userAgent"),
                flow.failedAttempts(),
                flow.completedFactors()
        );
    }

    private AuthFlowResult toResult(AuthFlow flow, String failureReason, Map<String, Object> data) {
        boolean captchaRequired = flow.state() == FlowState.INIT
                && captchaPolicy != null
                && captchaPolicy.isRequired(toContext(flow));
        Set<AuthFactorType> nextFactors = switch (flow.state()) {
            case INIT, CHALLENGE_REQUIRED -> PRIMARY_FACTORS;
            case MFA_REQUIRED -> MFA_FACTORS;
            default -> Set.of();
        };
        return new AuthFlowResult(
                flow.flowId(),
                flow.state(),
                flow.userId(),
                flow.completedFactors(),
                nextFactors,
                captchaRequired,
                failureReason,
                data
        );
    }
}
