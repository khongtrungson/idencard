package com.idencard.desktop.card;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tự động dò tìm tất cả Applet Instance AID đang cài trên thẻ / JCIDE
 * thông qua GlobalPlatform Issuer Security Domain (ISD: INITIALIZE UPDATE +
 * EXTERNAL AUTHENTICATE + GET STATUS 80 F2 40).
 * Hỗ trợ SCP01, SCP02 và SCP03 với chuẩn khóa test mặc định của simulator.
 */
public final class GlobalPlatformDiscovery {

    @FunctionalInterface
    public interface ApduTransmitter {
        byte[] transmit(byte[] capdu) throws IOException;
    }

    public static final byte[] DEFAULT_GP_STATIC_KEY = ApduConstants.fromHex("404142434445464748494A4B4C4D4E4F");

    private static final byte[][] KNOWN_ISD_AIDS = {
            ApduConstants.fromHex("A000000151000000"),
            ApduConstants.fromHex("A000000003000000"),
            ApduConstants.fromHex("A0000001510000")
    };

    private static final byte[] ZERO_IV_8 = new byte[8];
    private static final byte[] ZERO_BLOCK_16 = new byte[16];
    private static final SecureRandom RNG = new SecureRandom();

    private GlobalPlatformDiscovery() {}

    public static List<byte[]> discoverApplets(ApduTransmitter tx) {
        return discoverApplets(tx, DEFAULT_GP_STATIC_KEY);
    }

    public static List<byte[]> discoverApplets(ApduTransmitter tx, byte[] staticKey16) {
        if (tx == null || staticKey16 == null || staticKey16.length != 16) {
            return List.of();
        }
        try {
            byte[] selectedIsdAid = selectIsd(tx);
            if (selectedIsdAid == null) {
                return List.of();
            }

            byte[] hostChallenge = new byte[8];
            RNG.nextBytes(hostChallenge);

            byte[] initCmd = new byte[14];
            initCmd[0] = (byte) 0x80;
            initCmd[1] = (byte) 0x50;
            initCmd[2] = 0x00;
            initCmd[3] = 0x00;
            initCmd[4] = 0x08;
            System.arraycopy(hostChallenge, 0, initCmd, 5, 8);
            initCmd[13] = 0x00;

            RawResp initResp = transmitNormalized(tx, initCmd);
            if (initResp.sw != 0x9000 || initResp.data.length < 28) {
                return List.of();
            }

            int scpId = initResp.data[11] & 0xFF;
            GpChannel channel = switch (scpId) {
                case 0x02 -> openScp02(tx, staticKey16, hostChallenge, initResp.data);
                case 0x03 -> openScp03(tx, staticKey16, hostChallenge, initResp.data);
                case 0x01 -> openScp01(tx, staticKey16, hostChallenge, initResp.data);
                default -> null;
            };
            if (channel == null) {
                return List.of();
            }

            List<byte[]> aids = queryGetStatus(tx, channel, (byte) 0x02);
            if (aids == null) {
                aids = queryGetStatus(tx, channel, (byte) 0x00);
            }
            if (aids == null) {
                return List.of();
            }

            Map<String, byte[]> unique = new LinkedHashMap<>();
            for (byte[] aid : aids) {
                if (aid.length < 5 || aid.length > 16) continue;
                if (isIsdAid(aid, selectedIsdAid)) continue;
                unique.putIfAbsent(ApduConstants.toHex(aid), aid);
            }
            return new ArrayList<>(unique.values());
        } catch (Exception e) {
            return List.of();
        }
    }

    private static byte[] selectIsd(ApduTransmitter tx) throws IOException {
        // 1. SELECT không AID (chọn ISD mặc định theo ISO 7816-4 / GP)
        RawResp emptySel = transmitNormalized(tx, new byte[] { 0x00, (byte) 0xA4, 0x04, 0x00, 0x00 });
        if (emptySel.sw == 0x9000) {
            byte[] fciAid = extractTag84(emptySel.data);
            return fciAid != null ? fciAid : KNOWN_ISD_AIDS[0];
        }
        emptySel = transmitNormalized(tx, new byte[] { 0x00, (byte) 0xA4, 0x04, 0x00 });
        if (emptySel.sw == 0x9000) {
            byte[] fciAid = extractTag84(emptySel.data);
            return fciAid != null ? fciAid : KNOWN_ISD_AIDS[0];
        }

        // 2. Thử các ISD AID chuẩn GP 2.1.1 / 2.2
        for (byte[] isd : KNOWN_ISD_AIDS) {
            byte[] cmd = new byte[5 + isd.length];
            cmd[0] = 0x00;
            cmd[1] = (byte) 0xA4;
            cmd[2] = 0x04;
            cmd[3] = 0x00;
            cmd[4] = (byte) isd.length;
            System.arraycopy(isd, 0, cmd, 5, isd.length);
            RawResp r = transmitNormalized(tx, cmd);
            if (r.sw == 0x9000) {
                return isd;
            }
        }
        return null;
    }

    private static boolean isIsdAid(byte[] aid, byte[] selectedIsdAid) {
        if (selectedIsdAid != null && Arrays.equals(aid, selectedIsdAid)) {
            return true;
        }
        for (byte[] known : KNOWN_ISD_AIDS) {
            if (Arrays.equals(aid, known)) return true;
        }
        return false;
    }

    private static byte[] extractTag84(byte[] fci) {
        if (fci == null || fci.length < 4) return null;
        for (int i = 0; i + 2 < fci.length; i++) {
            if ((fci[i] & 0xFF) == 0x84) {
                int len = fci[i + 1] & 0xFF;
                if (len >= 5 && len <= 16 && i + 2 + len <= fci.length) {
                    return Arrays.copyOfRange(fci, i + 2, i + 2 + len);
                }
            }
        }
        return null;
    }

    private static List<byte[]> queryGetStatus(ApduTransmitter tx, GpChannel channel, byte formatP2)
            throws IOException, GeneralSecurityException {
        ByteArrayOutputStream allData = new ByteArrayOutputStream();
        byte p2 = formatP2;
        byte[] criteria = new byte[] { 0x4F, 0x00 };

        while (true) {
            byte[] apdu = channel.wrapCommand((byte) 0x84, (byte) 0xF2, (byte) 0x40, p2, criteria, true);
            RawResp resp = transmitNormalized(tx, apdu);
            if (resp.sw == 0x6A88) {
                return List.of();
            }
            if (resp.sw != 0x9000 && resp.sw != 0x6310) {
                return null;
            }
            allData.write(resp.data);
            if (resp.sw == 0x9000) {
                break;
            }
            p2 = (byte) (formatP2 | 0x01);
        }

        byte[] raw = allData.toByteArray();
        if (raw.length == 0) {
            return List.of();
        }
        if ((formatP2 & 0x02) != 0 || (raw[0] & 0xFF) == 0xE3) {
            List<byte[]> tlvAids = parseGetStatusTlv(raw);
            if (!tlvAids.isEmpty() || (formatP2 & 0x02) != 0) {
                return tlvAids;
            }
        }
        return parseGetStatusFlat(raw);
    }

    static List<byte[]> parseGetStatusTlv(byte[] data) {
        List<byte[]> aids = new ArrayList<>();
        int off = 0;
        while (off < data.length) {
            TlvResult outer = readTlv(data, off);
            if (outer == null) break;
            if (outer.tag == 0xE3) {
                int innerOff = outer.valStart;
                int innerEnd = outer.valEnd;
                while (innerOff < innerEnd) {
                    TlvResult inner = readTlv(data, innerOff);
                    if (inner == null) break;
                    if (inner.tag == 0x4F) {
                        int len = inner.valEnd - inner.valStart;
                        if (len >= 5 && len <= 16) {
                            aids.add(Arrays.copyOfRange(data, inner.valStart, inner.valEnd));
                        }
                    }
                    innerOff = inner.valEnd;
                }
            } else if (outer.tag == 0x4F) {
                int len = outer.valEnd - outer.valStart;
                if (len >= 5 && len <= 16) {
                    aids.add(Arrays.copyOfRange(data, outer.valStart, outer.valEnd));
                }
            }
            off = outer.valEnd;
        }
        return aids;
    }

    static List<byte[]> parseGetStatusFlat(byte[] data) {
        List<byte[]> aids = new ArrayList<>();
        int off = 0;
        while (off < data.length) {
            int aidLen = data[off++] & 0xFF;
            if (aidLen < 5 || aidLen > 16 || off + aidLen + 2 > data.length) {
                break;
            }
            aids.add(Arrays.copyOfRange(data, off, off + aidLen));
            off += aidLen + 2; // bỏ qua 1 byte lifecycle + 1 byte privileges
        }
        return aids;
    }

    private record TlvResult(int tag, int valStart, int valEnd) {}

    private static TlvResult readTlv(byte[] data, int off) {
        if (off >= data.length) return null;
        int b0 = data[off++] & 0xFF;
        int tag = b0;
        if ((b0 & 0x1F) == 0x1F) {
            if (off >= data.length) return null;
            int b1 = data[off++] & 0xFF;
            tag = (tag << 8) | b1;
            while ((b1 & 0x80) != 0 && off < data.length) {
                b1 = data[off++] & 0xFF;
                tag = (tag << 8) | b1;
            }
        }
        if (off >= data.length) return null;
        int lenByte = data[off++] & 0xFF;
        int len;
        if ((lenByte & 0x80) == 0) {
            len = lenByte;
        } else {
            int numBytes = lenByte & 0x7F;
            if (numBytes == 0 || numBytes > 2 || off + numBytes > data.length) return null;
            len = 0;
            for (int i = 0; i < numBytes; i++) {
                len = (len << 8) | (data[off++] & 0xFF);
            }
        }
        int valEnd = off + len;
        if (valEnd > data.length) return null;
        return new TlvResult(tag, off, valEnd);
    }

    // ---------------------------------------------------------
    // SCP02 (GP 2.1.1 / JCIDE)
    // ---------------------------------------------------------

    private static GpChannel openScp02(
            ApduTransmitter tx, byte[] staticKey16, byte[] hostChallenge, byte[] initResp)
            throws IOException, GeneralSecurityException {
        byte[] seq = Arrays.copyOfRange(initResp, 12, 14);
        byte[] cardChal8 = Arrays.copyOfRange(initResp, 12, 20);
        byte[] cardCrypto = Arrays.copyOfRange(initResp, 20, 28);

        byte[] sEnc = deriveScp02Key(staticKey16, (byte) 0x82, seq);
        byte[] sMac = deriveScp02Key(staticKey16, (byte) 0x01, seq);

        byte[] cardCryptoInput = concat(hostChallenge, cardChal8, paddedTail());
        byte[] expectedCardCrypto = des3CbcMac(sEnc, ZERO_IV_8, cardCryptoInput);
        if (!Arrays.equals(expectedCardCrypto, cardCrypto)) {
            return null;
        }

        byte[] hostCryptoInput = concat(cardChal8, hostChallenge, paddedTail());
        byte[] hostCrypto = des3CbcMac(sEnc, ZERO_IV_8, hostCryptoInput);

        GpChannel channel = new Scp02Channel(sMac);
        byte[] extAuth = channel.wrapCommand((byte) 0x84, (byte) 0x82, (byte) 0x01, (byte) 0x00, hostCrypto, false);
        RawResp authResp = transmitNormalized(tx, extAuth);
        if (authResp.sw != 0x9000) {
            return null;
        }
        return channel;
    }

    private static byte[] deriveScp02Key(byte[] staticKey16, byte purpose, byte[] seq)
            throws GeneralSecurityException {
        byte[] block = new byte[16];
        block[0] = 0x01;
        block[1] = purpose;
        block[2] = seq[0];
        block[3] = seq[1];
        Cipher cipher = Cipher.getInstance("DESede/CBC/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, toDes3Key(staticKey16), new IvParameterSpec(ZERO_IV_8));
        return cipher.doFinal(block);
    }

    // ---------------------------------------------------------
    // SCP01 (GP 2.0 / Legacy)
    // ---------------------------------------------------------

    private static GpChannel openScp01(
            ApduTransmitter tx, byte[] staticKey16, byte[] hostChallenge, byte[] initResp)
            throws IOException, GeneralSecurityException {
        byte[] cardChal = Arrays.copyOfRange(initResp, 12, 20);
        byte[] cardCrypto = Arrays.copyOfRange(initResp, 20, 28);

        byte[] sEnc = deriveScp01Key(staticKey16, hostChallenge, cardChal);
        byte[] sMac = deriveScp01Key(staticKey16, hostChallenge, cardChal);

        byte[] expectedCardCrypto = des3CbcMac(sEnc, ZERO_IV_8, concat(hostChallenge, cardChal, paddedTail()));
        if (!Arrays.equals(expectedCardCrypto, cardCrypto)) {
            return null;
        }

        byte[] hostCrypto = des3CbcMac(sEnc, ZERO_IV_8, concat(cardChal, hostChallenge, paddedTail()));
        GpChannel channel = new Scp01Channel(sMac);
        byte[] extAuth = channel.wrapCommand((byte) 0x84, (byte) 0x82, (byte) 0x01, (byte) 0x00, hostCrypto, false);
        RawResp authResp = transmitNormalized(tx, extAuth);
        return authResp.sw == 0x9000 ? channel : null;
    }

    private static byte[] deriveScp01Key(byte[] staticKey16, byte[] hostChal, byte[] cardChal)
            throws GeneralSecurityException {
        byte[] block = new byte[16];
        System.arraycopy(cardChal, 4, block, 0, 4);
        System.arraycopy(hostChal, 0, block, 4, 4);
        System.arraycopy(cardChal, 0, block, 8, 4);
        System.arraycopy(hostChal, 4, block, 12, 4);
        Cipher cipher = Cipher.getInstance("DESede/ECB/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, toDes3Key(staticKey16));
        return cipher.doFinal(block);
    }

    // ---------------------------------------------------------
    // SCP03 (GP 2.2 / Oracle JC 3.2)
    // ---------------------------------------------------------

    private static GpChannel openScp03(
            ApduTransmitter tx, byte[] staticKey16, byte[] hostChallenge, byte[] initResp)
            throws IOException, GeneralSecurityException {
        if (initResp.length < 29) {
            return null;
        }
        byte[] cardChal = Arrays.copyOfRange(initResp, 13, 21);
        byte[] cardCrypto = Arrays.copyOfRange(initResp, 21, 29);
        byte[] context = concat(hostChallenge, cardChal);

        byte[] sMac = scp03Kdf(staticKey16, (byte) 0x06, 128, context);
        byte[] expectedCardCrypto = Arrays.copyOf(scp03Kdf(sMac, (byte) 0x00, 64, context), 8);
        if (!Arrays.equals(expectedCardCrypto, cardCrypto)) {
            return null;
        }
        byte[] hostCrypto = Arrays.copyOf(scp03Kdf(sMac, (byte) 0x01, 64, context), 8);

        GpChannel channel = new Scp03Channel(sMac);
        byte[] extAuth = channel.wrapCommand((byte) 0x84, (byte) 0x82, (byte) 0x01, (byte) 0x00, hostCrypto, false);
        RawResp authResp = transmitNormalized(tx, extAuth);
        return authResp.sw == 0x9000 ? channel : null;
    }

    private static byte[] scp03Kdf(byte[] key16, byte constant, int lBits, byte[] context)
            throws GeneralSecurityException {
        byte[] input = new byte[16 + context.length];
        input[11] = constant;
        input[12] = 0x00;
        input[13] = (byte) ((lBits >> 8) & 0xFF);
        input[14] = (byte) (lBits & 0xFF);
        input[15] = 0x01;
        System.arraycopy(context, 0, input, 16, context.length);
        return aesCmac(key16, input);
    }

    // ---------------------------------------------------------
    // Secure Channel MAC wrappers
    // ---------------------------------------------------------

    private interface GpChannel {
        byte[] wrapCommand(byte cla, byte ins, byte p1, byte p2, byte[] data, boolean includeLe)
                throws GeneralSecurityException;
    }

    private static final class Scp02Channel implements GpChannel {
        private final byte[] sMac;
        private byte[] icv = new byte[8];

        Scp02Channel(byte[] sMac) {
            this.sMac = sMac;
        }

        @Override
        public byte[] wrapCommand(byte cla, byte ins, byte p1, byte p2, byte[] data, boolean includeLe)
                throws GeneralSecurityException {
            byte[] payload = data != null ? data : new byte[0];
            int lcWithMac = payload.length + 8;
            byte[] macInput = ByteBuffer.allocate(5 + payload.length)
                    .put(cla).put(ins).put(p1).put(p2).put((byte) lcWithMac)
                    .put(payload)
                    .array();
            byte[] padded = iso9797Pad8(macInput);
            byte[] cmac = retailMac(sMac, icv, padded);
            icv = desEcbEncrypt(Arrays.copyOf(sMac, 8), cmac);
            return buildWrappedApdu(cla, ins, p1, p2, payload, cmac, includeLe);
        }
    }

    private static final class Scp01Channel implements GpChannel {
        private final byte[] sMac;
        private byte[] icv = new byte[8];

        Scp01Channel(byte[] sMac) {
            this.sMac = sMac;
        }

        @Override
        public byte[] wrapCommand(byte cla, byte ins, byte p1, byte p2, byte[] data, boolean includeLe)
                throws GeneralSecurityException {
            byte[] payload = data != null ? data : new byte[0];
            int lcWithMac = payload.length + 8;
            byte[] macInput = ByteBuffer.allocate(5 + payload.length)
                    .put(cla).put(ins).put(p1).put(p2).put((byte) lcWithMac)
                    .put(payload)
                    .array();
            byte[] cmac = des3CbcMac(sMac, icv, iso9797Pad8(macInput));
            icv = des3EcbEncrypt(sMac, cmac);
            return buildWrappedApdu(cla, ins, p1, p2, payload, cmac, includeLe);
        }
    }

    private static final class Scp03Channel implements GpChannel {
        private final byte[] sMac;
        private byte[] macChaining = new byte[16];

        Scp03Channel(byte[] sMac) {
            this.sMac = sMac;
        }

        @Override
        public byte[] wrapCommand(byte cla, byte ins, byte p1, byte p2, byte[] data, boolean includeLe)
                throws GeneralSecurityException {
            byte[] payload = data != null ? data : new byte[0];
            int lcWithMac = payload.length + 8;
            byte[] macInput = ByteBuffer.allocate(macChaining.length + 5 + payload.length)
                    .put(macChaining)
                    .put(cla).put(ins).put(p1).put(p2).put((byte) lcWithMac)
                    .put(payload)
                    .array();
            macChaining = aesCmac(sMac, macInput);
            byte[] cmac = Arrays.copyOf(macChaining, 8);
            return buildWrappedApdu(cla, ins, p1, p2, payload, cmac, includeLe);
        }
    }

    private static byte[] buildWrappedApdu(
            byte cla, byte ins, byte p1, byte p2, byte[] payload, byte[] cmac, boolean includeLe) {
        int totalLen = 5 + payload.length + cmac.length + (includeLe ? 1 : 0);
        ByteBuffer buf = ByteBuffer.allocate(totalLen);
        buf.put(cla).put(ins).put(p1).put(p2).put((byte) (payload.length + cmac.length));
        buf.put(payload);
        buf.put(cmac);
        if (includeLe) {
            buf.put((byte) 0x00);
        }
        return buf.array();
    }

    // ---------------------------------------------------------
    // Crypto primitives (3DES Retail MAC & AES-CMAC)
    // ---------------------------------------------------------

    private static SecretKey toDes3Key(byte[] key16) {
        byte[] key24 = new byte[24];
        System.arraycopy(key16, 0, key24, 0, 16);
        System.arraycopy(key16, 0, key24, 16, 8);
        return new SecretKeySpec(key24, "DESede");
    }

    private static byte[] desEcbEncrypt(byte[] key8, byte[] block8) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("DES/ECB/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key8, "DES"));
        return c.doFinal(block8);
    }

    private static byte[] des3EcbEncrypt(byte[] key16, byte[] block8) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("DESede/ECB/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, toDes3Key(key16));
        return c.doFinal(block8);
    }

    private static byte[] des3CbcMac(byte[] key16, byte[] iv8, byte[] paddedData) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("DESede/CBC/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, toDes3Key(key16), new IvParameterSpec(iv8));
        byte[] out = c.doFinal(paddedData);
        return Arrays.copyOfRange(out, out.length - 8, out.length);
    }

    private static byte[] retailMac(byte[] key16, byte[] iv8, byte[] paddedData) throws GeneralSecurityException {
        SecretKey desLeft = new SecretKeySpec(Arrays.copyOf(key16, 8), "DES");
        Cipher desCipher = Cipher.getInstance("DES/ECB/NoPadding");
        desCipher.init(Cipher.ENCRYPT_MODE, desLeft);

        byte[] h = iv8.clone();
        int blocks = paddedData.length / 8;
        for (int b = 0; b < blocks - 1; b++) {
            for (int i = 0; i < 8; i++) {
                h[i] ^= paddedData[b * 8 + i];
            }
            h = desCipher.doFinal(h);
        }
        int lastOff = (blocks - 1) * 8;
        for (int i = 0; i < 8; i++) {
            h[i] ^= paddedData[lastOff + i];
        }
        return des3EcbEncrypt(key16, h);
    }

    static byte[] aesCmac(byte[] key16, byte[] msg) throws GeneralSecurityException {
        Cipher aes = Cipher.getInstance("AES/ECB/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key16, "AES"));

        byte[] l = aes.doFinal(ZERO_BLOCK_16);
        byte[] k1 = leftShiftOneBit(l);
        if ((l[0] & 0x80) != 0) k1[15] ^= (byte) 0x87;
        byte[] k2 = leftShiftOneBit(k1);
        if ((k1[0] & 0x80) != 0) k2[15] ^= (byte) 0x87;

        int n = msg.length == 0 ? 1 : (msg.length + 15) / 16;
        boolean complete = msg.length > 0 && (msg.length % 16) == 0;

        byte[] lastBlock = new byte[16];
        int lastOff = (n - 1) * 16;
        int rem = msg.length - lastOff;
        if (complete) {
            System.arraycopy(msg, lastOff, lastBlock, 0, 16);
            for (int i = 0; i < 16; i++) lastBlock[i] ^= k1[i];
        } else {
            if (rem > 0) System.arraycopy(msg, lastOff, lastBlock, 0, rem);
            lastBlock[rem] = (byte) 0x80;
            for (int i = 0; i < 16; i++) lastBlock[i] ^= k2[i];
        }

        byte[] x = new byte[16];
        byte[] block = new byte[16];
        for (int b = 0; b < n - 1; b++) {
            for (int i = 0; i < 16; i++) {
                block[i] = (byte) (x[i] ^ msg[b * 16 + i]);
            }
            x = aes.doFinal(block);
        }
        for (int i = 0; i < 16; i++) {
            block[i] = (byte) (x[i] ^ lastBlock[i]);
        }
        return aes.doFinal(block);
    }

    private static byte[] leftShiftOneBit(byte[] in) {
        byte[] out = new byte[in.length];
        int carry = 0;
        for (int i = in.length - 1; i >= 0; i--) {
            int val = in[i] & 0xFF;
            out[i] = (byte) ((val << 1) | carry);
            carry = (val >>> 7) & 1;
        }
        return out;
    }

    private static byte[] iso9797Pad8(byte[] data) {
        int paddedLen = ((data.length / 8) + 1) * 8;
        byte[] out = Arrays.copyOf(data, paddedLen);
        out[data.length] = (byte) 0x80;
        return out;
    }

    private static byte[] paddedTail() {
        return new byte[] { (byte) 0x80, 0, 0, 0, 0, 0, 0, 0 };
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) total += p.length;
        byte[] out = new byte[total];
        int off = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, off, p.length);
            off += p.length;
        }
        return out;
    }

    // ---------------------------------------------------------
    // APDU T=0 / 61xx / 6Cxx normalization
    // ---------------------------------------------------------

    private record RawResp(byte[] data, int sw) {}

    private static RawResp transmitNormalized(ApduTransmitter tx, byte[] capdu) throws IOException {
        byte[] resp = tx.transmit(capdu);
        if (resp.length < 2) {
            return new RawResp(new byte[0], 0);
        }
        int sw1 = resp[resp.length - 2] & 0xFF;
        int sw2 = resp[resp.length - 1] & 0xFF;

        if (sw1 == 0x6C && capdu.length >= 5) {
            byte[] retry = capdu.clone();
            retry[retry.length - 1] = (byte) sw2;
            resp = tx.transmit(retry);
            if (resp.length < 2) return new RawResp(new byte[0], 0);
            sw1 = resp[resp.length - 2] & 0xFF;
            sw2 = resp[resp.length - 1] & 0xFF;
        }

        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        buf.write(resp, 0, resp.length - 2);
        while (sw1 == 0x61) {
            byte[] getResp = new byte[] { 0x00, (byte) 0xC0, 0x00, 0x00, (byte) sw2 };
            resp = tx.transmit(getResp);
            if (resp.length < 2) break;
            buf.write(resp, 0, resp.length - 2);
            sw1 = resp[resp.length - 2] & 0xFF;
            sw2 = resp[resp.length - 1] & 0xFF;
        }
        return new RawResp(buf.toByteArray(), (sw1 << 8) | sw2);
    }
}
