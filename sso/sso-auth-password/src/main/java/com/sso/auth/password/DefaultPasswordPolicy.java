package com.sso.auth.password;

import com.sso.auth.password.spi.PasswordPolicy;
import com.sso.core.domain.UserIdentity;
import org.springframework.stereotype.Component;

/**
 * Baseline password policy enforcing minimum length.
 */
@Component
public class DefaultPasswordPolicy implements PasswordPolicy {

    private static final int MIN_LENGTH = 8;

    @Override
    public void validate(UserIdentity user, String rawPassword) {
        if (rawPassword == null || rawPassword.length() < MIN_LENGTH) {
            throw new IllegalArgumentException("Password must be at least " + MIN_LENGTH + " characters");
        }
    }
}
