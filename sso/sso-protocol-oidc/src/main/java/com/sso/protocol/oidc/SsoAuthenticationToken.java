package com.sso.protocol.oidc;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

import java.util.Collection;
import java.util.Set;

/**
 * Spring Security {@link org.springframework.security.core.Authentication} token carrying
 * the authenticated userId and OIDC Authentication Methods References (amr).
 */
public class SsoAuthenticationToken extends AbstractAuthenticationToken {

    private final String userId;
    private final Set<String> amr;

    public SsoAuthenticationToken(
            String userId,
            Set<String> amr,
            Collection<? extends GrantedAuthority> authorities
    ) {
        super(authorities);
        this.userId = userId;
        this.amr = amr != null ? Set.copyOf(amr) : Set.of();
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return "";
    }

    @Override
    public Object getPrincipal() {
        return userId;
    }

    public Set<String> getAmr() {
        return amr;
    }
}
