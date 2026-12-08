package com.sso.storage.inmemory;

import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.store.IdentityStore;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class InMemoryIdentityStore implements IdentityStore {

    private final Map<String, UserIdentity> byId = new ConcurrentHashMap<>();

    @Override
    public Optional<UserIdentity> findById(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byId.get(userId));
    }

    @Override
    public Optional<UserIdentity> findByIdentifier(String tenantId, String usernameOrEmail) {
        if (usernameOrEmail == null) {
            return Optional.empty();
        }
        String normalizedTenant = tenantId != null ? tenantId : "default";
        return byId.values().stream()
                .filter(u -> normalizedTenant.equals(u.tenantId()))
                .filter(u -> usernameOrEmail.equalsIgnoreCase(u.username())
                        || usernameOrEmail.equalsIgnoreCase(u.email()))
                .findFirst();
    }

    @Override
    public UserIdentity save(UserIdentity user) {
        byId.put(user.userId(), user);
        return user;
    }
}
