package com.idencard.desktop;

import com.idencard.desktop.card.AdminKeyManager;
import com.idencard.desktop.card.ApduConstants;
import com.idencard.desktop.card.CardAuthenticator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class AdminKeyAndAuthTest {

    @Test
    void persistsAdminRsaKeyPairAndSignsAuthAndTopup(@TempDir Path tmp) throws Exception {
        AdminKeyManager m1 = new AdminKeyManager(tmp);
        AdminKeyManager m2 = new AdminKeyManager(tmp);

        assertArrayEquals(m1.getModulus128(), m2.getModulus128());
        assertArrayEquals(m1.getExponentBytes(), m2.getExponentBytes());
        assertEquals(128, m1.getModulus128().length);

        byte[] cardId = new byte[] { 1, 2, 3, 4, 5, 6, 7, 8 };
        byte[] chal = new byte[16];
        Arrays.fill(chal, (byte) 0x5A);

        byte[] authSig = m1.signAdminAuth(cardId, chal);
        assertEquals(128, authSig.length);

        byte[] topupSig = m1.signTopup(cardId, 3, 100_000, 1_700_000_000);
        assertEquals(128, topupSig.length);
    }

    @Test
    void verifiesCardAuthAndWalletReceiptRsaSignatures() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(1024);
        KeyPair cardKp = kpg.generateKeyPair();
        byte[] cardPubDer = cardKp.getPublic().getEncoded();
        byte[] cardId = new byte[] { 10, 20, 30, 40, 50, 60, 70, 80 };

        CardAuthenticator auth = new CardAuthenticator();

        boolean ok = auth.verifyCard(capdu -> {
            try {
                byte[] challenge = Arrays.copyOfRange(capdu, 5, 21);
                ByteBuffer msg = ByteBuffer.allocate(25);
                msg.put(ApduConstants.MSG_CARD_AUTH);
                msg.put(cardId);
                msg.put(challenge);
                Signature s = Signature.getInstance("SHA1withRSA");
                s.initSign(cardKp.getPrivate());
                s.update(msg.array());
                return concat(s.sign(), new byte[] { (byte) 0x90, 0x00 });
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, cardId, cardPubDer);
        assertTrue(ok);

        byte[] nonce = new byte[] { 1, 1, 2, 2, 3, 3, 4, 4 };
        ByteBuffer receiptMsg = ByteBuffer.allocate(34);
        receiptMsg.put(ApduConstants.MSG_RECEIPT);
        receiptMsg.put(cardId);
        receiptMsg.put(nonce);
        receiptMsg.putShort((short) 5);
        receiptMsg.put(ApduConstants.TX_DEBIT);
        receiptMsg.putInt(35_000);
        receiptMsg.putInt(165_000);
        receiptMsg.putInt(1_700_000_123);
        receiptMsg.putShort((short) 101);

        Signature s = Signature.getInstance("SHA1withRSA");
        s.initSign(cardKp.getPrivate());
        s.update(receiptMsg.array());
        byte[] receiptSig = s.sign();

        assertTrue(auth.verifyReceiptSignature(cardPubDer, cardId, nonce, 5,
                ApduConstants.TX_DEBIT, 35_000, 165_000L, 1_700_000_123, (short) 101, receiptSig));
        assertFalse(auth.verifyReceiptSignature(cardPubDer, cardId, nonce, 5,
                ApduConstants.TX_DEBIT, 99_999, 165_000L, 1_700_000_123, (short) 101, receiptSig));
    }

    private static byte[] concat(byte[] a, byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(a);
        out.writeBytes(b);
        return out.toByteArray();
    }
}
