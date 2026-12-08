package com.sso.auth.password;

import com.sso.auth.password.spi.PasswordManagementService;
import com.sso.auth.password.spi.PasswordPolicy;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.store.CredentialStore;
import com.sso.core.spi.store.IdentityStore;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class DefaultPasswordManagementService implements PasswordManagementService {

    private final IdentityStore identityStore;
    private final CredentialStore credentialStore;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;

    public DefaultPasswordManagementService(
            IdentityStore identityStore,
            CredentialStore credentialStore,
            PasswordEncoder passwordEncoder,
            PasswordPolicy passwordPolicy
    ) {
        this.identityStore = identityStore;
        this.credentialStore = credentialStore;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
    }

    @Override
    public void setPassword(String userId, String rawPassword) {
        UserIdentity user = identityStore.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
        passwordPolicy.validate(user, rawPassword);

        credentialStore.findByUserAndType(userId, AuthFactorType.PASSWORD)
                .forEach(existing -> credentialStore.revoke(existing.credentialId()));

        credentialStore.save(new UserCredential(
                UUID.randomUUID().toString(),
                userId,
                AuthFactorType.PASSWORD,
                passwordEncoder.encode(rawPassword),
                Map.of(),
                Instant.now(),
                false
        ));
    }

    @Override
    public void changePassword(String userId, String currentPassword, String newPassword) {
        boolean currentValid = credentialStore.findByUserAndType(userId, AuthFactorType.PASSWORD).stream()
                .anyMatch(c -> passwordEncoder.matches(currentPassword, c.secretOrPublicKey()));
        if (!currentValid) {
            throw new IllegalArgumentException("Current password is incorrect");
        }
        setPassword(userId, newPassword);
    }
}
