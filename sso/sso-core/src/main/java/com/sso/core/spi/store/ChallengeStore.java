package com.sso.core.spi.store;

import java.time.Duration;
import java.util.Optional;

/**
 * Ephemeral key-value store abstraction with TTL for challenges (QR, OTP, Captcha, WebAuthn).
 */
public interface ChallengeStore {

    <T> void put(String key, T value, Duration ttl);

    <T> Optional<T> get(String key, Class<T> type);

    <T> Optional<T> getAndConsume(String key, Class<T> type);

    <T> void update(String key, T value);

    void delete(String key);
}
