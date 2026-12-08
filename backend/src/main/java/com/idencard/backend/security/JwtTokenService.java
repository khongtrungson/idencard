package com.idencard.backend.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtTokenService {

    private final byte[] secret;

    public JwtTokenService(@Value("${idencard.security.dev-token-secret}") String secretStr) {
        byte[] raw = secretStr.getBytes(StandardCharsets.UTF_8);
        if (raw.length < 32) {
            byte[] padded = new byte[32];
            System.arraycopy(raw, 0, padded, 0, raw.length);
            this.secret = padded;
        } else {
            this.secret = raw;
        }
    }

    public String issueDemoToken(Long employeeId, String empCode, String username, String fullName, String role) {
        try {
            JWSSigner signer = new MACSigner(secret);
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .subject(username)
                    .claim("employeeId", employeeId)
                    .claim("empCode", empCode)
                    .claim("fullName", fullName)
                    .claim("role", role)
                    .issuer("idencard-local")
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(86400)))
                    .build();
            SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            signed.sign(signer);
            return signed.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("Cannot issue token", e);
        }
    }

    public JWTClaimsSet verifyDemoToken(String token) {
        try {
            SignedJWT signed = SignedJWT.parse(token);
            JWSVerifier verifier = new MACVerifier(secret);
            if (!signed.verify(verifier)) {
                return null;
            }
            JWTClaimsSet claims = signed.getJWTClaimsSet();
            if (claims.getExpirationTime() == null || claims.getExpirationTime().before(new Date())) {
                return null;
            }
            return claims;
        } catch (Exception e) {
            return null;
        }
    }
}
