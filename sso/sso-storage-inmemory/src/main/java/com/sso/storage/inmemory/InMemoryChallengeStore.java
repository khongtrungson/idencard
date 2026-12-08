package com.sso.storage.inmemory;

import com.sso.core.spi.store.ChallengeStore;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class InMemoryChallengeStore implements ChallengeStore {

    private record Entry(Object value, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    private final Map<String, Entry> store = new ConcurrentHashMap<>();

    @Override
    public <T> void put(String key, T value, Duration ttl) {
        store.put(key, new Entry(value, Instant.now().plus(ttl)));
    }

    @Override
    public <T> Optional<T> get(String key, Class<T> type) {
        Entry entry = store.get(key);
        if (entry == null || entry.isExpired()) {
            store.remove(key);
            return Optional.empty();
        }
        return Optional.of(type.cast(entry.value()));
    }

    @Override
    public <T> Optional<T> getAndConsume(String key, Class<T> type) {
        Entry entry = store.remove(key);
        if (entry == null || entry.isExpired()) {
            return Optional.empty();
        }
        return Optional.of(type.cast(entry.value()));
    }

    @Override
    public <T> void update(String key, T value) {
        store.computeIfPresent(key, (k, existing) ->
                existing.isExpired() ? null : new Entry(value, existing.expiresAt()));
    }

    @Override
    public void delete(String key) {
        store.remove(key);
    }
}
