package com.sso.protocol.oidc.spi;

import com.sso.core.spi.flow.FlowContracts.AuthFlowResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Bridges a completed {@link AuthFlowResult} into Spring Security's SecurityContext
 * so Spring Authorization Server can resume /oauth2/authorize and issue tokens.
 */
public interface SsoSecurityBridge {

    void establishSsoSession(
            AuthFlowResult authFlowResult,
            HttpServletRequest request,
            HttpServletResponse response
    );
}
