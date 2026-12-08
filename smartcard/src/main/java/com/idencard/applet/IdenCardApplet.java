package com.idencard.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;
import javacard.security.MessageDigest;

/**
 * IdenCard Enterprise SmartCard Applet.
 * Stores employee identity, access bitmask, photo hash, offline wallet balance,
 * monotonic transaction counter, and supports PIN + Challenge-Response auth.
 */
public class IdenCardApplet extends Applet {

    private static final byte CLA_IDENCARD = (byte) 0x80;

    private static final byte INS_GET_CARD_INFO = (byte) 0x10;
    private static final byte INS_VERIFY_PIN = (byte) 0x20;
    private static final byte INS_GET_IDENTITY = (byte) 0x30;
    private static final byte INS_SET_IDENTITY = (byte) 0x31;
    private static final byte INS_UPDATE_PIN = (byte) 0x40;
    private static final byte INS_UNBLOCK_PIN = (byte) 0x41;
    private static final byte INS_GET_BALANCE = (byte) 0x50;
    private static final byte INS_CREDIT_WALLET = (byte) 0x51;
    private static final byte INS_DEBIT_WALLET = (byte) 0x52;
    private static final byte INS_CHALLENGE_AUTH = (byte) 0x60;

    private static final short SW_PIN_FAILED_BASE = (short) 0x63C0;
    private static final short SW_INSUFFICIENT_BALANCE = (short) 0x6984;

    private static final byte PIN_TRY_LIMIT = (byte) 5;
    private static final byte MAX_PIN_SIZE = (byte) 8;
    private static final short MAX_IDENTITY_LEN = (short) 200;
    private static final short SERIAL_LEN = (short) 16;

    private final OwnerPIN pin;
    private final byte[] cardSerial;
    private short serialLen;

    private final byte[] identityData;
    private short identityLen;

    private final byte[] cardSecret;
    private final MessageDigest sha256;

    private int walletBalance;
    private int txCounter;

    protected IdenCardApplet(byte[] bArray, short bOffset, byte bLength) {
        pin = new OwnerPIN(PIN_TRY_LIMIT, MAX_PIN_SIZE);
        byte[] defaultPin = new byte[] { (byte) '1', (byte) '2', (byte) '3', (byte) '4' };
        pin.update(defaultPin, (short) 0, (byte) defaultPin.length);

        cardSerial = new byte[SERIAL_LEN];
        byte[] defaultSerial = new byte[] {
            'I', 'C', '-', '2', '0', '2', '6', '-', '0', '0', '0', '1'
        };
        Util.arrayCopyNonAtomic(defaultSerial, (short) 0, cardSerial, (short) 0, (short) defaultSerial.length);
        serialLen = (short) defaultSerial.length;

        identityData = new byte[MAX_IDENTITY_LEN];
        identityLen = (short) 0;

        cardSecret = new byte[] {
            0x49, 0x44, 0x45, 0x4E, 0x43, 0x41, 0x52, 0x44,
            0x2D, 0x53, 0x45, 0x43, 0x52, 0x45, 0x54, 0x31
        };
        sha256 = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);

        walletBalance = 0;
        txCounter = 0;

        register();
    }

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        new IdenCardApplet(bArray, bOffset, bLength);
    }

    @Override
    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }

        byte[] buffer = apdu.getBuffer();
        byte cla = buffer[ISO7816.OFFSET_CLA];
        byte ins = buffer[ISO7816.OFFSET_INS];

        if (cla != CLA_IDENCARD && cla != ISO7816.CLA_ISO7816) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }

        switch (ins) {
            case INS_GET_CARD_INFO:
                handleGetCardInfo(apdu, buffer);
                break;
            case INS_VERIFY_PIN:
                handleVerifyPin(apdu, buffer);
                break;
            case INS_GET_IDENTITY:
                handleGetIdentity(apdu, buffer);
                break;
            case INS_SET_IDENTITY:
                handleSetIdentity(apdu, buffer);
                break;
            case INS_UPDATE_PIN:
                handleUpdatePin(apdu, buffer);
                break;
            case INS_UNBLOCK_PIN:
                handleUnblockPin(apdu, buffer);
                break;
            case INS_GET_BALANCE:
                handleGetBalance(apdu, buffer);
                break;
            case INS_CREDIT_WALLET:
                handleCreditWallet(apdu, buffer);
                break;
            case INS_DEBIT_WALLET:
                handleDebitWallet(apdu, buffer);
                break;
            case INS_CHALLENGE_AUTH:
                handleChallengeAuth(apdu, buffer);
                break;
            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    /**
     * Returns: [triesRemaining (1B)] [isValidated (1B)] [serialLen (1B)] [serial (N B)]
     */
    private void handleGetCardInfo(APDU apdu, byte[] buffer) {
        buffer[0] = pin.getTriesRemaining();
        buffer[1] = pin.isValidated() ? (byte) 0x01 : (byte) 0x00;
        buffer[2] = (byte) serialLen;
        Util.arrayCopyNonAtomic(cardSerial, (short) 0, buffer, (short) 3, serialLen);
        apdu.setOutgoingAndSend((short) 0, (short) (3 + serialLen));
    }

    private void handleVerifyPin(APDU apdu, byte[] buffer) {
        short len = apdu.setIncomingAndReceive();
        if (len <= 0 || len > MAX_PIN_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (pin.getTriesRemaining() == 0) {
            ISOException.throwIt((short) 0x6983);
        }
        if (!pin.check(buffer, ISO7816.OFFSET_CDATA, (byte) len)) {
            ISOException.throwIt((short) (SW_PIN_FAILED_BASE | (pin.getTriesRemaining() & 0x0F)));
        }
    }

    private void handleGetIdentity(APDU apdu, byte[] buffer) {
        if (!pin.isValidated()) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        if (identityLen > 0) {
            Util.arrayCopyNonAtomic(identityData, (short) 0, buffer, (short) 0, identityLen);
        }
        apdu.setOutgoingAndSend((short) 0, identityLen);
    }

    /**
     * Personalizes card identity data (UTF-8 payload) and optionally updates serial if P1=1.
     */
    private void handleSetIdentity(APDU apdu, byte[] buffer) {
        short len = apdu.setIncomingAndReceive();
        if (len <= 0 || len > MAX_IDENTITY_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        JCSystem.beginTransaction();
        Util.arrayCopy(buffer, ISO7816.OFFSET_CDATA, identityData, (short) 0, len);
        identityLen = len;
        JCSystem.commitTransaction();
    }

    private void handleUpdatePin(APDU apdu, byte[] buffer) {
        if (!pin.isValidated()) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        short len = apdu.setIncomingAndReceive();
        if (len < 4 || len > MAX_PIN_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        pin.update(buffer, ISO7816.OFFSET_CDATA, (byte) len);
    }

    private void handleUnblockPin(APDU apdu, byte[] buffer) {
        short len = apdu.setIncomingAndReceive();
        if (len < 4 || len > MAX_PIN_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        pin.resetAndUnblock();
        pin.update(buffer, ISO7816.OFFSET_CDATA, (byte) len);
    }

    /**
     * Returns 8 bytes: [balance (4B big-endian)] [txCounter (4B big-endian)]
     */
    private void handleGetBalance(APDU apdu, byte[] buffer) {
        writeInt(buffer, (short) 0, walletBalance);
        writeInt(buffer, (short) 4, txCounter);
        apdu.setOutgoingAndSend((short) 0, (short) 8);
    }

    /**
     * Input: 4-byte amount (big-endian int > 0).
     * Returns: 8 bytes [newBalance (4B)] [newCounter (4B)]
     */
    private void handleCreditWallet(APDU apdu, byte[] buffer) {
        short len = apdu.setIncomingAndReceive();
        if (len != 4) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        int amount = readInt(buffer, ISO7816.OFFSET_CDATA);
        if (amount <= 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        JCSystem.beginTransaction();
        walletBalance += amount;
        txCounter++;
        JCSystem.commitTransaction();

        writeInt(buffer, (short) 0, walletBalance);
        writeInt(buffer, (short) 4, txCounter);
        apdu.setOutgoingAndSend((short) 0, (short) 8);
    }

    /**
     * Input: 4-byte amount (big-endian int > 0). Requires PIN validated.
     * Returns: 40 bytes: [newBalance (4B)] [newCounter (4B)] [SHA-256 MAC (32B)]
     */
    private void handleDebitWallet(APDU apdu, byte[] buffer) {
        if (!pin.isValidated()) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        short len = apdu.setIncomingAndReceive();
        if (len != 4) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        int amount = readInt(buffer, ISO7816.OFFSET_CDATA);
        if (amount <= 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        if (walletBalance < amount) {
            ISOException.throwIt(SW_INSUFFICIENT_BALANCE);
        }
        JCSystem.beginTransaction();
        walletBalance -= amount;
        txCounter++;
        JCSystem.commitTransaction();

        writeInt(buffer, (short) 0, walletBalance);
        writeInt(buffer, (short) 4, txCounter);

        sha256.reset();
        sha256.update(cardSerial, (short) 0, serialLen);
        sha256.update(buffer, (short) 0, (short) 8);
        sha256.doFinal(cardSecret, (short) 0, (short) cardSecret.length, buffer, (short) 8);

        apdu.setOutgoingAndSend((short) 0, (short) 40);
    }

    /**
     * Fast Challenge-Response (no PIN required) for attendance & door access.
     * Input: 8-byte or 16-byte challenge.
     * Returns: [serialLen (1B)] [serial (N B)] [SHA-256(challenge || serial || secret) (32B)]
     */
    private void handleChallengeAuth(APDU apdu, byte[] buffer) {
        short len = apdu.setIncomingAndReceive();
        if (len < 4 || len > 32) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        sha256.reset();
        sha256.update(buffer, ISO7816.OFFSET_CDATA, len);
        sha256.update(cardSerial, (short) 0, serialLen);
        sha256.doFinal(cardSecret, (short) 0, (short) cardSecret.length, buffer, (short) (1 + serialLen));

        buffer[0] = (byte) serialLen;
        Util.arrayCopyNonAtomic(cardSerial, (short) 0, buffer, (short) 1, serialLen);
        apdu.setOutgoingAndSend((short) 0, (short) (1 + serialLen + 32));
    }

    private int readInt(byte[] buf, short offset) {
        return ((buf[offset] & 0xFF) << 24)
             | ((buf[(short) (offset + 1)] & 0xFF) << 16)
             | ((buf[(short) (offset + 2)] & 0xFF) << 8)
             | (buf[(short) (offset + 3)] & 0xFF);
    }

    private void writeInt(byte[] buf, short offset, int val) {
        buf[offset] = (byte) (val >>> 24);
        buf[(short) (offset + 1)] = (byte) (val >>> 16);
        buf[(short) (offset + 2)] = (byte) (val >>> 8);
        buf[(short) (offset + 3)] = (byte) val;
    }
}
