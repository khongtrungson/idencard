package com.sso.auth.mfa.spi;

import com.sso.core.domain.AuthFactorType;

import java.util.List;
import java.util.Map;

/**
 * Pure Java service interface for MFA enrollment and user factor management.
 * Login verification is handled through {@link com.sso.core.spi.flow.AuthFactorProvider}.
 */
public interface MfaManagementService {

    List<AuthFactorType> listEnrolledMethods(String userId);

    Map<String, Object> beginEnrollment(String userId, AuthFactorType methodType);

    Map<String, Object> confirmEnrollment(String userId, AuthFactorType methodType, String code);

    void disableMethod(String userId, AuthFactorType methodType);
}
