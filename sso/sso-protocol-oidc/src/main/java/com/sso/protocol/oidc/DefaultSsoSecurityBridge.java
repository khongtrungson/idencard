package com.sso.protocol.oidc;

import com.sso.core.spi.flow.FlowContracts.AuthFlowResult;
import com.sso.protocol.oidc.spi.SsoSecurityBridge;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Persists a completed {@link AuthFlowResult} into Spring Security's {@link SecurityContext}
 * so Spring Authorization Server can resume /oauth2/authorize and issue OIDC tokens.
 */
@Component
public class DefaultSsoSecurityBridge implements SsoSecurityBridge {

    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    @Override
    @SuppressWarnings("unchecked")
    public void establishSsoSession(
            AuthFlowResult authFlowResult,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        Set<String> amr = authFlowResult.data().get("amr") instanceof Set<?> rawAmr
                ? (Set<String>) rawAmr
                : Set.of();

        SsoAuthenticationToken authentication = new SsoAuthenticationToken(
                authFlowResult.userId(),
                amr,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
    }
}
