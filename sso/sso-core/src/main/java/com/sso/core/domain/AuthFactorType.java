package com.sso.core.domain;

/**
 * Supported authentication factor types across primary (1FA) and secondary (2FA/MFA) steps.
 */
public enum AuthFactorType {
    PASSWORD,
    PASSKEY,
    QR,
    MFA_TOTP,
    MFA_EMAIL_OTP,
    MFA_SMS_OTP,
    MFA_RECOVERY_CODE
}
