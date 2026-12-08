package com.sso.storage.inmemory;

import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.spi.store.CredentialStore;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class InMemoryCredentialStore implements CredentialStore {

    private final Map<String, UserCredential> store = new ConcurrentHashMap<>();

    @Override
    public Optional<UserCredential> findById(String credentialId) {
        return Optional.ofNullable(store.get(credentialId))
                .filter(c -> !c.revoked());
    }

    @Override
    public List<UserCredential> findByUserAndType(String userId, AuthFactorType type) {
        return store.values().stream()
                .filter(c -> !c.revoked() && c.userId().equals(userId) && c.type() == type)
                .toList();
    }

    @Override
    public UserCredential save(UserCredential credential) {
        store.put(credential.credentialId(), credential);
        return credential;
    }

    @Override
    public void revoke(String credentialId) {
        store.computeIfPresent(credentialId, (id, existing) -> new UserCredential(
                existing.credentialId(),
                existing.userId(),
                existing.type(),
                existing.secretOrPublicKey(),
                existing.metadata(),
                existing.createdAt(),
                true
        ));
    }
}
