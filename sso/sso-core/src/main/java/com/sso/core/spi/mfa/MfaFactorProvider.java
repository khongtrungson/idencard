package com.sso.core.spi.mfa;

import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;

import java.util.Map;

/**
 * Extensible SPI for MFA methods (TOTP, Email OTP, SMS OTP, Recovery Codes).
 */
public interface MfaFactorProvider {

    AuthFactorType methodType();

    Map<String, Object> initiateChallenge(AuthContext context);

    boolean verifyCode(AuthContext context, String code);

    Map<String, Object> beginEnrollment(String userId);

    boolean confirmEnrollment(String userId, String code);
}
