package com.idencard.desktop;

import com.idencard.desktop.card.AdminKeyManager;
import com.idencard.desktop.card.ApduConstants;
import com.idencard.desktop.card.CardException;
import com.idencard.desktop.card.CardService;
import com.idencard.desktop.card.JcideCardTransport;
import com.licel.jcardsim.io.JavaxSmartCardInterface;
import javacard.framework.AID;
import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.RSAPublicKey;
import javacard.security.Signature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CardServiceJcideTest {

    /**
     * In-process jCardSim applet implementing the unified IdenCardApplet APDU contract.
     */
    public static class TestFullIdenCardApplet extends Applet {
        private static final byte[] SERIAL = { 'I','C','-','2','0','2','6','-','0','0','0','1' };
        private final OwnerPIN pin = new OwnerPIN((byte) 3, (byte) 8);
        private byte state = 0; // 0=BLANK, 1=PERSONALIZING, 2=ISSUED
        private byte dataFlags = 0;
        private boolean adminAuth = false;
        private final byte[] cardId = { 1, 2, 3, 4, 5, 6, 7, 8 };
        private final byte[] profile = new byte[ApduConstants.LEN_PROFILE];
        private final byte[] accessCtl = new byte[3];
        private final byte[] face = new byte[128];
        private final byte[] photo = new byte[1024];
        private short photoLen = 0;
        private final byte[] chal = new byte[16];
        private int balance = 0;
        private int maxBal = 10_000_000;
        private int maxTx = 500_000;
        private short txCounter = 0;
        private final byte[] lastLog = new byte[16];
        private byte logCount = 0;
        private final KeyPair cardKeys = new KeyPair(KeyPair.ALG_RSA, KeyBuilder.LENGTH_RSA_1024);
        private final RSAPublicKey adminPub = (RSAPublicKey) KeyBuilder.buildKey(
                KeyBuilder.TYPE_RSA_PUBLIC, KeyBuilder.LENGTH_RSA_1024, false);
        private final Signature rsa = Signature.getInstance(Signature.ALG_RSA_SHA_PKCS1, false);
        private final byte[] msg = new byte[40];

        protected TestFullIdenCardApplet() {
            register();
        }

        public static void install(byte[] bArray, short bOffset, byte bLength) {
            new TestFullIdenCardApplet();
        }

        @Override
        public void process(APDU apdu) {
            if (selectingApplet()) return;
            byte[] b = apdu.getBuffer();
            if (b[ISO7816.OFFSET_CLA] != (byte) 0x80) ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
            byte ins = b[ISO7816.OFFSET_INS];
            switch (ins) {
                case 0x10 -> { // GET_CARD_INFO (25B)
                    b[0] = state;
                    b[1] = pin.getTriesRemaining();
                    b[2] = (byte) (pin.isValidated() ? 1 : 0);
                    b[3] = (byte) (adminAuth ? 1 : 0);
                    b[4] = dataFlags;
                    Util.arrayCopyNonAtomic(cardId, (short) 0, b, (short) 5, (short) 8);
                    Util.arrayCopyNonAtomic(SERIAL, (short) 0, b, (short) 13, (short) 12);
                    apdu.setOutgoingAndSend((short) 0, (short) 25);
                }
                case 0x50 -> { // INIT_CARD
                    short lc = apdu.setIncomingAndReceive();
                    cardKeys.genKeyPair();
                    pin.update(b, ISO7816.OFFSET_CDATA, (byte) lc);
                    pin.check(b, ISO7816.OFFSET_CDATA, (byte) lc);
                    state = 1;
                }
                case 0x52 -> { // SET_ADMIN_KEY
                    byte p1 = b[ISO7816.OFFSET_P1];
                    short lc = apdu.setIncomingAndReceive();
                    if (p1 == 0) adminPub.setModulus(b, ISO7816.OFFSET_CDATA, lc);
                    else adminPub.setExponent(b, ISO7816.OFFSET_CDATA, lc);
                }
                case 0x56 -> { // SET_LIMITS
                    apdu.setIncomingAndReceive();
                }
                case 0x38 -> { // UPDATE_IDENTITY (80B)
                    short lc = apdu.setIncomingAndReceive();
                    Util.arrayCopyNonAtomic(b, ISO7816.OFFSET_CDATA, profile, (short) 0, lc);
                    dataFlags |= 1;
                }
                case 0x3A -> { // SET_ACCESS (3B)
                    apdu.setIncomingAndReceive();
                    Util.arrayCopyNonAtomic(b, ISO7816.OFFSET_CDATA, accessCtl, (short) 0, (short) 3);
                }
                case 0x36 -> { // SET_FACE (128B)
                    apdu.setIncomingAndReceive();
                    Util.arrayCopyNonAtomic(b, ISO7816.OFFSET_CDATA, face, (short) 0, (short) 128);
                    dataFlags |= 2;
                }
                case 0x39 -> { // SET_PHOTO_LEN
                    apdu.setIncomingAndReceive();
                    photoLen = Util.getShort(b, ISO7816.OFFSET_CDATA);
                }
                case 0x37 -> { // SET_PHOTO
                    short lc = apdu.setIncomingAndReceive();
                    short off = Util.getShort(b, ISO7816.OFFSET_P1);
                    Util.arrayCopyNonAtomic(b, ISO7816.OFFSET_CDATA, photo, off, lc);
                }
                case 0x5E -> { // FINALIZE
                    state = 2;
                    pin.reset();
                }
                case 0x20 -> { // VERIFY_PIN
                    short lc = apdu.setIncomingAndReceive();
                    if (!pin.check(b, ISO7816.OFFSET_CDATA, (byte) lc)) {
                        ISOException.throwIt((short) (0x63C0 | pin.getTriesRemaining()));
                    }
                }
                case 0x22 -> { // CHANGE_PIN
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    short lc = apdu.setIncomingAndReceive();
                    pin.update(b, ISO7816.OFFSET_CDATA, (byte) lc);
                    pin.check(b, ISO7816.OFFSET_CDATA, (byte) lc);
                }
                case 0x2A -> { // GET_CHALLENGE
                    Util.arrayCopyNonAtomic(chal, (short) 0, b, (short) 0, (short) 16);
                    apdu.setOutgoingAndSend((short) 0, (short) 16);
                }
                case 0x2C -> { // ADMIN_AUTH
                    short lc = apdu.setIncomingAndReceive();
                    msg[0] = (byte) 'M';
                    Util.arrayCopyNonAtomic(cardId, (short) 0, msg, (short) 1, (short) 8);
                    Util.arrayCopyNonAtomic(chal, (short) 0, msg, (short) 9, (short) 16);
                    rsa.init(adminPub, Signature.MODE_VERIFY);
                    if (!rsa.verify(msg, (short) 0, (short) 25, b, ISO7816.OFFSET_CDATA, lc)) {
                        ISOException.throwIt((short) 0x6F12);
                    }
                    adminAuth = true;
                }
                case 0x24 -> { // UNBLOCK_PIN
                    if (!adminAuth) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    short lc = apdu.setIncomingAndReceive();
                    pin.update(b, ISO7816.OFFSET_CDATA, (byte) lc);
                }
                case 0x30 -> { // GET_IDENTITY
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    short pLen = (short) ApduConstants.LEN_PROFILE;
                    Util.arrayCopyNonAtomic(profile, (short) 0, b, (short) 0, pLen);
                    Util.arrayCopyNonAtomic(accessCtl, (short) 0, b, pLen, (short) 3);
                    apdu.setOutgoingAndSend((short) 0, (short) (pLen + 3));
                }
                case 0x32 -> { // GET_FACE (128B)
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    Util.arrayCopyNonAtomic(face, (short) 0, b, (short) 0, (short) 128);
                    apdu.setOutgoingAndSend((short) 0, (short) 128);
                }
                case 0x35 -> { // GET_PHOTO_LEN
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    Util.setShort(b, (short) 0, photoLen);
                    apdu.setOutgoingAndSend((short) 0, (short) 2);
                }
                case 0x34 -> { // GET_PHOTO
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    short off = Util.getShort(b, ISO7816.OFFSET_P1);
                    short n = (short) Math.min(240, photoLen - off);
                    Util.arrayCopyNonAtomic(photo, off, b, (short) 0, n);
                    apdu.setOutgoingAndSend((short) 0, n);
                }
                case 0x44 -> { // GET_PUBKEY
                    RSAPublicKey pk = (RSAPublicKey) cardKeys.getPublic();
                    short n = b[ISO7816.OFFSET_P1] == 0 ? pk.getModulus(b, (short) 0) : pk.getExponent(b, (short) 0);
                    apdu.setOutgoingAndSend((short) 0, n);
                }
                case 0x42 -> { // CARD_AUTH
                    apdu.setIncomingAndReceive();
                    msg[0] = (byte) 'A';
                    Util.arrayCopyNonAtomic(cardId, (short) 0, msg, (short) 1, (short) 8);
                    Util.arrayCopyNonAtomic(b, ISO7816.OFFSET_CDATA, msg, (short) 9, (short) 16);
                    rsa.init(cardKeys.getPrivate(), Signature.MODE_SIGN);
                    short sl = rsa.sign(msg, (short) 0, (short) 25, b, (short) 0);
                    apdu.setOutgoingAndSend((short) 0, sl);
                }
                case 0x60 -> { // CHECK_ACCESS
                    byte zone = b[ISO7816.OFFSET_P1];
                    byte need = b[ISO7816.OFFSET_P2];
                    short mask = Util.makeShort(accessCtl[0], accessCtl[1]);
                    if (((mask >> zone) & 1) == 0 || accessCtl[2] < need) ISOException.throwIt((short) 0x6F20);
                    if (need >= 1 && !pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                }
                case 0x70 -> { // GET_BALANCE (15B)
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    setInt(b, 0, balance);
                    Util.setShort(b, (short) 4, txCounter);
                    b[6] = logCount;
                    setInt(b, 7, maxBal);
                    setInt(b, 11, maxTx);
                    apdu.setOutgoingAndSend((short) 0, (short) 15);
                }
                case 0x72 -> { // TOPUP
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    apdu.setIncomingAndReceive();
                    int amt = getInt(b, ISO7816.OFFSET_CDATA);
                    int time = getInt(b, ISO7816.OFFSET_CDATA + 4);
                    msg[0] = (byte) 'T';
                    Util.arrayCopyNonAtomic(cardId, (short) 0, msg, (short) 1, (short) 8);
                    Util.setShort(msg, (short) 9, txCounter);
                    Util.arrayCopyNonAtomic(b, ISO7816.OFFSET_CDATA, msg, (short) 11, (short) 8);
                    rsa.init(adminPub, Signature.MODE_VERIFY);
                    if (!rsa.verify(msg, (short) 0, (short) 19, b, (short) (ISO7816.OFFSET_CDATA + 8), (short) 128)) {
                        ISOException.throwIt((short) 0x6F12);
                    }
                    balance += amt;
                    txCounter++;
                    short sl = signReceipt((byte) 1, amt, balance, time, (short) 0, new byte[8], b);
                    recordLog((byte) 1, amt, balance, time, (byte) 0);
                    apdu.setOutgoingAndSend((short) 0, (short) (6 + sl));
                }
                case 0x74 -> { // DEBIT
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    apdu.setIncomingAndReceive();
                    int amt = getInt(b, ISO7816.OFFSET_CDATA);
                    if (balance < amt) ISOException.throwIt((short) 0x6F10);
                    byte[] nonce = new byte[8];
                    Util.arrayCopyNonAtomic(b, (short) (ISO7816.OFFSET_CDATA + 4), nonce, (short) 0, (short) 8);
                    int time = getInt(b, ISO7816.OFFSET_CDATA + 12);
                    short term = Util.getShort(b, (short) (ISO7816.OFFSET_CDATA + 16));
                    balance -= amt;
                    txCounter++;
                    short sl = signReceipt((byte) 2, amt, balance, time, term, nonce, b);
                    recordLog((byte) 2, amt, balance, time, (byte) term);
                    apdu.setOutgoingAndSend((short) 0, (short) (6 + sl));
                }
                case 0x76 -> { // GET_TX_LOG
                    if (!pin.isValidated()) ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
                    Util.arrayCopyNonAtomic(lastLog, (short) 0, b, (short) 0, (short) 16);
                    apdu.setOutgoingAndSend((short) 0, (short) 16);
                }
                default -> ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
            }
        }

        private short signReceipt(byte type, int amt, int newBal, int time, short term, byte[] nonce, byte[] out) {
            msg[0] = (byte) 'R';
            Util.arrayCopyNonAtomic(cardId, (short) 0, msg, (short) 1, (short) 8);
            Util.arrayCopyNonAtomic(nonce, (short) 0, msg, (short) 9, (short) 8);
            Util.setShort(msg, (short) 17, txCounter);
            msg[19] = type;
            setInt(msg, 20, amt);
            setInt(msg, 24, newBal);
            setInt(msg, 28, time);
            Util.setShort(msg, (short) 32, term);
            rsa.init(cardKeys.getPrivate(), Signature.MODE_SIGN);
            short sl = rsa.sign(msg, (short) 0, (short) 34, out, (short) 6);
            setInt(out, 0, newBal);
            Util.setShort(out, (short) 4, txCounter);
            return sl;
        }

        private void recordLog(byte type, int amt, int balAfter, int time, byte termId) {
            Util.setShort(lastLog, (short) 0, txCounter);
            lastLog[2] = type;
            setInt(lastLog, 3, amt);
            setInt(lastLog, 7, balAfter);
            setInt(lastLog, 11, time);
            lastLog[15] = termId;
            logCount = 1;
        }

        private static void setInt(byte[] b, int o, int v) {
            b[o] = (byte) (v >> 24); b[o + 1] = (byte) (v >> 16);
            b[o + 2] = (byte) (v >> 8); b[o + 3] = (byte) v;
        }

        private static int getInt(byte[] b, int o) {
            return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16)
                    | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
        }
    }

    @Test
    void fullUnifiedAppletLifecycleOverTcpSocket(@TempDir Path tmp) throws Exception {
        JavaxSmartCardInterface sim = new JavaxSmartCardInterface();
        sim.resetRuntime();
        AID aid = new AID(ApduConstants.IDENCARD_AID, (short) 0, (byte) ApduConstants.IDENCARD_AID.length);
        sim.installApplet(aid, TestFullIdenCardApplet.class, new byte[0], (short) 0, (byte) 0);
        sim.selectApplet(aid);

        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            Thread t = new Thread(() -> {
                try (Socket s = server.accept();
                     DataInputStream in = new DataInputStream(s.getInputStream());
                     DataOutputStream out = new DataOutputStream(s.getOutputStream())) {
                    while (!s.isClosed()) {
                        int len = in.readUnsignedShort();
                        byte[] cmd = new byte[len];
                        in.readFully(cmd);
                        byte[] resp = sim.transmitCommand(cmd);
                        out.writeShort(resp.length);
                        out.write(resp);
                        out.flush();
                    }
                } catch (Exception ignored) {
                }
            });
            t.setDaemon(true);
            t.start();

            try (JcideCardTransport transport = new JcideCardTransport(
                    "127.0.0.1", port, JcideCardTransport.ConnectionMode.JCARDSIM_LENGTH_PREFIX)) {
                transport.connect();
                AdminKeyManager akm = new AdminKeyManager(tmp);
                CardService svc = new CardService(transport, akm);

                CardService.CardInfo blankInfo = svc.selectAndReadInfo();
                assertEquals(ApduConstants.ST_BLANK, blankInfo.state());

                // 1. Issue full card
                byte[] faceEmb = new byte[128];
                faceEmb[0] = 42;
                byte[] photo = new byte[] { (byte) 0xFF, (byte) 0xD8, 1, 2, 3, 4 };
                CardService.CardProfile profile = new CardService.CardProfile(
                        "NV001", "Nguyen Van A", "19950315", "IT", "DEV", 0x05, 1);

                CardService.CardInfo issued = svc.issueFullCard(
                        profile, faceEmb, photo, "1234".toCharArray(), 10_000_000L, 500_000L);
                assertEquals(ApduConstants.ST_ISSUED, issued.state());
                byte[] cardPubKey = svc.getPublicKey();

                // 2. Normal door check without PIN, Sensitive door requires PIN
                assertTrue(svc.checkAccess(0, 0));
                assertFalse(svc.checkAccess(2, 1));
                assertThrows(CardException.class, () -> svc.checkAccess(1, 0));

                // 3. Verify PIN + CARD_AUTH + Read Profile/Face/Photo
                svc.verifyPin("1234".toCharArray());
                assertTrue(svc.authenticateCard(cardPubKey));
                CardService.CardProfile readBack = svc.readProfile();
                assertEquals("NV001", readBack.empId());
                assertEquals("Nguyen Van A", readBack.fullName());
                assertArrayEquals(faceEmb, svc.readFaceEmbedding());
                assertArrayEquals(photo, svc.readPhoto());
                assertTrue(svc.checkAccess(2, 1));

                // 4. TOPUP + DEBIT + TX LOG with RSA signature checks
                CardService.WalletReceipt topupR = svc.topup(200_000, cardPubKey);
                assertEquals(200_000L, topupR.balanceAfter());
                CardService.WalletReceipt debitR = svc.debit(35_000, (short) 101, cardPubKey);
                assertEquals(165_000L, debitR.balanceAfter());

                List<CardService.CardTxLog> logs = svc.getTxLogs();
                assertFalse(logs.isEmpty());
                assertEquals("DEBIT", logs.get(0).type());
                assertEquals(35_000L, logs.get(0).amount());

                // 5. Change PIN + Admin Auth + Unblock PIN
                svc.changePin("1234".toCharArray(), "5678".toCharArray());
                svc.adminAuth();
                svc.unblockPin("9999".toCharArray());
                svc.verifyPin("9999".toCharArray());
                assertTrue(svc.isPinVerified());
            }
        }
    }

    @Test
    void switchBetweenMultipleJcideAppletInstances(@TempDir Path tmp) throws Exception {
        JavaxSmartCardInterface sim = new JavaxSmartCardInterface();
        sim.resetRuntime();
        byte[] aid0Bytes = ApduConstants.fromHex("11223344550000");
        byte[] aid1Bytes = ApduConstants.fromHex("11223344550001");
        sim.installApplet(new AID(aid0Bytes, (short) 0, (byte) aid0Bytes.length),
                TestFullIdenCardApplet.class, new byte[0], (short) 0, (byte) 0);
        sim.installApplet(new AID(aid1Bytes, (short) 0, (byte) aid1Bytes.length),
                TestFullIdenCardApplet.class, new byte[0], (short) 0, (byte) 0);

        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            Thread t = new Thread(() -> {
                try (Socket s = server.accept();
                     DataInputStream in = new DataInputStream(s.getInputStream());
                     DataOutputStream out = new DataOutputStream(s.getOutputStream())) {
                    while (!s.isClosed()) {
                        int len = in.readUnsignedShort();
                        byte[] cmd = new byte[len];
                        in.readFully(cmd);
                        byte[] resp;
                        if (cmd.length >= 5 && cmd[0] == 0x00 && cmd[1] == (byte) 0xA4 && cmd[2] == 0x04) {
                            int lc = cmd[4] & 0xFF;
                            boolean ok = false;
                            if (cmd.length >= 5 + lc && lc >= 5 && lc <= 16) {
                                try {
                                    ok = sim.selectApplet(new AID(cmd, (short) 5, (byte) lc));
                                } catch (Exception ignored) {
                                    ok = false;
                                }
                            }
                            resp = ok ? new byte[] { (byte) 0x90, 0x00 } : new byte[] { (byte) 0x6A, (byte) 0x82 };
                        } else {
                            resp = sim.transmitCommand(cmd);
                        }
                        out.writeShort(resp.length);
                        out.write(resp);
                        out.flush();
                    }
                } catch (Exception ignored) {
                }
            });
            t.setDaemon(true);
            t.start();

            try (JcideCardTransport transport = new JcideCardTransport(
                    "127.0.0.1", port, JcideCardTransport.ConnectionMode.JCARDSIM_LENGTH_PREFIX)) {
                transport.connect();
                AdminKeyManager akm = new AdminKeyManager(tmp);
                CardService svc = new CardService(transport, akm);

                CardService.CardInfo card0 = svc.selectAndReadInfo(aid0Bytes);
                assertEquals("11223344550000", svc.getSelectedAidHex());
                assertEquals(ApduConstants.ST_BLANK, card0.state());

                CardService.CardProfile profile = new CardService.CardProfile(
                        "NV001", "Nguyen Van A", "19950315", "IT", "DEV", 0x05, 1);
                CardService.CardInfo issued0 = svc.issueFullCard(
                        profile, new byte[128], new byte[] { 1, 2, 3 }, "1234".toCharArray(), 10_000_000L, 500_000L);
                assertEquals(ApduConstants.ST_ISSUED, issued0.state());

                CardService.CardInfo card1 = svc.selectAndReadInfo(aid1Bytes);
                assertEquals("11223344550001", svc.getSelectedAidHex());
                assertEquals(ApduConstants.ST_BLANK, card1.state());

                CardService.CardInfo backTo0 = svc.selectAndReadInfo(aid0Bytes);
                assertEquals("11223344550000", svc.getSelectedAidHex());
                assertEquals(ApduConstants.ST_ISSUED, backTo0.state());
            }
        }
    }

    @Test
    void discoverArbitraryAppletAidsViaGlobalPlatformScp02(@TempDir Path tmp) throws Exception {
        JavaxSmartCardInterface sim = new JavaxSmartCardInterface();
        sim.resetRuntime();
        byte[] customAid1 = ApduConstants.fromHex("AABBCCDDEE01");
        byte[] customAid2 = ApduConstants.fromHex("AABBCCDDEE02");
        byte[] isdAid = ApduConstants.fromHex("A000000151000000");

        sim.installApplet(new AID(customAid1, (short) 0, (byte) customAid1.length),
                TestFullIdenCardApplet.class, new byte[0], (short) 0, (byte) 0);
        sim.installApplet(new AID(customAid2, (short) 0, (byte) customAid2.length),
                TestFullIdenCardApplet.class, new byte[0], (short) 0, (byte) 0);

        byte[] staticKey = ApduConstants.fromHex("404142434445464748494A4B4C4D4E4F");
        byte[] key24 = new byte[24];
        System.arraycopy(staticKey, 0, key24, 0, 16);
        System.arraycopy(staticKey, 0, key24, 16, 8);

        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            Thread t = new Thread(() -> {
                try (Socket s = server.accept();
                     DataInputStream in = new DataInputStream(s.getInputStream());
                     DataOutputStream out = new DataOutputStream(s.getOutputStream())) {
                    boolean isdSelected = false;
                    boolean gpAuthed = false;
                    byte[] expectedHostCrypto = null;

                    while (!s.isClosed()) {
                        int len = in.readUnsignedShort();
                        byte[] cmd = new byte[len];
                        in.readFully(cmd);
                        byte[] resp;

                        if (cmd.length >= 4 && cmd[0] == 0x00 && cmd[1] == (byte) 0xA4 && cmd[2] == 0x04) {
                            int lc = cmd.length >= 5 ? (cmd[4] & 0xFF) : 0;
                            if (lc == 0 || (cmd.length >= 5 + lc && Arrays.equals(
                                    Arrays.copyOfRange(cmd, 5, 5 + lc), isdAid))) {
                                isdSelected = true;
                                gpAuthed = false;
                                resp = new byte[] { (byte) 0x90, 0x00 };
                            } else {
                                isdSelected = false;
                                gpAuthed = false;
                                boolean ok = false;
                                if (cmd.length >= 5 + lc && lc >= 5 && lc <= 16) {
                                    try {
                                        ok = sim.selectApplet(new AID(cmd, (short) 5, (byte) lc));
                                    } catch (Exception ignored) {
                                        ok = false;
                                    }
                                }
                                resp = ok ? new byte[] { (byte) 0x90, 0x00 } : new byte[] { (byte) 0x6A, (byte) 0x82 };
                            }
                        } else if (isdSelected && cmd[0] == (byte) 0x80 && cmd[1] == (byte) 0x50) {
                            byte[] hostChal = Arrays.copyOfRange(cmd, 5, 13);
                            byte[] seqAndCardChal = new byte[] { 0x00, 0x01, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66 };

                            byte[] sEncInput = new byte[16];
                            sEncInput[0] = 0x01;
                            sEncInput[1] = (byte) 0x82;
                            sEncInput[2] = seqAndCardChal[0];
                            sEncInput[3] = seqAndCardChal[1];
                            Cipher des3 = Cipher.getInstance("DESede/CBC/NoPadding");
                            des3.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key24, "DESede"), new IvParameterSpec(new byte[8]));
                            byte[] sEnc = des3.doFinal(sEncInput);
                            byte[] sEnc24 = new byte[24];
                            System.arraycopy(sEnc, 0, sEnc24, 0, 16);
                            System.arraycopy(sEnc, 0, sEnc24, 16, 8);

                            byte[] tail = new byte[] { (byte) 0x80, 0, 0, 0, 0, 0, 0, 0 };
                            des3.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sEnc24, "DESede"), new IvParameterSpec(new byte[8]));
                            ByteArrayOutputStream ccIn = new ByteArrayOutputStream();
                            ccIn.write(hostChal);
                            ccIn.write(seqAndCardChal);
                            ccIn.write(tail);
                            byte[] ccOut = des3.doFinal(ccIn.toByteArray());
                            byte[] cardCrypto = Arrays.copyOfRange(ccOut, ccOut.length - 8, ccOut.length);

                            des3.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sEnc24, "DESede"), new IvParameterSpec(new byte[8]));
                            ByteArrayOutputStream hcIn = new ByteArrayOutputStream();
                            hcIn.write(seqAndCardChal);
                            hcIn.write(hostChal);
                            hcIn.write(tail);
                            byte[] hcOut = des3.doFinal(hcIn.toByteArray());
                            expectedHostCrypto = Arrays.copyOfRange(hcOut, hcOut.length - 8, hcOut.length);

                            ByteArrayOutputStream initOut = new ByteArrayOutputStream();
                            initOut.write(new byte[10]); // key div data
                            initOut.write(0x01); // key version
                            initOut.write(0x02); // SCP02
                            initOut.write(seqAndCardChal);
                            initOut.write(cardCrypto);
                            initOut.write(new byte[] { (byte) 0x90, 0x00 });
                            resp = initOut.toByteArray();
                        } else if (isdSelected && cmd[0] == (byte) 0x84 && cmd[1] == (byte) 0x82) {
                            byte[] hostCrypto = Arrays.copyOfRange(cmd, 5, 13);
                            gpAuthed = expectedHostCrypto != null && Arrays.equals(expectedHostCrypto, hostCrypto);
                            resp = gpAuthed ? new byte[] { (byte) 0x90, 0x00 } : new byte[] { (byte) 0x63, 0x00 };
                        } else if (isdSelected && gpAuthed && cmd[0] == (byte) 0x84 && cmd[1] == (byte) 0xF2) {
                            byte p2 = cmd[3];
                            ByteArrayOutputStream tlv = new ByteArrayOutputStream();
                            if ((p2 & 0x01) == 0) {
                                // Chunk 1 + SW=6310 (more data)
                                tlv.write(new byte[] { (byte) 0xE3, 0x0C, 0x4F, 0x06 });
                                tlv.write(customAid1);
                                tlv.write(new byte[] { (byte) 0x9F, 0x70, 0x01, 0x07 });
                                tlv.write(new byte[] { 0x63, 0x10 });
                            } else {
                                // Chunk 2 + SW=9000
                                tlv.write(new byte[] { (byte) 0xE3, 0x0C, 0x4F, 0x06 });
                                tlv.write(customAid2);
                                tlv.write(new byte[] { (byte) 0x9F, 0x70, 0x01, 0x07 });
                                tlv.write(new byte[] { (byte) 0x90, 0x00 });
                            }
                            resp = tlv.toByteArray();
                        } else {
                            resp = sim.transmitCommand(cmd);
                        }

                        out.writeShort(resp.length);
                        out.write(resp);
                        out.flush();
                    }
                } catch (Exception ignored) {
                }
            });
            t.setDaemon(true);
            t.start();

            try (JcideCardTransport transport = new JcideCardTransport(
                    "127.0.0.1", port, JcideCardTransport.ConnectionMode.JCARDSIM_LENGTH_PREFIX)) {
                transport.connect();
                AdminKeyManager akm = new AdminKeyManager(tmp);
                CardService svc = new CardService(transport, akm);

                // 1. Tự động dò toàn bộ AID qua GP ISD (không có AID nào được hardcode)
                List<CardService.DiscoveredApplet> discovered = svc.discoverApplets();
                assertEquals(2, discovered.size());
                assertEquals("AABBCCDDEE01", discovered.get(0).aidHex());
                assertTrue(discovered.get(0).idenCardCompatible());
                assertEquals(ApduConstants.ST_BLANK, discovered.get(0).info().state());
                assertEquals("AABBCCDDEE02", discovered.get(1).aidHex());
                assertTrue(discovered.get(1).idenCardCompatible());
                assertEquals(ApduConstants.ST_BLANK, discovered.get(1).info().state());

                // 2. Cấp phát instance thứ 2 rồi quét lại -> trạng thái tự cập nhật
                svc.selectAndReadInfo(customAid2);
                CardService.CardProfile profile = new CardService.CardProfile(
                        "NV002", "Tran Thi B", "19960520", "HR", "LEAD", 0x03, 1);
                svc.issueFullCard(profile, new byte[128], new byte[] { 9, 8 }, "1234".toCharArray(), 5_000_000L, 200_000L);

                List<CardService.DiscoveredApplet> rescanned = svc.discoverApplets();
                assertEquals(ApduConstants.ST_BLANK, rescanned.get(0).info().state());
                assertEquals(ApduConstants.ST_ISSUED, rescanned.get(1).info().state());

                // 3. Tự động chọn qua selectAndReadInfo() cũng tự tìm thấy instance đầu tiên
                CardService.CardInfo autoSelected = svc.selectAndReadInfo();
                assertEquals("AABBCCDDEE01", svc.getSelectedAidHex());
                assertEquals(ApduConstants.ST_BLANK, autoSelected.state());
            }
        }
    }
}
