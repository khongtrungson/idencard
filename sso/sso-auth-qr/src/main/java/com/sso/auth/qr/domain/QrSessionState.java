package com.sso.auth.qr.domain;

/**
 * Lifecycle states of a cross-device QR login session.
 */
public enum QrSessionState {
    PENDING,
    SCANNED,
    CONFIRMED,
    REJECTED,
    EXPIRED
}
