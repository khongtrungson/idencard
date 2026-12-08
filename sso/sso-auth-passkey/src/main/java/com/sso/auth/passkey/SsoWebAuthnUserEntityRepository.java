package com.sso.auth.passkey;

import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.store.IdentityStore;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Adapts {@link IdentityStore} to Spring Security's {@link PublicKeyCredentialUserEntityRepository}.
 */
@Component
public class SsoWebAuthnUserEntityRepository implements PublicKeyCredentialUserEntityRepository {

    private final IdentityStore identityStore;

    public SsoWebAuthnUserEntityRepository(IdentityStore identityStore) {
        this.identityStore = identityStore;
    }

    @Override
    public PublicKeyCredentialUserEntity findById(Bytes id) {
        String userId = new String(id.getBytes(), StandardCharsets.UTF_8);
        return identityStore.findById(userId).map(this::toUserEntity).orElse(null);
    }

    @Override
    public PublicKeyCredentialUserEntity findByUsername(String username) {
        return identityStore.findByIdentifier("default", username).map(this::toUserEntity).orElse(null);
    }

    @Override
    public void save(PublicKeyCredentialUserEntity userEntity) {
        // Users are managed via IdentityStore
    }

    @Override
    public void delete(Bytes id) {
        // No-op: user lifecycle is managed outside WebAuthn
    }

    private PublicKeyCredentialUserEntity toUserEntity(UserIdentity user) {
        return ImmutablePublicKeyCredentialUserEntity.builder()
                .id(new Bytes(user.userId().getBytes(StandardCharsets.UTF_8)))
                .name(user.username())
                .displayName(user.username())
                .build();
    }
}
