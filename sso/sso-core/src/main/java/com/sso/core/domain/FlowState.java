package com.sso.core.domain;

/**
 * Lifecycle states of an authentication flow.
 */
public enum FlowState {
    INIT,
    CHALLENGE_REQUIRED,
    MFA_REQUIRED,
    AUTHENTICATED,
    FAILED,
    EXPIRED
}
