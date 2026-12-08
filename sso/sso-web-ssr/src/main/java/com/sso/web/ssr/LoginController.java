package com.sso.web.ssr;

import com.sso.auth.mfa.spi.MfaManagementService;
import com.sso.auth.qr.spi.QrChannelService;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.FlowState;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.captcha.CaptchaProvider;
import com.sso.core.spi.flow.AuthFlowEngine;
import com.sso.core.spi.flow.FlowContracts.AuthFlowResult;
import com.sso.core.spi.flow.FlowContracts.AuthStepRequest;
import com.sso.core.spi.flow.FlowContracts.ChallengePayload;
import com.sso.core.spi.flow.FlowContracts.FlowInitRequest;
import com.sso.core.spi.store.IdentityStore;
import com.sso.protocol.oidc.spi.SsoSecurityBridge;
import com.sso.web.ssr.api.LoginEndpoint;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.Map;

/**
 * Single /login controller storing {@code flowId} in {@link HttpSession} (like a session ID)
 * so the browser never needs to submit {@code flowId} on login requests.
 */
@Controller
public class LoginController implements LoginEndpoint {

    private static final Logger log = LoggerFactory.getLogger(LoginController.class);
    static final String SESSION_FLOW_ID = "SSO_AUTH_FLOW_ID";

    private final AuthFlowEngine authFlowEngine;
    private final CaptchaProvider captchaProvider;
    private final MfaManagementService mfaManagementService;
    private final QrChannelService qrChannelService;
    private final SsoSecurityBridge ssoSecurityBridge;
    private final IdentityStore identityStore;
    private final HttpSessionRequestCache requestCache = new HttpSessionRequestCache();

    public LoginController(
            AuthFlowEngine authFlowEngine,
            CaptchaProvider captchaProvider,
            MfaManagementService mfaManagementService,
            QrChannelService qrChannelService,
            SsoSecurityBridge ssoSecurityBridge,
            IdentityStore identityStore
    ) {
        this.authFlowEngine = authFlowEngine;
        this.captchaProvider = captchaProvider;
        this.mfaManagementService = mfaManagementService;
        this.qrChannelService = qrChannelService;
        this.ssoSecurityBridge = ssoSecurityBridge;
        this.identityStore = identityStore;
    }

    @Override
    public String loginPage(
            AuthFactorType activeFactor,
            Model model,
            HttpServletRequest request
    ) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            return "redirect:/";
        }
        AuthFlowResult flowResult = resolveOrStartFlow(request);
        AuthFactorType factor = resolveActiveFactor(flowResult, activeFactor);
        populateModel(model, flowResult, factor);
        return "login";
    }

    @Override
    public String submitLoginStep(
            AuthFactorType factorType,
            Map<String, Object> payload,
            String captchaChallengeId,
            String captchaAnswer,
            Model model,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        AuthFlowResult currentFlow = resolveOrStartFlow(request);
        AuthFlowResult result;
        try {
            result = authFlowEngine.submitStep(
                    currentFlow.flowId(),
                    new AuthStepRequest(factorType, payload, captchaChallengeId, captchaAnswer)
            );
        } catch (RuntimeException ex) {
            log.warn("Login step error for flowId={} factor={}: {}", currentFlow.flowId(), factorType, ex.getMessage());
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.removeAttribute(SESSION_FLOW_ID);
            }
            AuthFlowResult freshFlow = resolveOrStartFlow(request);
            AuthFlowResult errorFlow = new AuthFlowResult(
                    freshFlow.flowId(), freshFlow.state(), freshFlow.userId(),
                    freshFlow.completedFactors(), freshFlow.nextAvailableFactors(),
                    freshFlow.captchaRequired(), "Phiên đăng nhập không hợp lệ hoặc đã hết hạn, vui lòng thử lại.",
                    freshFlow.data()
            );
            populateModel(model, errorFlow, resolveActiveFactor(errorFlow, factorType));
            return "login";
        }

        if (result.state() == FlowState.AUTHENTICATED) {
            ssoSecurityBridge.establishSsoSession(result, request, response);
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.removeAttribute(SESSION_FLOW_ID);
            }
            SavedRequest savedRequest = requestCache.getRequest(request, response);
            return "redirect:" + (savedRequest != null ? savedRequest.getRedirectUrl() : "/");
        }

        AuthFactorType nextFactor = resolveActiveFactor(result, factorType);
        populateModel(model, result, nextFactor);
        return "login";
    }

    @Override
    public String cancelLoginFlow(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            String sessionFlowId = (String) session.getAttribute(SESSION_FLOW_ID);
            if (sessionFlowId != null) {
                authFlowEngine.cancelFlow(sessionFlowId);
                session.removeAttribute(SESSION_FLOW_ID);
            }
        }
        return "redirect:/login";
    }

    @Override
    public SseEmitter subscribeQrEvents(String qrId) {
        return qrChannelService.subscribe(qrId);
    }

    @Override
    public Map<String, Object> refreshQrChallenge(HttpServletRequest request) {
        AuthFlowResult flow = resolveOrStartFlow(request);
        Map<String, Object> params = buildFactorParams(AuthFactorType.QR);
        try {
            return authFlowEngine.initiateFactor(
                    flow.flowId(), AuthFactorType.QR, params
            ).data();
        } catch (RuntimeException ex) {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.removeAttribute(SESSION_FLOW_ID);
            }
            AuthFlowResult freshFlow = resolveOrStartFlow(request);
            return authFlowEngine.initiateFactor(
                    freshFlow.flowId(), AuthFactorType.QR, params
            ).data();
        }
    }

    private AuthFlowResult resolveOrStartFlow(HttpServletRequest request) {
        HttpSession session = request.getSession(true);
        String sessionFlowId = (String) session.getAttribute(SESSION_FLOW_ID);

        if (sessionFlowId != null) {
            var existing = authFlowEngine.getFlowResult(sessionFlowId);
            if (existing.isPresent()) {
                return existing.get();
            }
        }

        AuthFlowResult started = authFlowEngine.startFlow(new FlowInitRequest(
                "default",
                request.getRemoteAddr(),
                request.getHeader("User-Agent"),
                Map.of()
        ));
        session.setAttribute(SESSION_FLOW_ID, started.flowId());
        return started;
    }

    private AuthFactorType resolveActiveFactor(AuthFlowResult flow, AuthFactorType requested) {
        if (flow.state() == FlowState.MFA_REQUIRED) {
            if (requested != null && requested.name().startsWith("MFA_")) {
                return requested;
            }
            AuthFactorType preferred = resolvePreferredMfaMethod(flow.userId());
            if (preferred != null) {
                return preferred;
            }
            List<AuthFactorType> enrolled = flow.userId() != null
                    ? mfaManagementService.listEnrolledMethods(flow.userId())
                    : List.of();
            return enrolled.isEmpty() ? AuthFactorType.MFA_TOTP : enrolled.getFirst();
        }
        return requested != null ? requested : AuthFactorType.PASSWORD;
    }

    private AuthFactorType resolvePreferredMfaMethod(String userId) {
        if (userId == null) {
            return null;
        }
        return identityStore.findById(userId)
                .map(UserIdentity::attributes)
                .map(attrs -> attrs != null ? attrs.get("preferredMfaMethod") : null)
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .map(name -> {
                    try {
                        AuthFactorType type = AuthFactorType.valueOf(name);
                        return type.name().startsWith("MFA_") ? type : null;
                    } catch (IllegalArgumentException ex) {
                        return null;
                    }
                })
                .orElse(null);
    }

    private void populateModel(Model model, AuthFlowResult flow, AuthFactorType activeFactor) {
        model.addAttribute("flow", flow);
        model.addAttribute("activeFactor", activeFactor);

        if (flow.captchaRequired()) {
            model.addAttribute("captcha", captchaProvider.generate(Map.of()));
        }

        if (flow.state() == FlowState.MFA_REQUIRED && flow.userId() != null) {
            model.addAttribute("mfaMethods", mfaManagementService.listEnrolledMethods(flow.userId()));
        }

        if (activeFactor == AuthFactorType.PASSKEY
                || activeFactor == AuthFactorType.QR
                || activeFactor == AuthFactorType.MFA_EMAIL_OTP
                || activeFactor == AuthFactorType.MFA_SMS_OTP) {
            ChallengePayload challenge = authFlowEngine.initiateFactor(
                    flow.flowId(), activeFactor, buildFactorParams(activeFactor)
            );
            model.addAttribute("challenge", challenge);
        }
    }

    private Map<String, Object> buildFactorParams(AuthFactorType factor) {
        if (factor == AuthFactorType.QR) {
            String qrBaseUrl = ServletUriComponentsBuilder.fromCurrentContextPath()
                    .path("/qr-login")
                    .toUriString();
            return Map.of("methodType", factor.name(), "qrBaseUrl", qrBaseUrl);
        }
        return Map.of("methodType", factor.name());
    }
}
