package com.sso.storage.inmemory;

import com.sso.core.domain.AuthFlow;
import com.sso.core.spi.store.AuthFlowStore;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class InMemoryAuthFlowStore implements AuthFlowStore {

    private final Map<String, AuthFlow> store = new ConcurrentHashMap<>();

    @Override
    public void save(AuthFlow flow) {
        store.put(flow.flowId(), flow);
    }

    @Override
    public Optional<AuthFlow> findById(String flowId) {
        return Optional.ofNullable(store.get(flowId));
    }

    @Override
    public void delete(String flowId) {
        store.remove(flowId);
    }
}
