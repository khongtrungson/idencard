package com.sso.auth.password;

import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.flow.AuthFactorProvider;
import com.sso.core.spi.flow.FlowContracts.FactorVerifyResult;
import com.sso.core.spi.store.CredentialStore;
import com.sso.core.spi.store.IdentityStore;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * {@link AuthFactorProvider} implementation for username/email + password authentication.
 */
@Component
public class PasswordAuthFactorProvider implements AuthFactorProvider {

    private final IdentityStore identityStore;
    private final CredentialStore credentialStore;
    private final PasswordEncoder passwordEncoder;

    public PasswordAuthFactorProvider(
            IdentityStore identityStore,
            CredentialStore credentialStore,
            PasswordEncoder passwordEncoder
    ) {
        this.identityStore = identityStore;
        this.credentialStore = credentialStore;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public boolean supports(AuthFactorType factorType) {
        return factorType == AuthFactorType.PASSWORD;
    }

    @Override
    public FactorVerifyResult verify(AuthContext context, Map<String, Object> payload) {
        String identifier = stringVal(payload.get("identifier"));
        String rawPassword = stringVal(payload.get("password"));
        if (identifier == null || rawPassword == null) {
            return new FactorVerifyResult(false, null, null, "Missing identifier or password", Map.of());
        }

        UserIdentity user = identityStore.findByIdentifier(context.tenantId(), identifier).orElse(null);
        if (user == null || !user.enabled()) {
            return new FactorVerifyResult(false, null, null, "Invalid credentials", Map.of());
        }

        List<UserCredential> credentials = credentialStore.findByUserAndType(user.userId(), AuthFactorType.PASSWORD);
        boolean matches = credentials.stream()
                .anyMatch(cred -> passwordEncoder.matches(rawPassword, cred.secretOrPublicKey()));

        if (!matches) {
            return new FactorVerifyResult(false, user.userId(), null, "Invalid credentials", Map.of());
        }

        return new FactorVerifyResult(true, user.userId(), "pwd", null, Map.of("username", user.username()));
    }

    private String stringVal(Object value) {
        return value != null ? value.toString() : null;
    }
}
