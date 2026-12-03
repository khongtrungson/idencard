package com.idencard.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.CryptoException;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.MessageDigest;
import javacard.security.RSAPublicKey;
import javacard.security.RandomData;
import javacard.security.Signature;
import javacardx.crypto.Cipher;

/**
 * IdenCard applet - multi-tier identity card.
 *
 * Features:
 *  - Profile (id, name, dob, department, position), access control,
 *    face embedding (128 B) and photo (<= PHOTO_MAX), all encrypted with AES.
 *  - PIN (max 3 tries, changeable, admin unblock). The AES data key (DEK) is
 *    wrapped by a key derived from the PIN, so changing the PIN only re-wraps
 *    16 bytes instead of re-encrypting the photo.
 *  - Offline wallet: top-up (PIN + admin RSA signature), debit (PIN, card RSA
 *    signed receipt), atomic transactions, ring log of 10 entries.
 *  - CARD_AUTH: RSA challenge-response, anti-clone.
 *  - Tiered access: normal zones (permission only) and sensitive zones
 *    (permission + PIN, then the terminal reads the face embedding).
 *
 * Target: Java Card 2.2.x API (no int, no ECC, short APDU only).
 * AID: F00000000101020304
 *
 * No secure channel: PIN travels in clear between host and card.
 */
public class IdenCardApplet extends Applet {

    // ---------------------------------------------------------------- CLA/INS
    public static final byte CLA_IDENCARD = (byte) 0x80;

    public static final byte INS_GET_CARD_INFO   = (byte) 0x10;
    public static final byte INS_VERIFY_PIN      = (byte) 0x20;
    public static final byte INS_CHANGE_PIN      = (byte) 0x22;
    public static final byte INS_UNBLOCK_PIN     = (byte) 0x24;
    public static final byte INS_GET_CHALLENGE   = (byte) 0x2A;
    public static final byte INS_ADMIN_AUTH      = (byte) 0x2C;
    public static final byte INS_GET_IDENTITY    = (byte) 0x30;
    public static final byte INS_GET_FACE        = (byte) 0x32;
    public static final byte INS_GET_PHOTO       = (byte) 0x34;
    public static final byte INS_GET_PHOTO_LEN   = (byte) 0x35;
    public static final byte INS_SET_FACE        = (byte) 0x36;
    public static final byte INS_SET_PHOTO       = (byte) 0x37;
    public static final byte INS_UPDATE_IDENTITY = (byte) 0x38;
    public static final byte INS_SET_PHOTO_LEN   = (byte) 0x39;
    public static final byte INS_SET_ACCESS      = (byte) 0x3A;
    public static final byte INS_CARD_AUTH       = (byte) 0x42;
    public static final byte INS_GET_PUBKEY      = (byte) 0x44;
    public static final byte INS_INIT_CARD       = (byte) 0x50;
    public static final byte INS_SET_ADMIN_KEY   = (byte) 0x52;
    public static final byte INS_SET_LIMITS      = (byte) 0x56;
    public static final byte INS_FINALIZE        = (byte) 0x5E;
    public static final byte INS_CHECK_ACCESS    = (byte) 0x60;
    public static final byte INS_GET_BALANCE     = (byte) 0x70;
    public static final byte INS_TOPUP           = (byte) 0x72;
    public static final byte INS_DEBIT           = (byte) 0x74;
    public static final byte INS_GET_TX_LOG      = (byte) 0x76;

    // ------------------------------------------------------------ status words
    public static final short SW_PIN_FAILED_BASE = (short) 0x63C0; // 63Cx, x = tries left
    public static final short SW_PIN_BLOCKED     = (short) 0x6983;
    public static final short SW_SECURITY        = (short) 0x6982;
    public static final short SW_BAD_STATE       = (short) 0x6985;
    public static final short SW_WRONG_DATA      = (short) 0x6A80;
    public static final short SW_NO_SPACE        = (short) 0x6A84;
    public static final short SW_BAD_P1P2        = (short) 0x6A86;
    public static final short SW_NOT_FOUND       = (short) 0x6A88;
    public static final short SW_INSUFFICIENT    = (short) 0x6F10; // not enough balance
    public static final short SW_LIMIT           = (short) 0x6F11; // limit exceeded
    public static final short SW_BAD_SIG         = (short) 0x6F12; // RSA signature invalid
    public static final short SW_COUNTER_FULL    = (short) 0x6F13;
    public static final short SW_ACCESS_DENIED   = (short) 0x6F20;

    // ------------------------------------------------------------------ states
    private static final byte ST_BLANK         = (byte) 0;
    private static final byte ST_PERSONALIZING = (byte) 1;
    private static final byte ST_ISSUED        = (byte) 2;

    // persistent data flags
    private static final byte DF_PROFILE   = (byte) 0x01;
    private static final byte DF_FACE      = (byte) 0x02;
    private static final byte DF_ADMIN_MOD = (byte) 0x04;
    private static final byte DF_ADMIN_EXP = (byte) 0x08;

    // transient session flags (index into flags[])
    private static final short F_ADMIN = (short) 0;
    private static final short F_DEK   = (short) 1;
    private static final short F_CHAL  = (short) 2;

    // ------------------------------------------------------------------ sizes
    private static final byte PIN_MAX_TRIES = (byte) 3;
    private static final byte PIN_MAX_SIZE  = (byte) 8;
    private static final short PIN_MIN_LEN  = (short) 4;

    private static final short LEN_ID   = (short) 8;
    private static final short LEN_NAME = (short) 32;
    private static final short LEN_DOB  = (short) 8;
    private static final short LEN_DEPT = (short) 16;
    private static final short LEN_POS  = (short) 16;
    private static final short OFF_ID   = (short) 0;
    private static final short OFF_NAME = (short) 8;
    private static final short OFF_DOB  = (short) 40;
    private static final short OFF_DEPT = (short) 48;
    private static final short OFF_POS  = (short) 64;
    private static final short LEN_PROFILE = (short) 80;   // multiple of 16

    private static final short LEN_FACE   = (short) 128;
    private static final short PHOTO_MAX  = (short) 8192;  // multiple of 16, adjust to EEPROM
    private static final short CHUNK_MAX  = (short) 240;   // multiple of 16
    private static final short RSA_LEN    = (short) 128;   // RSA-1024
    private static final short LOG_ENTRIES = (short) 10;
    private static final short LOG_REC     = (short) 16;

    private static final short TMP_LEN = (short) 96;

    // field codes for UPDATE_IDENTITY (P1)
    private static final byte FLD_ALL  = (byte) 0;
    private static final byte FLD_ID   = (byte) 1;
    private static final byte FLD_NAME = (byte) 2;
    private static final byte FLD_DOB  = (byte) 3;
    private static final byte FLD_DEPT = (byte) 4;
    private static final byte FLD_POS  = (byte) 5;

    // encryption regions (tweak domain)
    private static final byte REG_PROFILE = (byte) 1;
    private static final byte REG_FACE    = (byte) 2;
    private static final byte REG_PHOTO   = (byte) 3;

    private static final byte TX_TOPUP = (byte) 1;
    private static final byte TX_DEBIT = (byte) 2;

    // domain separation prefixes of signed messages
    private static final byte MSG_CARD_AUTH  = (byte) 'A';
    private static final byte MSG_ADMIN_AUTH = (byte) 'M';
    private static final byte MSG_TOPUP      = (byte) 'T';
    private static final byte MSG_RECEIPT    = (byte) 'R';

    private static final byte[] CARD_SERIAL = {
        'I', 'C', '-', '2', '0', '2', '6', '-', '0', '0', '0', '1'
    };

    // --------------------------------------------------- persistent (EEPROM)
    private final OwnerPIN pin;
    private byte state;
    private byte dataFlags;

    private final byte[] cardId;     // 8 random bytes, generated at INIT_CARD
    private final byte[] salt;       // 16, PIN KDF salt
    private final byte[] wrapPin;    // 16, DEK wrapped by KEK(PIN)
    private final byte[] wrapRec;    // 16, DEK wrapped by recKey (admin recovery)
    private final byte[] recKey;     // 16, only usable after ADMIN_AUTH

    private final byte[] profileCt;  // 80, encrypted
    private final byte[] faceCt;     // 128, encrypted
    private final byte[] photoCt;    // PHOTO_MAX, encrypted
    private short photoLen;
    private final byte[] accessCtl;  // [mask hi, mask lo, max sensitivity]

    private final byte[] balance;    // 4 bytes big-endian unsigned
    private final byte[] maxBalance; // 4
    private final byte[] maxTx;      // 4
    private short txCounter;
    private final byte[] txLog;      // LOG_ENTRIES * LOG_REC
    private byte logHead;            // next slot to write
    private byte logCount;

    private final KeyPair cardKeys;        // RSA-1024, private key never leaves the card
    private final RSAPublicKey adminPub;   // admin public key (verifies TOPUP, ADMIN_AUTH)

    // ------------------------------------------------------- crypto objects
    private final Signature sigRsa;
    private final MessageDigest sha;
    private final RandomData rnd;
    private final Cipher aesEnc;
    private final Cipher aesDec;
    private final AESKey workKey;

    // ------------------------------------------------------- transient (RAM)
    private final byte[] dek;    // 16, plaintext data key, only after PIN/admin auth
    private final byte[] tmp;    // scratch
    private final byte[] work;   // 80, profile working copy
    private final byte[] msg;    // 40, message to sign / verify
    private final byte[] chal;   // 16, admin challenge
    private final byte[] flags;  // session flags

    // ======================================================================
    // Install
    // ======================================================================
    public static void install(byte[] bArray, short bOffset, byte bLength) {
        if (bArray == null || bLength == 0 || bOffset >= (short) bArray.length || bArray[bOffset] == 0) {
            new IdenCardApplet().register();
        } else {
            new IdenCardApplet().register(bArray, (short) (bOffset + 1), bArray[bOffset]);
        }
    }

    protected IdenCardApplet() {
        pin = new OwnerPIN(PIN_MAX_TRIES, PIN_MAX_SIZE);
        state = ST_BLANK;

        cardId = new byte[8];
        salt = new byte[16];
        wrapPin = new byte[16];
        wrapRec = new byte[16];
        recKey = new byte[16];

        profileCt = new byte[LEN_PROFILE];
        faceCt = new byte[LEN_FACE];
        photoCt = new byte[PHOTO_MAX];
        accessCtl = new byte[3];

        balance = new byte[4];
        maxBalance = new byte[4];
        maxTx = new byte[4];
        // default limits: balance 10,000,000 (0x00989680), per tx 500,000 (0x0007A120)
        maxBalance[1] = (byte) 0x98; maxBalance[2] = (byte) 0x96; maxBalance[3] = (byte) 0x80;
        maxTx[1] = (byte) 0x07; maxTx[2] = (byte) 0xA1; maxTx[3] = (byte) 0x20;
        txLog = new byte[(short) (LOG_ENTRIES * LOG_REC)];

        cardKeys = new KeyPair(KeyPair.ALG_RSA, KeyBuilder.LENGTH_RSA_1024);
        adminPub = (RSAPublicKey) KeyBuilder.buildKey(KeyBuilder.TYPE_RSA_PUBLIC,
                KeyBuilder.LENGTH_RSA_1024, false);

        sigRsa = Signature.getInstance(Signature.ALG_RSA_SHA_PKCS1, false);
        sha = MessageDigest.getInstance(MessageDigest.ALG_SHA, false);
        rnd = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        aesEnc = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_ECB_NOPAD, false);
        aesDec = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_ECB_NOPAD, false);

        // transient AES key avoids EEPROM writes on every setKey; fall back if unsupported
        AESKey k;
        try {
            k = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT,
                    KeyBuilder.LENGTH_AES_128, false);
        } catch (CryptoException e) {
            k = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES,
                    KeyBuilder.LENGTH_AES_128, false);
        }
        workKey = k;

        dek = JCSystem.makeTransientByteArray((short) 16, JCSystem.CLEAR_ON_DESELECT);
        tmp = JCSystem.makeTransientByteArray(TMP_LEN, JCSystem.CLEAR_ON_DESELECT);
        work = JCSystem.makeTransientByteArray(LEN_PROFILE, JCSystem.CLEAR_ON_DESELECT);
        msg = JCSystem.makeTransientByteArray((short) 40, JCSystem.CLEAR_ON_DESELECT);
        chal = JCSystem.makeTransientByteArray((short) 16, JCSystem.CLEAR_ON_DESELECT);
        flags = JCSystem.makeTransientByteArray((short) 4, JCSystem.CLEAR_ON_DESELECT);
    }

    @Override
    public boolean select() {
        clearSession();
        return true;
    }

    @Override
    public void deselect() {
        clearSession();
    }

    private void clearSession() {
        pin.reset();
        Util.arrayFillNonAtomic(flags, (short) 0, (short) 4, (byte) 0);
        Util.arrayFillNonAtomic(dek, (short) 0, (short) 16, (byte) 0);
        Util.arrayFillNonAtomic(chal, (short) 0, (short) 16, (byte) 0);
    }

    // ======================================================================
    // Dispatch
    // ======================================================================
    @Override
    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] b = apdu.getBuffer();
        if (b[ISO7816.OFFSET_CLA] != CLA_IDENCARD) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }
        byte ins = b[ISO7816.OFFSET_INS];
        if (state == ST_BLANK && ins != INS_GET_CARD_INFO && ins != INS_INIT_CARD) {
            ISOException.throwIt(SW_BAD_STATE);
        }

        switch (ins) {
            case INS_GET_CARD_INFO:   getCardInfo(apdu);     break;
            case INS_VERIFY_PIN:      verifyPin(apdu);       break;
            case INS_CHANGE_PIN:      changePin(apdu);       break;
            case INS_UNBLOCK_PIN:     unblockPin(apdu);      break;
            case INS_GET_CHALLENGE:   getChallenge(apdu);    break;
            case INS_ADMIN_AUTH:      adminAuth(apdu);       break;
            case INS_GET_IDENTITY:    getIdentity(apdu);     break;
            case INS_GET_FACE:        getFace(apdu);         break;
            case INS_GET_PHOTO:       getPhoto(apdu);        break;
            case INS_GET_PHOTO_LEN:   getPhotoLen(apdu);     break;
            case INS_SET_FACE:        setFace(apdu);         break;
            case INS_SET_PHOTO:       setPhoto(apdu);        break;
            case INS_UPDATE_IDENTITY: updateIdentity(apdu);  break;
            case INS_SET_PHOTO_LEN:   setPhotoLen(apdu);     break;
            case INS_SET_ACCESS:      setAccess(apdu);       break;
            case INS_CARD_AUTH:       cardAuth(apdu);        break;
            case INS_GET_PUBKEY:      getPubKey(apdu);       break;
            case INS_INIT_CARD:       initCard(apdu);        break;
            case INS_SET_ADMIN_KEY:   setAdminKey(apdu);     break;
            case INS_SET_LIMITS:      setLimits(apdu);       break;
            case INS_FINALIZE:        finalizeCard(apdu);    break;
            case INS_CHECK_ACCESS:    checkAccess(apdu);     break;
            case INS_GET_BALANCE:     getBalance(apdu);      break;
            case INS_TOPUP:           topup(apdu);           break;
            case INS_DEBIT:           debit(apdu);           break;
            case INS_GET_TX_LOG:      getTxLog(apdu);        break;
            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    // ======================================================================
    // Small helpers
    // ======================================================================

    /** Receives all command data, checks it matches Lc, returns Lc. */
    private static short receive(APDU apdu) {
        byte[] b = apdu.getBuffer();
        short lc = (short) (b[ISO7816.OFFSET_LC] & 0xFF);
        short got = apdu.setIncomingAndReceive();
        if (got != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        return lc;
    }

    private void needIssued() {
        if (state != ST_ISSUED) {
            ISOException.throwIt(SW_BAD_STATE);
        }
    }

    /** PIN verified in this session (which also means the DEK is loaded). */
    private void requirePin() {
        if (!pin.isValidated() || flags[F_DEK] == 0) {
            ISOException.throwIt(SW_SECURITY);
        }
    }

    /** Write permission for encrypted data. */
    private boolean mayWrite(boolean privileged) {
        if (flags[F_DEK] == 0) {
            return false;
        }
        if (state == ST_PERSONALIZING || flags[F_ADMIN] != 0) {
            return true;
        }
        return !privileged && pin.isValidated();
    }

    private boolean adminKeyReady() {
        return (dataFlags & (DF_ADMIN_MOD | DF_ADMIN_EXP)) == (DF_ADMIN_MOD | DF_ADMIN_EXP);
    }

    private void wipeTmp() {
        Util.arrayFillNonAtomic(tmp, (short) 0, TMP_LEN, (byte) 0);
    }

    // ---------------------------------------------------------------- 32-bit
    private static short cmp4(byte[] a, short ao, byte[] b, short bo) {
        for (short i = 0; i < 4; i++) {
            short x = (short) (a[(short) (ao + i)] & 0xFF);
            short y = (short) (b[(short) (bo + i)] & 0xFF);
            if (x != y) {
                return (x < y) ? (short) -1 : (short) 1;
            }
        }
        return 0;
    }

    private static boolean isZero4(byte[] a, short ao) {
        return (a[ao] | a[(short) (ao + 1)] | a[(short) (ao + 2)] | a[(short) (ao + 3)]) == 0;
    }

    /** r = a + b, returns true on carry out. */
    private static boolean add4(byte[] a, short ao, byte[] b, short bo, byte[] r, short ro) {
        short c = 0;
        for (short i = 3; i >= 0; i--) {
            short s = (short) ((a[(short) (ao + i)] & 0xFF) + (b[(short) (bo + i)] & 0xFF) + c);
            r[(short) (ro + i)] = (byte) s;
            c = (short) (s >> 8);
        }
        return c != 0;
    }

    /** r = a - b (caller guarantees a >= b). */
    private static void sub4(byte[] a, short ao, byte[] b, short bo, byte[] r, short ro) {
        short br = 0;
        for (short i = 3; i >= 0; i--) {
            short s = (short) ((a[(short) (ao + i)] & 0xFF) - (b[(short) (bo + i)] & 0xFF) - br);
            r[(short) (ro + i)] = (byte) s;
            br = (s < 0) ? (short) 1 : (short) 0;
        }
    }

    // ---------------------------------------------------------------- crypto
    /** AES-128 single block ECB. */
    private void aesBlock(byte[] key, short ko, boolean enc,
                          byte[] in, short io, byte[] out, short oo) {
        workKey.setKey(key, ko);
        if (enc) {
            aesEnc.init(workKey, Cipher.MODE_ENCRYPT);
            aesEnc.doFinal(in, io, (short) 16, out, oo);
        } else {
            aesDec.init(workKey, Cipher.MODE_DECRYPT);
            aesDec.doFinal(in, io, (short) 16, out, oo);
        }
    }

    /** KEK = SHA(salt || PIN); 20 bytes written at out[oo], first 16 are the key. */
    private void deriveKek(byte[] s, short so, byte[] p, short po, short pl,
                           byte[] out, short oo) {
        sha.reset();
        sha.update(s, so, (short) 16);
        sha.doFinal(p, po, pl, out, oo);
    }

    /**
     * Tweakable block encryption (XEX style) with the DEK, in place.
     * C = E(P ^ T) ^ T, T = E(region || blockIndex). Every 16-byte block can be
     * processed independently, so photos can be read/written chunk by chunk.
     * len must be a multiple of 16.
     */
    private void xex(byte[] buf, short off, short len, byte region, short firstBlock, boolean enc) {
        workKey.setKey(dek, (short) 0);
        aesEnc.init(workKey, Cipher.MODE_ENCRYPT);
        if (!enc) {
            aesDec.init(workKey, Cipher.MODE_DECRYPT);
        }
        short blocks = (short) (len >> 4);
        for (short i = 0; i < blocks; i++) {
            short idx = (short) (firstBlock + i);
            Util.arrayFillNonAtomic(tmp, (short) 0, (short) 16, (byte) 0);
            tmp[0] = region;
            tmp[1] = (byte) (idx >> 8);
            tmp[2] = (byte) idx;
            aesEnc.doFinal(tmp, (short) 0, (short) 16, tmp, (short) 16);   // T = tmp[16..31]
            short p = (short) (off + (short) (i << 4));
            for (short j = 0; j < 16; j++) {
                tmp[(short) (32 + j)] = (byte) (buf[(short) (p + j)] ^ tmp[(short) (16 + j)]);
            }
            if (enc) {
                aesEnc.doFinal(tmp, (short) 32, (short) 16, tmp, (short) 48);
            } else {
                aesDec.doFinal(tmp, (short) 32, (short) 16, tmp, (short) 48);
            }
            for (short j = 0; j < 16; j++) {
                buf[(short) (p + j)] = (byte) (tmp[(short) (48 + j)] ^ tmp[(short) (16 + j)]);
            }
        }
        wipeTmp();
    }

    // ======================================================================
    // Card info (public)
    // ======================================================================
    private void getCardInfo(APDU apdu) {
        byte[] b = apdu.getBuffer();
        b[0] = state;
        b[1] = pin.getTriesRemaining();
        b[2] = pin.isValidated() ? (byte) 1 : (byte) 0;
        b[3] = flags[F_ADMIN];
        b[4] = dataFlags;
        Util.arrayCopyNonAtomic(cardId, (short) 0, b, (short) 5, (short) 8);
        Util.arrayCopyNonAtomic(CARD_SERIAL, (short) 0, b, (short) 13, (short) 12);
        apdu.setOutgoingAndSend((short) 0, (short) 25);
    }

    // ======================================================================
    // Issuing: INIT_CARD, SET_ADMIN_KEY, SET_LIMITS, FINALIZE
    // ======================================================================

    /** Blank card only. Data = initial PIN (4..8). Generates all secrets and the RSA key pair. */
    private void initCard(APDU apdu) {
        if (state != ST_BLANK) {
            ISOException.throwIt(SW_BAD_STATE);
        }
        short lc = receive(apdu);
        if (lc < PIN_MIN_LEN || lc > PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        byte[] b = apdu.getBuffer();
        short p = ISO7816.OFFSET_CDATA;

        rnd.generateData(cardId, (short) 0, (short) 8);
        rnd.generateData(salt, (short) 0, (short) 16);
        rnd.generateData(recKey, (short) 0, (short) 16);
        rnd.generateData(dek, (short) 0, (short) 16);

        deriveKek(salt, (short) 0, b, p, lc, tmp, (short) 0);
        aesBlock(tmp, (short) 0, true, dek, (short) 0, wrapPin, (short) 0);
        aesBlock(recKey, (short) 0, true, dek, (short) 0, wrapRec, (short) 0);
        wipeTmp();

        cardKeys.genKeyPair();

        pin.update(b, p, (byte) lc);
        pin.check(b, p, (byte) lc);          // session is authenticated for personalization
        flags[F_DEK] = 1;
        Util.arrayFillNonAtomic(b, p, lc, (byte) 0);

        dataFlags = 0;
        photoLen = 0;
        Util.arrayFillNonAtomic(balance, (short) 0, (short) 4, (byte) 0);
        txCounter = 0;
        logHead = 0;
        logCount = 0;
        state = ST_PERSONALIZING;
    }

    /** P1=0: modulus (128 bytes). P1=1: public exponent (1..4 bytes). Personalizing only. */
    private void setAdminKey(APDU apdu) {
        if (state != ST_PERSONALIZING) {
            ISOException.throwIt(SW_BAD_STATE);
        }
        byte[] b = apdu.getBuffer();
        byte p1 = b[ISO7816.OFFSET_P1];
        short lc = receive(apdu);
        if (p1 == 0) {
            if (lc != RSA_LEN) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            adminPub.setModulus(b, ISO7816.OFFSET_CDATA, lc);
            dataFlags = (byte) (dataFlags | DF_ADMIN_MOD);
        } else if (p1 == 1) {
            if (lc < 1 || lc > 4) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            adminPub.setExponent(b, ISO7816.OFFSET_CDATA, lc);
            dataFlags = (byte) (dataFlags | DF_ADMIN_EXP);
        } else {
            ISOException.throwIt(SW_BAD_P1P2);
        }
    }

    /** Data = maxBalance(4) || maxPerTx(4). Personalizing or admin. */
    private void setLimits(APDU apdu) {
        byte[] b = apdu.getBuffer();
        short lc = receive(apdu);
        if (state != ST_PERSONALIZING && flags[F_ADMIN] == 0) {
            ISOException.throwIt(SW_SECURITY);
        }
        if (lc != 8) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short p = ISO7816.OFFSET_CDATA;
        if (isZero4(b, p) || isZero4(b, (short) (p + 4))
                || cmp4(b, (short) (p + 4), b, p) > 0) {
            ISOException.throwIt(SW_WRONG_DATA);
        }
        JCSystem.beginTransaction();
        Util.arrayCopy(b, p, maxBalance, (short) 0, (short) 4);
        Util.arrayCopy(b, (short) (p + 4), maxTx, (short) 0, (short) 4);
        JCSystem.commitTransaction();
    }

    /** Data = bitmask(2) || max sensitivity(1). Personalizing or admin. */
    private void setAccess(APDU apdu) {
        byte[] b = apdu.getBuffer();
        short lc = receive(apdu);
        if (state != ST_PERSONALIZING && flags[F_ADMIN] == 0) {
            ISOException.throwIt(SW_SECURITY);
        }
        if (lc != 3) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (b[(short) (ISO7816.OFFSET_CDATA + 2)] < 0 || b[(short) (ISO7816.OFFSET_CDATA + 2)] > 2) {
            ISOException.throwIt(SW_WRONG_DATA);
        }
        Util.arrayCopy(b, ISO7816.OFFSET_CDATA, accessCtl, (short) 0, (short) 3);
    }

    /** Locks personalization. Requires profile and admin key. */
    private void finalizeCard(APDU apdu) {
        if (state != ST_PERSONALIZING) {
            ISOException.throwIt(SW_BAD_STATE);
        }
        if ((dataFlags & DF_PROFILE) == 0 || !adminKeyReady()) {
            ISOException.throwIt(SW_BAD_STATE);
        }
        state = ST_ISSUED;
        clearSession();
    }

    // ======================================================================
    // PIN
    // ======================================================================
    private void verifyPin(APDU apdu) {
        needIssuedOrPersonalizing();
        short lc = receive(apdu);
        if (lc < PIN_MIN_LEN || lc > PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (pin.getTriesRemaining() == 0) {
            ISOException.throwIt(SW_PIN_BLOCKED);
        }
        byte[] b = apdu.getBuffer();
        short p = ISO7816.OFFSET_CDATA;
        if (!pin.check(b, p, (byte) lc)) {
            Util.arrayFillNonAtomic(b, p, lc, (byte) 0);
            flags[F_DEK] = 0;
            Util.arrayFillNonAtomic(dek, (short) 0, (short) 16, (byte) 0);
            ISOException.throwIt((short) (SW_PIN_FAILED_BASE | pin.getTriesRemaining()));
        }
        deriveKek(salt, (short) 0, b, p, lc, tmp, (short) 0);
        aesBlock(tmp, (short) 0, false, wrapPin, (short) 0, dek, (short) 0);
        wipeTmp();
        flags[F_DEK] = 1;
        Util.arrayFillNonAtomic(b, p, lc, (byte) 0);
    }

    private void needIssuedOrPersonalizing() {
        if (state == ST_BLANK) {
            ISOException.throwIt(SW_BAD_STATE);
        }
    }

    /**
     * New salt + re-wrapped DEK, then PIN update. DEK must already be loaded.
     * If power is lost between the two steps, the admin can restore with UNBLOCK_PIN.
     */
    private void setNewPin(byte[] b, short p, short len, boolean keepValidated) {
        rnd.generateData(tmp, (short) 0, (short) 16);                    // new salt
        deriveKek(tmp, (short) 0, b, p, len, tmp, (short) 16);           // KEK = tmp[16..31]
        aesBlock(tmp, (short) 16, true, dek, (short) 0, tmp, (short) 40); // wrapped = tmp[40..55]

        JCSystem.beginTransaction();
        Util.arrayCopy(tmp, (short) 0, salt, (short) 0, (short) 16);
        Util.arrayCopy(tmp, (short) 40, wrapPin, (short) 0, (short) 16);
        JCSystem.commitTransaction();

        pin.update(b, p, (byte) len);          // also resets the try counter
        if (keepValidated) {
            pin.check(b, p, (byte) len);
        }
        wipeTmp();
        Util.arrayFillNonAtomic(b, p, len, (byte) 0);
    }

    /** Data = new PIN (4..8). Requires a verified PIN. Cost: re-wrap 16 bytes only. */
    private void changePin(APDU apdu) {
        needIssued();
        short lc = receive(apdu);
        requirePin();
        if (lc < PIN_MIN_LEN || lc > PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        setNewPin(apdu.getBuffer(), ISO7816.OFFSET_CDATA, lc, true);
    }

    /** Data = new PIN (4..8). Requires ADMIN_AUTH. Resets the try counter. */
    private void unblockPin(APDU apdu) {
        needIssued();
        short lc = receive(apdu);
        if (flags[F_ADMIN] == 0 || flags[F_DEK] == 0) {
            ISOException.throwIt(SW_SECURITY);
        }
        if (lc < PIN_MIN_LEN || lc > PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        setNewPin(apdu.getBuffer(), ISO7816.OFFSET_CDATA, lc, false);
    }

    // ======================================================================
    // Admin authentication (RSA challenge-response)
    // ======================================================================
    private void getChallenge(APDU apdu) {
        needIssued();
        byte[] b = apdu.getBuffer();
        rnd.generateData(chal, (short) 0, (short) 16);
        flags[F_CHAL] = 1;
        Util.arrayCopyNonAtomic(chal, (short) 0, b, (short) 0, (short) 16);
        apdu.setOutgoingAndSend((short) 0, (short) 16);
    }

    /** Data = RSA signature (128) over 'M' || cardId || challenge. One attempt per challenge. */
    private void adminAuth(APDU apdu) {
        needIssued();
        short lc = receive(apdu);
        if (flags[F_CHAL] == 0) {
            ISOException.throwIt(SW_BAD_STATE);
        }
        flags[F_CHAL] = 0;
        if (lc != RSA_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        byte[] b = apdu.getBuffer();
        msg[0] = MSG_ADMIN_AUTH;
        Util.arrayCopyNonAtomic(cardId, (short) 0, msg, (short) 1, (short) 8);
        Util.arrayCopyNonAtomic(chal, (short) 0, msg, (short) 9, (short) 16);
        Util.arrayFillNonAtomic(chal, (short) 0, (short) 16, (byte) 0);

        sigRsa.init(adminPub, Signature.MODE_VERIFY);
        if (!sigRsa.verify(msg, (short) 0, (short) 25, b, ISO7816.OFFSET_CDATA, RSA_LEN)) {
            ISOException.throwIt(SW_BAD_SIG);
        }
        // admin session: unwrap DEK with the recovery key
        aesBlock(recKey, (short) 0, false, wrapRec, (short) 0, dek, (short) 0);
        flags[F_DEK] = 1;
        flags[F_ADMIN] = 1;
    }

    // ======================================================================
    // Identity, face, photo
    // ======================================================================

    /** Output: id(8) name(32) dob(8) dept(16) position(16) mask(2) sens(1) = 83 bytes. */
    private void getIdentity(APDU apdu) {
        needIssuedOrPersonalizing();
        requirePin();
        if ((dataFlags & DF_PROFILE) == 0) {
            ISOException.throwIt(SW_NOT_FOUND);
        }
        byte[] b = apdu.getBuffer();
        Util.arrayCopyNonAtomic(profileCt, (short) 0, b, (short) 0, LEN_PROFILE);
        xex(b, (short) 0, LEN_PROFILE, REG_PROFILE, (short) 0, false);
        Util.arrayCopyNonAtomic(accessCtl, (short) 0, b, LEN_PROFILE, (short) 3);
        apdu.setOutgoingAndSend((short) 0, (short) 83);
    }

    /**
     * P1 = field (0 = all 80 bytes, 1 id, 2 name, 3 dob, 4 dept, 5 position).
     * Data length must equal the field length (pad with zeros / spaces on the host).
     * Employee (PIN) may change name and dob only; the rest needs admin or personalization.
     */
    private void updateIdentity(APDU apdu) {
        needIssuedOrPersonalizing();
        byte[] b = apdu.getBuffer();
        byte f = b[ISO7816.OFFSET_P1];
        short lc = receive(apdu);

        short off = 0;
        short len = 0;
        boolean privileged = true;
        switch (f) {
            case FLD_ALL:  off = 0;        len = LEN_PROFILE; break;
            case FLD_ID:   off = OFF_ID;   len = LEN_ID;      break;
            case FLD_NAME: off = OFF_NAME; len = LEN_NAME;    privileged = false; break;
            case FLD_DOB:  off = OFF_DOB;  len = LEN_DOB;     privileged = false; break;
            case FLD_DEPT: off = OFF_DEPT; len = LEN_DEPT;    break;
            case FLD_POS:  off = OFF_POS;  len = LEN_POS;     break;
            default:
                ISOException.throwIt(SW_BAD_P1P2);
        }
        if (lc != len) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!mayWrite(privileged)) {
            ISOException.throwIt(SW_SECURITY);
        }

        if ((dataFlags & DF_PROFILE) != 0) {
            Util.arrayCopyNonAtomic(profileCt, (short) 0, work, (short) 0, LEN_PROFILE);
            xex(work, (short) 0, LEN_PROFILE, REG_PROFILE, (short) 0, false);
        } else {
            Util.arrayFillNonAtomic(work, (short) 0, LEN_PROFILE, (byte) 0);
        }
        Util.arrayCopyNonAtomic(b, ISO7816.OFFSET_CDATA, work, off, len);
        xex(work, (short) 0, LEN_PROFILE, REG_PROFILE, (short) 0, true);

        JCSystem.beginTransaction();
        Util.arrayCopy(work, (short) 0, profileCt, (short) 0, LEN_PROFILE);
        dataFlags = (byte) (dataFlags | DF_PROFILE);
        JCSystem.commitTransaction();

        Util.arrayFillNonAtomic(work, (short) 0, LEN_PROFILE, (byte) 0);
    }

    /** Requires PIN. Output: 128-byte int8 embedding. */
    private void getFace(APDU apdu) {
        needIssuedOrPersonalizing();
        requirePin();
        if ((dataFlags & DF_FACE) == 0) {
            ISOException.throwIt(SW_NOT_FOUND);
        }
        byte[] b = apdu.getBuffer();
        Util.arrayCopyNonAtomic(faceCt, (short) 0, b, (short) 0, LEN_FACE);
        xex(b, (short) 0, LEN_FACE, REG_FACE, (short) 0, false);
        apdu.setOutgoingAndSend((short) 0, LEN_FACE);
    }

    /** Data = 128 bytes. Admin or personalization only. */
    private void setFace(APDU apdu) {
        needIssuedOrPersonalizing();
        byte[] b = apdu.getBuffer();
        short lc = receive(apdu);
        if (lc != LEN_FACE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!mayWrite(true)) {
            ISOException.throwIt(SW_SECURITY);
        }
        xex(b, ISO7816.OFFSET_CDATA, LEN_FACE, REG_FACE, (short) 0, true);
        JCSystem.beginTransaction();
        Util.arrayCopy(b, ISO7816.OFFSET_CDATA, faceCt, (short) 0, LEN_FACE);
        dataFlags = (byte) (dataFlags | DF_FACE);
        JCSystem.commitTransaction();
        Util.arrayFillNonAtomic(b, ISO7816.OFFSET_CDATA, LEN_FACE, (byte) 0);
    }

    /** Requires PIN. Output: photo length (2 bytes). */
    private void getPhotoLen(APDU apdu) {
        needIssuedOrPersonalizing();
        requirePin();
        byte[] b = apdu.getBuffer();
        Util.setShort(b, (short) 0, photoLen);
        apdu.setOutgoingAndSend((short) 0, (short) 2);
    }

    /** Data = length (2 bytes, <= PHOTO_MAX). Admin or personalization only. */
    private void setPhotoLen(APDU apdu) {
        needIssuedOrPersonalizing();
        byte[] b = apdu.getBuffer();
        short lc = receive(apdu);
        if (lc != 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!mayWrite(true)) {
            ISOException.throwIt(SW_SECURITY);
        }
        short n = Util.getShort(b, ISO7816.OFFSET_CDATA);
        if (n < 0 || n > PHOTO_MAX) {
            ISOException.throwIt(SW_NO_SPACE);
        }
        photoLen = n;
    }

    /**
     * P1P2 = byte offset (multiple of 16). Data = up to 240 bytes of photo.
     * Admin or personalization only. The last chunk is zero-padded to 16 bytes.
     */
    private void setPhoto(APDU apdu) {
        needIssuedOrPersonalizing();
        byte[] b = apdu.getBuffer();
        short lc = receive(apdu);
        if (!mayWrite(true)) {
            ISOException.throwIt(SW_SECURITY);
        }
        short off = Util.getShort(b, ISO7816.OFFSET_P1);
        if (lc < 1 || lc > CHUNK_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (off < 0 || (off & 0x0F) != 0) {
            ISOException.throwIt(SW_BAD_P1P2);
        }
        short padded = (short) ((lc + 15) & 0xFFF0);
        if ((short) (off + padded) > PHOTO_MAX || (short) (off + padded) < 0) {
            ISOException.throwIt(SW_NO_SPACE);
        }
        short p = ISO7816.OFFSET_CDATA;
        if (padded > lc) {
            Util.arrayFillNonAtomic(b, (short) (p + lc), (short) (padded - lc), (byte) 0);
        }
        xex(b, p, padded, REG_PHOTO, (short) (off >> 4), true);
        Util.arrayCopy(b, p, photoCt, off, padded);
        Util.arrayFillNonAtomic(b, p, padded, (byte) 0);
    }

    /** Requires PIN. P1P2 = offset (multiple of 16). Output: up to 240 bytes. */
    private void getPhoto(APDU apdu) {
        needIssuedOrPersonalizing();
        requirePin();
        byte[] b = apdu.getBuffer();
        if (photoLen <= 0) {
            ISOException.throwIt(SW_NOT_FOUND);
        }
        short off = Util.getShort(b, ISO7816.OFFSET_P1);
        if (off < 0 || (off & 0x0F) != 0 || off >= photoLen) {
            ISOException.throwIt(SW_BAD_P1P2);
        }
        short n = (short) (photoLen - off);
        if (n > CHUNK_MAX) {
            n = CHUNK_MAX;
        }
        short padded = (short) ((n + 15) & 0xFFF0);
        Util.arrayCopyNonAtomic(photoCt, off, b, (short) 0, padded);
        xex(b, (short) 0, padded, REG_PHOTO, (short) (off >> 4), false);
        apdu.setOutgoingAndSend((short) 0, n);
    }

    // ======================================================================
    // Card authentication (RSA) and access control
    // ======================================================================

    /** Data = 16-byte random challenge. Output: RSA signature (128) over 'A' || cardId || challenge. */
    private void cardAuth(APDU apdu) {
        needIssued();
        byte[] b = apdu.getBuffer();
        short lc = receive(apdu);
        if (lc != 16) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        msg[0] = MSG_CARD_AUTH;
        Util.arrayCopyNonAtomic(cardId, (short) 0, msg, (short) 1, (short) 8);
        Util.arrayCopyNonAtomic(b, ISO7816.OFFSET_CDATA, msg, (short) 9, (short) 16);
        sigRsa.init(cardKeys.getPrivate(), Signature.MODE_SIGN);
        short n = sigRsa.sign(msg, (short) 0, (short) 25, b, (short) 0);
        apdu.setOutgoingAndSend((short) 0, n);
    }

    /** P1 = 0 modulus (128), P1 = 1 exponent. */
    private void getPubKey(APDU apdu) {
        needIssuedOrPersonalizing();
        byte[] b = apdu.getBuffer();
        RSAPublicKey pk = (RSAPublicKey) cardKeys.getPublic();
        short n = 0;
        if (b[ISO7816.OFFSET_P1] == 0) {
            n = pk.getModulus(b, (short) 0);
        } else if (b[ISO7816.OFFSET_P1] == 1) {
            n = pk.getExponent(b, (short) 0);
        } else {
            ISOException.throwIt(SW_BAD_P1P2);
        }
        apdu.setOutgoingAndSend((short) 0, n);
    }

    /**
     * P1 = zone bit (0..15), P2 = required sensitivity (0 normal, 1 sensitive, 2 very sensitive).
     * 9000 = permission granted, 6F20 = denied, 6982 = permission OK but PIN needed (sensitive zone).
     * For sensitive zones the terminal then calls GET_FACE and matches the face itself.
     */
    private void checkAccess(APDU apdu) {
        needIssued();
        byte[] b = apdu.getBuffer();
        byte zone = b[ISO7816.OFFSET_P1];
        byte need = b[ISO7816.OFFSET_P2];
        if (zone < 0 || zone > 15 || need < 0 || need > 2) {
            ISOException.throwIt(SW_BAD_P1P2);
        }
        short mask = Util.makeShort(accessCtl[0], accessCtl[1]);
        boolean hasBit = (short) ((mask >> zone) & 1) != 0;
        if (!hasBit || accessCtl[2] < need) {
            ISOException.throwIt(SW_ACCESS_DENIED);
        }
        if (need >= 1) {
            requirePin();
        }
    }

    // ======================================================================
    // Wallet
    // ======================================================================

    /** Requires PIN. Output: balance(4) counter(2) logCount(1) maxBalance(4) maxTx(4) = 15. */
    private void getBalance(APDU apdu) {
        needIssued();
        requirePin();
        byte[] b = apdu.getBuffer();
        Util.arrayCopyNonAtomic(balance, (short) 0, b, (short) 0, (short) 4);
        Util.setShort(b, (short) 4, txCounter);
        b[6] = logCount;
        Util.arrayCopyNonAtomic(maxBalance, (short) 0, b, (short) 7, (short) 4);
        Util.arrayCopyNonAtomic(maxTx, (short) 0, b, (short) 11, (short) 4);
        apdu.setOutgoingAndSend((short) 0, (short) 15);
    }

    /**
     * Requires PIN. P1 = 0 is the newest entry. Output: 16-byte record
     * counter(2) type(1) amount(4) balanceAfter(4) time(4) termId(1).
     */
    private void getTxLog(APDU apdu) {
        needIssued();
        requirePin();
        byte[] b = apdu.getBuffer();
        short idx = (short) (b[ISO7816.OFFSET_P1] & 0xFF);
        if (idx >= logCount) {
            ISOException.throwIt(SW_BAD_P1P2);
        }
        short slot = (short) (logHead - 1 - idx);
        if (slot < 0) {
            slot = (short) (slot + LOG_ENTRIES);
        }
        Util.arrayCopyNonAtomic(txLog, (short) (slot * LOG_REC), b, (short) 0, LOG_REC);
        apdu.setOutgoingAndSend((short) 0, LOG_REC);
    }

    /**
     * Requires PIN. Data = amount(4) time(4) adminSignature(128).
     * Admin signs 'T' || cardId || txCounter(2) || amount(4) || time(4), so each signature
     * is bound to one card and one counter value and cannot be replayed.
     * Output: newBalance(4) counter(2) cardReceiptSignature(128).
     */
    private void topup(APDU apdu) {
        needIssued();
        byte[] b = apdu.getBuffer();
        short lc = receive(apdu);
        requirePin();
        if (lc != (short) (8 + RSA_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!adminKeyReady()) {
            ISOException.throwIt(SW_BAD_STATE);
        }
        short p = ISO7816.OFFSET_CDATA;
        if (isZero4(b, p)) {
            ISOException.throwIt(SW_WRONG_DATA);
        }
        msg[0] = MSG_TOPUP;
        Util.arrayCopyNonAtomic(cardId, (short) 0, msg, (short) 1, (short) 8);
        Util.setShort(msg, (short) 9, txCounter);
        Util.arrayCopyNonAtomic(b, p, msg, (short) 11, (short) 8);   // amount || time
        sigRsa.init(adminPub, Signature.MODE_VERIFY);
        if (!sigRsa.verify(msg, (short) 0, (short) 19, b, (short) (p + 8), RSA_LEN)) {
            ISOException.throwIt(SW_BAD_SIG);
        }
        short n = applyTx(b, TX_TOPUP, p, (short) -1, (short) (p + 4), (short) -1);
        apdu.setOutgoingAndSend((short) 0, n);
    }

    /**
     * Requires PIN. Data = amount(4) nonce(8) time(4) termId(2).
     * Output: newBalance(4) counter(2) receiptSignature(128). The terminal verifies the
     * signature with the card public key over
     * 'R' || cardId || nonce || counter || type || amount || newBalance || time || termId.
     */
    private void debit(APDU apdu) {
        needIssued();
        byte[] b = apdu.getBuffer();
        short lc = receive(apdu);
        requirePin();
        if (lc != 18) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short p = ISO7816.OFFSET_CDATA;
        if (isZero4(b, p)) {
            ISOException.throwIt(SW_WRONG_DATA);
        }
        short n = applyTx(b, TX_DEBIT, p, (short) (p + 4), (short) (p + 12), (short) (p + 16));
        apdu.setOutgoingAndSend((short) 0, n);
    }

    /**
     * Shared transaction logic. Everything is computed and signed in RAM first, then
     * balance + counter + log are committed together. A failure before the commit leaves
     * the card unchanged. If power fails after the commit but before the response is
     * delivered, the host reads GET_BALANCE (counter) to reconcile.
     * Offsets nOff / termOff may be -1 (field absent, treated as zero).
     */
    private short applyTx(byte[] b, byte type, short aOff, short nOff, short tOff, short termOff) {
        // new balance -> tmp[0..3]
        if (type == TX_DEBIT) {
            if (cmp4(b, aOff, maxTx, (short) 0) > 0) {
                ISOException.throwIt(SW_LIMIT);
            }
            if (cmp4(balance, (short) 0, b, aOff) < 0) {
                ISOException.throwIt(SW_INSUFFICIENT);
            }
            sub4(balance, (short) 0, b, aOff, tmp, (short) 0);
        } else {
            if (add4(balance, (short) 0, b, aOff, tmp, (short) 0)
                    || cmp4(tmp, (short) 0, maxBalance, (short) 0) > 0) {
                ISOException.throwIt(SW_LIMIT);
            }
        }
        if (txCounter == (short) 0xFFFF) {
            ISOException.throwIt(SW_COUNTER_FULL);
        }
        short nc = (short) (txCounter + 1);

        // receipt message (34 bytes)
        msg[0] = MSG_RECEIPT;
        Util.arrayCopyNonAtomic(cardId, (short) 0, msg, (short) 1, (short) 8);
        if (nOff >= 0) {
            Util.arrayCopyNonAtomic(b, nOff, msg, (short) 9, (short) 8);
        } else {
            Util.arrayFillNonAtomic(msg, (short) 9, (short) 8, (byte) 0);
        }
        Util.setShort(msg, (short) 17, nc);
        msg[19] = type;
        Util.arrayCopyNonAtomic(b, aOff, msg, (short) 20, (short) 4);
        Util.arrayCopyNonAtomic(tmp, (short) 0, msg, (short) 24, (short) 4);
        Util.arrayCopyNonAtomic(b, tOff, msg, (short) 28, (short) 4);
        if (termOff >= 0) {
            Util.arrayCopyNonAtomic(b, termOff, msg, (short) 32, (short) 2);
        } else {
            msg[32] = 0;
            msg[33] = 0;
        }

        // log record -> tmp[4..19]
        Util.setShort(tmp, (short) 4, nc);
        tmp[6] = type;
        Util.arrayCopyNonAtomic(b, aOff, tmp, (short) 7, (short) 4);
        Util.arrayCopyNonAtomic(tmp, (short) 0, tmp, (short) 11, (short) 4);
        Util.arrayCopyNonAtomic(b, tOff, tmp, (short) 15, (short) 4);
        tmp[19] = msg[33];

        // sign receipt straight into the response area (b[6..133])
        sigRsa.init(cardKeys.getPrivate(), Signature.MODE_SIGN);
        short sl = sigRsa.sign(msg, (short) 0, (short) 34, b, (short) 6);
        Util.arrayCopyNonAtomic(tmp, (short) 0, b, (short) 0, (short) 4);
        Util.setShort(b, (short) 4, nc);

        short slot = (short) (logHead * LOG_REC);
        short nh = (short) (logHead + 1);
        if (nh == LOG_ENTRIES) {
            nh = 0;
        }
        JCSystem.beginTransaction();
        Util.arrayCopy(tmp, (short) 0, balance, (short) 0, (short) 4);
        txCounter = nc;
        Util.arrayCopy(tmp, (short) 4, txLog, slot, LOG_REC);
        logHead = (byte) nh;
        if (logCount < LOG_ENTRIES) {
            logCount = (byte) (logCount + 1);
        }
        JCSystem.commitTransaction();

        wipeTmp();
        return (short) (6 + sl);
    }
}
