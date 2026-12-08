package com.sso.core.spi.store;

import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;

import java.util.List;
import java.util.Optional;

/**
 * Credential repository SPI for password hashes, WebAuthn public keys, TOTP secrets, etc.
 */
public interface CredentialStore {

    Optional<UserCredential> findById(String credentialId);

    List<UserCredential> findByUserAndType(String userId, AuthFactorType type);

    UserCredential save(UserCredential credential);

    void revoke(String credentialId);
}
