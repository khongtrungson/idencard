package com.sso.auth.password.spi;

import com.sso.core.domain.UserIdentity;

/**
 * Extensible password policy SPI (complexity, history, expiration).
 */
public interface PasswordPolicy {

    void validate(UserIdentity user, String rawPassword);
}
