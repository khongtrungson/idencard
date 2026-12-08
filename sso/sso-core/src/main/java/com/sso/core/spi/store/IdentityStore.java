package com.sso.core.spi.store;

import com.sso.core.domain.UserIdentity;

import java.util.Optional;

/**
 * Identity repository SPI decoupled from underlying database or external IdP.
 */
public interface IdentityStore {

    Optional<UserIdentity> findById(String userId);

    Optional<UserIdentity> findByIdentifier(String tenantId, String usernameOrEmail);

    UserIdentity save(UserIdentity user);
}
