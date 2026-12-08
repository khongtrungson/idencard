package com.sso.auth.mfa;

import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.spi.mfa.MfaFactorProvider;
import com.sso.core.spi.store.ChallengeStore;
import com.sso.core.spi.store.CredentialStore;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * RFC 6238 TOTP MFA provider using HmacSHA1 (6 digits, 30-second window).
 */
@Component
public class TotpMfaProvider implements MfaFactorProvider {

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final String ENROLL_PREFIX = "mfa:totp:enroll:";
    private static final int TIME_STEP_SECONDS = 30;
    private static final int CODE_DIGITS = 6;

    private final CredentialStore credentialStore;
    private final ChallengeStore challengeStore;
    private final SecureRandom random = new SecureRandom();

    public TotpMfaProvider(CredentialStore credentialStore, ChallengeStore challengeStore) {
        this.credentialStore = credentialStore;
        this.challengeStore = challengeStore;
    }

    @Override
    public AuthFactorType methodType() {
        return AuthFactorType.MFA_TOTP;
    }

    @Override
    public Map<String, Object> initiateChallenge(AuthContext context) {
        return Map.of("method", AuthFactorType.MFA_TOTP.name(), "digits", CODE_DIGITS);
    }

    @Override
    public boolean verifyCode(AuthContext context, String code) {
        List<UserCredential> creds = credentialStore.findByUserAndType(context.userId(), AuthFactorType.MFA_TOTP);
        return creds.stream().anyMatch(c -> verifyTotp(c.secretOrPublicKey(), code));
    }

    @Override
    public Map<String, Object> beginEnrollment(String userId) {
        byte[] secretBytes = new byte[20];
        random.nextBytes(secretBytes);
        String base32Secret = encodeBase32(secretBytes);
        challengeStore.put(ENROLL_PREFIX + userId, base32Secret, Duration.ofMinutes(10));
        String otpAuthUri = "otpauth://totp/SSO:" + userId + "?secret=" + base32Secret + "&issuer=SSO";
        return Map.of("secret", base32Secret, "otpauthUri", otpAuthUri);
    }

    @Override
    public boolean confirmEnrollment(String userId, String code) {
        return challengeStore.get(ENROLL_PREFIX + userId, String.class)
                .filter(secret -> verifyTotp(secret, code))
                .map(secret -> {
                    challengeStore.delete(ENROLL_PREFIX + userId);
                    credentialStore.save(new UserCredential(
                            UUID.randomUUID().toString(),
                            userId,
                            AuthFactorType.MFA_TOTP,
                            secret,
                            Map.of(),
                            Instant.now(),
                            false
                    ));
                    return true;
                })
                .orElse(false);
    }

    public boolean verifyTotp(String base32Secret, String code) {
        if (base32Secret == null || code == null || code.trim().length() != CODE_DIGITS) {
            return false;
        }
        long currentBucket = Instant.now().getEpochSecond() / TIME_STEP_SECONDS;
        byte[] key = decodeBase32(base32Secret);
        for (long offset = -1; offset <= 1; offset++) {
            if (generateCode(key, currentBucket + offset).equals(code.trim())) {
                return true;
            }
        }
        return false;
    }

    public String generateCodeForNow(String base32Secret) {
        long currentBucket = Instant.now().getEpochSecond() / TIME_STEP_SECONDS;
        return generateCode(decodeBase32(base32Secret), currentBucket);
    }

    private String generateCode(byte[] key, long counter) {
        try {
            byte[] data = ByteBuffer.allocate(8).putLong(counter).array();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            int otp = binary % 1_000_000;
            return String.format("%06d", otp);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute TOTP", e);
        }
    }

    private static String encodeBase32(byte[] data) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0;
        int bitsLeft = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                sb.append(BASE32_ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1F));
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            sb.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1F));
        }
        return sb.toString();
    }

    private static byte[] decodeBase32(String input) {
        String clean = input.replace("=", "").replaceAll("\\s+", "").toUpperCase();
        byte[] out = new byte[clean.length() * 5 / 8];
        int buffer = 0;
        int bitsLeft = 0;
        int idx = 0;
        for (char c : clean.toCharArray()) {
            int val = BASE32_ALPHABET.indexOf(c);
            if (val < 0) {
                throw new IllegalArgumentException("Invalid Base32 char: " + c);
            }
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                out[idx++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        return out;
    }
}
