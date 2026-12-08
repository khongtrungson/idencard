package com.sso.web.ssr;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;

/**
 * Temporary diagnostic filter to trace session cookie behavior on /qr-login requests.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class QrDebugFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(QrDebugFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !"/qr-login".equals(uri) && !"/login".equals(uri);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        boolean hasJSessionCookie = request.getCookies() != null && Arrays.stream(request.getCookies())
                .anyMatch(c -> "JSESSIONID".equals(c.getName()));
        String requestedSid = request.getRequestedSessionId();
        String sidPrefix = requestedSid != null && requestedSid.length() > 6
                ? requestedSid.substring(0, 6) + "..."
                : String.valueOf(requestedSid);

        log.info("[DEBUG-qr] {} {} | hasJSessionCookie={} | requestedSidValid={} | sidPrefix={} | scheme={} | ua={}",
                request.getMethod(),
                request.getRequestURI(),
                hasJSessionCookie,
                request.isRequestedSessionIdValid(),
                sidPrefix,
                request.getScheme(),
                request.getHeader("User-Agent"));

        filterChain.doFilter(request, response);
    }
}
