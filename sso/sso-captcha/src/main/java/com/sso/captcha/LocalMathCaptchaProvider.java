package com.sso.captcha;

import com.sso.core.spi.captcha.CaptchaChallenge;
import com.sso.core.spi.captcha.CaptchaProvider;
import com.sso.core.spi.store.ChallengeStore;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

/**
 * Built-in SVG math captcha provider for local/demo usage without external API keys.
 */
@Component
public class LocalMathCaptchaProvider implements CaptchaProvider {

    private static final String CHALLENGE_PREFIX = "captcha:";
    private static final Duration TTL = Duration.ofMinutes(3);

    private final ChallengeStore challengeStore;
    private final SecureRandom random = new SecureRandom();

    public LocalMathCaptchaProvider(ChallengeStore challengeStore) {
        this.challengeStore = challengeStore;
    }

    @Override
    public String providerId() {
        return "local";
    }

    @Override
    public CaptchaChallenge generate(Map<String, Object> params) {
        int a = random.nextInt(1, 20);
        int b = random.nextInt(1, 20);
        String question = a + " + " + b + " = ?";
        String expected = String.valueOf(a + b);

        String challengeId = UUID.randomUUID().toString();
        challengeStore.put(CHALLENGE_PREFIX + challengeId, expected, TTL);

        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" width="140" height="40">
                  <rect width="140" height="40" rx="6" fill="#f1f5f9"/>
                  <text x="16" y="26" font-family="monospace" font-size="18" font-weight="bold" fill="#0f172a">%s</text>
                </svg>
                """.formatted(question);
        String imageDataUri = "data:image/svg+xml;base64,"
                + Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));

        return new CaptchaChallenge(
                challengeId,
                providerId(),
                "MATH_SVG",
                Map.of("question", question, "imageDataUri", imageDataUri),
                Instant.now().plus(TTL)
        );
    }

    @Override
    public boolean verify(String challengeId, String userAnswer) {
        if (challengeId == null || userAnswer == null) {
            return false;
        }
        return challengeStore.getAndConsume(CHALLENGE_PREFIX + challengeId, String.class)
                .map(expected -> expected.equals(userAnswer.trim()))
                .orElse(false);
    }
}
