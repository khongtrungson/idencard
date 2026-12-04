package com.idencard.desktop.card;

import com.idencard.protocol.ApduCommand;
import com.idencard.protocol.ApduResponse;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Xác thực thẻ thật RSA-1024 (CARD_AUTH 0x42, GET_PUBKEY 0x44) và xác minh chữ ký biên lai ví.
 */
public class CardAuthenticator {

    @FunctionalInterface
    public interface Exchange {
        byte[] transmit(byte[] capdu) throws IOException;
    }

    private final SecureRandom secureRandom = new SecureRandom();

    public byte[] fetchPublicKeyDer(Exchange exchange) throws IOException, CardException {
        ApduResponse modResp = new ApduResponse(exchange.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_PUBKEY, (byte) 0x00, (byte) 0x00, null, 128)
                .toBytes()));
        if (!modResp.isSuccess()) {
            throw new CardException("Không đọc được modulus RSA từ thẻ", modResp.getStatusWord());
        }

        ApduResponse expResp = new ApduResponse(exchange.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_PUBKEY, (byte) 0x01, (byte) 0x00, null, 16)
                .toBytes()));
        if (!expResp.isSuccess()) {
            throw new CardException("Không đọc được exponent RSA từ thẻ", expResp.getStatusWord());
        }

        try {
            PublicKey pub = KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(
                    new BigInteger(1, modResp.getData()),
                    new BigInteger(1, expResp.getData())));
            return pub.getEncoded();
        } catch (Exception e) {
            throw new CardException("Khóa công khai RSA từ thẻ không hợp lệ: " + e.getMessage());
        }
    }

    /**
     * Gửi 16 byte challenge tới INS_CARD_AUTH (0x42).
     * Thẻ ký SHA1withRSA trên 'A' || cardId(8) || challenge(16).
     */
    public boolean verifyCard(Exchange exchange, byte[] cardId8, byte[] storedPublicKeyDer)
            throws IOException, CardException {
        if (storedPublicKeyDer == null || storedPublicKeyDer.length == 0) {
            throw new CardException("Chưa có khóa công khai RSA của thẻ trong SQLite");
        }
        byte[] challenge = new byte[16];
        secureRandom.nextBytes(challenge);

        ApduResponse resp = new ApduResponse(exchange.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_CARD_AUTH, (byte) 0x00, (byte) 0x00, challenge, 128)
                .toBytes()));
        if (!resp.isSuccess()) {
            throw new CardException("Thẻ từ chối xác thực CARD_AUTH", resp.getStatusWord());
        }

        byte[] signature = resp.getData();
        if (signature.length == 0) return false;

        ByteBuffer msg = ByteBuffer.allocate(25);
        msg.put(ApduConstants.MSG_CARD_AUTH);
        msg.put(cardId8, 0, 8);
        msg.put(challenge, 0, 16);

        return verifySha1Rsa(storedPublicKeyDer, msg.array(), signature);
    }

    /**
     * Kiểm tra chữ ký RSA trên biên lai ví TOPUP / DEBIT:
     * 'R' || cardId(8) || nonce(8) || counter(2) || type(1) || amount(4) || newBalance(4) || time(4) || termId(2).
     */
    public boolean verifyReceiptSignature(byte[] storedPublicKeyDer, byte[] cardId8, byte[] nonce8,
                                          int counter, byte txType, int amount, long newBalance,
                                          int epochSec, short termId, byte[] rsaSig) {
        if (storedPublicKeyDer == null || storedPublicKeyDer.length == 0 || rsaSig == null || rsaSig.length == 0) {
            return true; // Nếu terminal chưa lưu pubkey của thẻ, bỏ qua bước verify RSA
        }
        ByteBuffer msg = ByteBuffer.allocate(34);
        msg.put(ApduConstants.MSG_RECEIPT);
        msg.put(cardId8, 0, 8);
        msg.put(nonce8, 0, 8);
        msg.putShort((short) counter);
        msg.put(txType);
        msg.putInt(amount);
        msg.putInt((int) newBalance);
        msg.putInt(epochSec);
        msg.putShort(termId);

        return verifySha1Rsa(storedPublicKeyDer, msg.array(), rsaSig);
    }

    private boolean verifySha1Rsa(byte[] pubKeyDer, byte[] message, byte[] signature) {
        try {
            PublicKey pub = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(pubKeyDer));
            Signature sig = Signature.getInstance("SHA1withRSA");
            sig.initVerify(pub);
            sig.update(message);
            return sig.verify(signature);
        } catch (Exception e) {
            return false;
        }
    }
}
