package com.sso.core.spi.captcha;

import com.sso.core.domain.AuthContext;

/**
 * Determines whether a captcha check is required for the current authentication context.
 */
public interface CaptchaPolicy {

    boolean isRequired(AuthContext context);
}
