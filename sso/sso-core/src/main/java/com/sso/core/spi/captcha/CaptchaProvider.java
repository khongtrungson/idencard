package com.sso.core.spi.captcha;

import java.util.Map;

/**
 * Extensible SPI for captcha providers (built-in SVG/Math, Turnstile, reCAPTCHA, etc.).
 */
public interface CaptchaProvider {

    String providerId();

    CaptchaChallenge generate(Map<String, Object> params);

    boolean verify(String challengeId, String userAnswer);
}
