package com.sso.auth.password.spi;

/**
 * Pure Java service interface for password credential management.
 * Login verification is handled through {@link com.sso.core.spi.flow.AuthFactorProvider}.
 */
public interface PasswordManagementService {

    void setPassword(String userId, String rawPassword);

    void changePassword(String userId, String currentPassword, String newPassword);
}
