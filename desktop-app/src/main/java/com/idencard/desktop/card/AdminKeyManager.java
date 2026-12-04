package com.idencard.desktop.card;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

/**
 * Quản lý cặp khóa RSA-1024 của Admin dùng cho SET_ADMIN_KEY, ADMIN_AUTH và TOPUP.
 * Tự động tạo và lưu cục bộ trong ~/.idencard-desktop/admin_rsa.key/.pub để dùng xuyên suốt các phiên.
 */
public class AdminKeyManager {

    private final KeyPair keyPair;

    public AdminKeyManager() {
        this(Path.of(System.getProperty("user.home"), ".idencard-desktop"));
    }

    public AdminKeyManager(Path dir) {
        try {
            Files.createDirectories(dir);
            Path privPath = dir.resolve("admin_rsa.priv");
            Path pubPath = dir.resolve("admin_rsa.pub");
            if (Files.exists(privPath) && Files.exists(pubPath)) {
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(privPath)));
                RSAPublicKey pub = (RSAPublicKey) kf.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(pubPath)));
                this.keyPair = new KeyPair(pub, priv);
            } else {
                KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
                kpg.initialize(1024);
                this.keyPair = kpg.generateKeyPair();
                Files.write(privPath, keyPair.getPrivate().getEncoded());
                Files.write(pubPath, keyPair.getPublic().getEncoded());
            }
        } catch (Exception e) {
            throw new IllegalStateException("Không thể khởi tạo khóa RSA Admin: " + e.getMessage(), e);
        }
    }

    public byte[] getModulus128() {
        RSAPublicKey pub = (RSAPublicKey) keyPair.getPublic();
        return toFixedUnsigned(pub.getModulus(), 128);
    }

    public byte[] getExponentBytes() {
        RSAPublicKey pub = (RSAPublicKey) keyPair.getPublic();
        return toMinimalUnsigned(pub.getPublicExponent());
    }

    /** Ký thông điệp ADMIN_AUTH: 'M' || cardId(8) || challenge(16). */
    public byte[] signAdminAuth(byte[] cardId8, byte[] challenge16) {
        ByteBuffer bb = ByteBuffer.allocate(25);
        bb.put(ApduConstants.MSG_ADMIN_AUTH);
        bb.put(cardId8, 0, 8);
        bb.put(challenge16, 0, 16);
        return signSha1Rsa(bb.array());
    }

    /** Ký thông điệp TOPUP: 'T' || cardId(8) || txCounter(2) || amount(4) || time(4). */
    public byte[] signTopup(byte[] cardId8, int txCounter, int amount, int epochSec) {
        ByteBuffer bb = ByteBuffer.allocate(19);
        bb.put(ApduConstants.MSG_TOPUP);
        bb.put(cardId8, 0, 8);
        bb.putShort((short) txCounter);
        bb.putInt(amount);
        bb.putInt(epochSec);
        return signSha1Rsa(bb.array());
    }

    private byte[] signSha1Rsa(byte[] message) {
        try {
            Signature sig = Signature.getInstance("SHA1withRSA");
            sig.initSign(keyPair.getPrivate());
            sig.update(message);
            return sig.sign();
        } catch (Exception e) {
            throw new IllegalStateException("Lỗi ký RSA Admin: " + e.getMessage(), e);
        }
    }

    private static byte[] toFixedUnsigned(BigInteger bi, int len) {
        byte[] raw = bi.toByteArray();
        if (raw.length == len) return raw;
        if (raw.length == len + 1 && raw[0] == 0) {
            return Arrays.copyOfRange(raw, 1, raw.length);
        }
        byte[] out = new byte[len];
        int copyLen = Math.min(raw.length, len);
        System.arraycopy(raw, raw.length - copyLen, out, len - copyLen, copyLen);
        return out;
    }

    private static byte[] toMinimalUnsigned(BigInteger bi) {
        byte[] raw = bi.toByteArray();
        if (raw.length > 1 && raw[0] == 0) {
            return Arrays.copyOfRange(raw, 1, raw.length);
        }
        return raw;
    }
}
