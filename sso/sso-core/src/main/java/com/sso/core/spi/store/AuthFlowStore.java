package com.sso.core.spi.store;

import com.sso.core.domain.AuthFlow;

import java.util.Optional;

/**
 * Persistence/ephemeral store abstraction for {@link AuthFlow}.
 */
public interface AuthFlowStore {

    void save(AuthFlow flow);

    Optional<AuthFlow> findById(String flowId);

    void delete(String flowId);
}
