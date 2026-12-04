package com.idencard.desktop.card;

import com.idencard.protocol.ApduCommand;
import com.idencard.protocol.ApduResponse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Dịch vụ thẻ đầy đủ thống nhất 1 giao thức duy nhất đồng bộ 100% với IdenCardApplet.java.
 */
public class CardService {

    public record CardInfo(
            byte state,
            int pinTriesRemaining,
            boolean pinValidated,
            boolean adminAuthenticated,
            byte dataFlags,
            byte[] cardId,
            String serial
    ) {
        public String cardIdHex() {
            return ApduConstants.toHex(cardId);
        }
    }

    public record DiscoveredApplet(
            String aidHex,
            boolean idenCardCompatible,
            CardInfo info
    ) {}

    public record CardProfile(
            String empId,
            String fullName,
            String dob,
            String department,
            String position,
            int accessMask,
            int sensitivityLevel
    ) {}

    public record WalletBalance(
            long balance,
            int txCounter,
            int logCount,
            long maxBalance,
            long maxTx
    ) {}

    public record WalletReceipt(
            String type,
            long amount,
            long balanceAfter,
            int txCounter,
            String nonceHex,
            boolean sigOk
    ) {}

    public record CardTxLog(
            int index,
            int counter,
            String type,
            long amount,
            long balanceAfter,
            Instant timestamp,
            int terminalId
    ) {}

    private final JcideCardTransport transport;
    private final AdminKeyManager adminKeyManager;
    private final CardAuthenticator authenticator = new CardAuthenticator();
    private final SecureRandom secureRandom = new SecureRandom();

    private byte[] selectedAid = ApduConstants.IDENCARD_AID.clone();
    private byte[] cardId = new byte[8];
    private String cardSerial = "IC-2026-0001";
    private byte cardState = ApduConstants.ST_BLANK;
    private boolean pinVerified = false;
    private boolean adminAuthenticated = false;

    public CardService(JcideCardTransport transport, AdminKeyManager adminKeyManager) {
        this.transport = transport;
        this.adminKeyManager = adminKeyManager;
    }

    public JcideCardTransport getTransport() {
        return transport;
    }

    public AdminKeyManager getAdminKeyManager() {
        return adminKeyManager;
    }

    public byte[] getCardId() {
        return cardId.clone();
    }

    public String getCardSerial() {
        return cardSerial;
    }

    public byte getCardState() {
        return cardState;
    }

    public boolean isPinVerified() {
        return pinVerified;
    }

    public boolean isAdminAuthenticated() {
        return adminAuthenticated;
    }

    public String getSelectedAidHex() {
        return ApduConstants.toHex(selectedAid);
    }

    public void resetSession() {
        pinVerified = false;
        adminAuthenticated = false;
    }

    // ---------------------------------------------------------
    // 1. Chọn Applet & Đọc thông tin thẻ
    // ---------------------------------------------------------

    public CardInfo selectAndReadInfo() throws IOException, CardException {
        return selectAndReadInfo(null);
    }

    public CardInfo selectAndReadInfo(byte[] explicitAid) throws IOException, CardException {
        resetSession();
        if (explicitAid != null && explicitAid.length > 0) {
            ApduResponse sel = new ApduResponse(transport.transmit(
                    ApduCommand.selectApplet(explicitAid).toBytes()));
            if (!sel.isSuccess()) {
                boolean allowJCardSimPreselected =
                        transport.getMode() == JcideCardTransport.ConnectionMode.JCARDSIM_LENGTH_PREFIX
                                && sel.getStatusWord() == ApduConstants.SW_CLA_NOT_SUPP;
                if (!allowJCardSimPreselected) {
                    throw new CardException(
                            "Không chọn được thẻ AID " + ApduConstants.toHex(explicitAid) + " trong JCIDE",
                            sel.getStatusWord());
                }
            }
            this.selectedAid = explicitAid.clone();
            return readCardInfo();
        }

        ApduResponse sel = new ApduResponse(transport.transmit(
                ApduCommand.selectApplet(ApduConstants.IDENCARD_AID).toBytes()));
        if (sel.isSuccess()) {
            this.selectedAid = ApduConstants.IDENCARD_AID.clone();
            return readCardInfo();
        }

        // Tự động quét danh sách Applet thực tế trên thẻ qua GlobalPlatform ISD (GET STATUS)
        List<byte[]> gpAids = GlobalPlatformDiscovery.discoverApplets(transport::transmit);
        short lastSw = sel.getStatusWord();
        for (byte[] candidate : gpAids) {
            ApduResponse resp = new ApduResponse(transport.transmit(
                    ApduCommand.selectApplet(candidate).toBytes()));
            if (resp.isSuccess()) {
                try {
                    this.selectedAid = candidate.clone();
                    return readCardInfo();
                } catch (CardException ignored) {
                    // Applet khác không phải IdenCardApplet -> bỏ qua
                }
            } else {
                lastSw = resp.getStatusWord();
            }
        }

        // Chỉ JCardSimServer (socket 9025) mới pre-select sẵn applet và trả 6E00 cho lệnh SELECT
        boolean allowJCardSimPreselected =
                transport.getMode() == JcideCardTransport.ConnectionMode.JCARDSIM_LENGTH_PREFIX
                        && sel.getStatusWord() == ApduConstants.SW_CLA_NOT_SUPP;
        if (!allowJCardSimPreselected) {
            throw new CardException(
                    "Không tìm thấy Applet IdenCard đang chạy trong JCIDE (SELECT & quét GP ISD đều không thấy)",
                    lastSw);
        }
        this.selectedAid = ApduConstants.IDENCARD_AID.clone();
        return readCardInfo();
    }

    /**
     * Quét động toàn bộ Applet Instance AID đang cài trên thẻ / JCIDE thông qua GP ISD (không hardcode AID).
     * Nếu thiết bị/simulator không có GP ISD (như jCardSim thuần), fallback kiểm tra AID mặc định IdenCard.
     */
    public List<DiscoveredApplet> discoverApplets() throws IOException {
        return discoverApplets(GlobalPlatformDiscovery.DEFAULT_GP_STATIC_KEY);
    }

    public List<DiscoveredApplet> discoverApplets(byte[] gpStaticKey) throws IOException {
        resetSession();
        List<byte[]> gpAids = GlobalPlatformDiscovery.discoverApplets(transport::transmit, gpStaticKey);
        List<DiscoveredApplet> results = new ArrayList<>();

        for (byte[] aid : gpAids) {
            ApduResponse sel = new ApduResponse(transport.transmit(
                    ApduCommand.selectApplet(aid).toBytes()));
            if (!sel.isSuccess()) {
                continue;
            }
            String hex = ApduConstants.toHex(aid);
            try {
                CardInfo info = readCardInfo();
                results.add(new DiscoveredApplet(hex, true, info));
            } catch (CardException e) {
                results.add(new DiscoveredApplet(hex, false, null));
            }
        }

        // Fallback khi simulator không có GlobalPlatform ISD (ví dụ jCardSim socket 9025)
        if (results.isEmpty()) {
            ApduResponse sel = new ApduResponse(transport.transmit(
                    ApduCommand.selectApplet(ApduConstants.IDENCARD_AID).toBytes()));
            boolean preselected = !sel.isSuccess()
                    && transport.getMode() == JcideCardTransport.ConnectionMode.JCARDSIM_LENGTH_PREFIX
                    && sel.getStatusWord() == ApduConstants.SW_CLA_NOT_SUPP;
            if (sel.isSuccess() || preselected) {
                try {
                    CardInfo info = readCardInfo();
                    results.add(new DiscoveredApplet(ApduConstants.toHex(ApduConstants.IDENCARD_AID), true, info));
                } catch (CardException ignored) {
                }
            }
        }
        return results;
    }

    public CardInfo readCardInfo() throws IOException, CardException {
        ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_CARD_INFO, (byte) 0, (byte) 0, null, 25)
                .toBytes()));
        if (!resp.isSuccess()) {
            throw new CardException("Không đọc được thông tin thẻ", resp.getStatusWord());
        }
        byte[] d = resp.getData();
        if (d.length == 14) {
            throw new CardException(
                    "Simulator đang chạy Applet bản cũ (trả 14 byte). Hãy tắt run-sim.ps1 cũ và chạy lại smartcard\\run-sim.ps1!");
        }
        if (d.length < 25) {
            throw new CardException("Phản hồi GET_CARD_INFO không đủ 25 byte (nhận " + d.length + ")");
        }
        this.cardState = d[0];
        int tries = d[1] & 0xFF;
        this.pinVerified = d[2] == 1;
        this.adminAuthenticated = d[3] == 1;
        byte dataFlags = d[4];
        this.cardId = Arrays.copyOfRange(d, 5, 13);
        this.cardSerial = new String(d, 13, 12, StandardCharsets.US_ASCII).trim();
        return new CardInfo(cardState, tries, pinVerified, adminAuthenticated, dataFlags, cardId, cardSerial);
    }

    // ---------------------------------------------------------
    // 2. Xác thực thẻ RSA & Xác thực Admin RSA
    // ---------------------------------------------------------

    public byte[] getPublicKey() throws IOException, CardException {
        return authenticator.fetchPublicKeyDer(transport::transmit);
    }

    public boolean authenticateCard(byte[] storedCardPubKeyDer) throws IOException, CardException {
        return authenticator.verifyCard(transport::transmit, cardId, storedCardPubKeyDer);
    }

    public void adminAuth() throws IOException, CardException {
        ApduResponse chalResp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_CHALLENGE, (byte) 0, (byte) 0, null, 16)
                .toBytes()));
        if (!chalResp.isSuccess() || chalResp.getData().length != 16) {
            throw new CardException("Không lấy được challenge Admin từ thẻ", chalResp.getStatusWord());
        }
        byte[] sig = adminKeyManager.signAdminAuth(cardId, chalResp.getData());
        ApduResponse authResp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_ADMIN_AUTH, (byte) 0, (byte) 0, sig, null)
                .toBytes()));
        if (!authResp.isSuccess()) {
            throw new CardException("Xác thực RSA Admin thất bại", authResp.getStatusWord());
        }
        this.adminAuthenticated = true;
    }

    // ---------------------------------------------------------
    // 3. PIN (Verify, Change, Unblock)
    // ---------------------------------------------------------

    public void verifyPin(char[] pinChars) throws IOException, CardException {
        if (pinChars == null || pinChars.length < 4 || pinChars.length > 8) {
            throw new IllegalArgumentException("Mã PIN phải từ 4 đến 8 ký tự");
        }
        byte[] pinBytes = toAscii(pinChars);
        try {
            ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_VERIFY_PIN, (byte) 0, (byte) 0, pinBytes, null)
                    .toBytes()));
            if (!resp.isSuccess()) {
                this.pinVerified = false;
                throw new CardException("Xác thực PIN thất bại", resp.getStatusWord());
            }
            this.pinVerified = true;
        } finally {
            Arrays.fill(pinBytes, (byte) 0);
        }
    }

    public void changePin(char[] oldPin, char[] newPin) throws IOException, CardException {
        if (newPin == null || newPin.length < 4 || newPin.length > 8) {
            throw new IllegalArgumentException("PIN mới phải từ 4 đến 8 ký tự");
        }
        verifyPin(oldPin);
        byte[] newBytes = toAscii(newPin);
        try {
            ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_CHANGE_PIN, (byte) 0, (byte) 0, newBytes, null)
                    .toBytes()));
            if (!resp.isSuccess()) {
                throw new CardException("Đổi PIN thất bại", resp.getStatusWord());
            }
        } finally {
            Arrays.fill(newBytes, (byte) 0);
        }
    }

    public void unblockPin(char[] newPin) throws IOException, CardException {
        if (newPin == null || newPin.length < 4 || newPin.length > 8) {
            throw new IllegalArgumentException("PIN mới phải từ 4 đến 8 ký tự");
        }
        byte[] newBytes = toAscii(newPin);
        try {
            ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_UNBLOCK_PIN, (byte) 0, (byte) 0, newBytes, null)
                    .toBytes()));
            if (!resp.isSuccess()) {
                throw new CardException("Mở khóa PIN thất bại", resp.getStatusWord());
            }
        } finally {
            Arrays.fill(newBytes, (byte) 0);
        }
    }

    // ---------------------------------------------------------
    // 4. Đọc hồ sơ, khuôn mặt, ảnh & kiểm soát cửa
    // ---------------------------------------------------------

    public CardProfile readProfile() throws IOException, CardException {
        int expectedLen = ApduConstants.LEN_PROFILE + 3;
        ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_IDENTITY, (byte) 0, (byte) 0, null, expectedLen)
                .toBytes()));
        if (!resp.isSuccess()) {
            throw new CardException("Không đọc được hồ sơ định danh", resp.getStatusWord());
        }
        byte[] d = resp.getData();
        if (d.length < expectedLen) {
            throw new CardException("Phản hồi GET_IDENTITY không đủ " + expectedLen + " byte");
        }
        int off = 0;
        String empId = extractFixed(d, off, ApduConstants.LEN_ID); off += ApduConstants.LEN_ID;
        String name = extractFixed(d, off, ApduConstants.LEN_NAME); off += ApduConstants.LEN_NAME;
        String dob = extractFixed(d, off, ApduConstants.LEN_DOB); off += ApduConstants.LEN_DOB;
        String dept = extractFixed(d, off, ApduConstants.LEN_DEPT); off += ApduConstants.LEN_DEPT;
        String pos = extractFixed(d, off, ApduConstants.LEN_POS);
        int accessOff = ApduConstants.LEN_PROFILE;
        int mask = ((d[accessOff] & 0xFF) << 8) | (d[accessOff + 1] & 0xFF);
        int sens = d[accessOff + 2] & 0xFF;
        return new CardProfile(empId, name, dob, dept, pos, mask, sens);
    }

    public byte[] readFaceEmbedding() throws IOException, CardException {
        ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_FACE, (byte) 0, (byte) 0, null, 128)
                .toBytes()));
        if (!resp.isSuccess()) {
            throw new CardException("Không đọc được Face Embedding", resp.getStatusWord());
        }
        return resp.getData();
    }

    public byte[] readPhoto() throws IOException, CardException {
        ApduResponse lenResp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_PHOTO_LEN, (byte) 0, (byte) 0, null, 2)
                .toBytes()));
        if (!lenResp.isSuccess() || lenResp.getData().length < 2) {
            return new byte[0];
        }
        int totalLen = ((lenResp.getData()[0] & 0xFF) << 8) | (lenResp.getData()[1] & 0xFF);
        if (totalLen <= 0 || totalLen > ApduConstants.PHOTO_MAX) {
            return new byte[0];
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(totalLen);
        int offset = 0; // offset phải là bội số của 16 (CHUNK_MAX = 240 = 15 * 16)
        while (offset < totalLen) {
            byte p1 = (byte) ((offset >> 8) & 0xFF);
            byte p2 = (byte) (offset & 0xFF);
            int expected = Math.min(ApduConstants.CHUNK_MAX, totalLen - offset);
            ApduResponse chunkResp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_PHOTO, p1, p2, null, expected)
                    .toBytes()));
            if (!chunkResp.isSuccess()) {
                throw new CardException("Lỗi đọc khối ảnh tại offset " + offset, chunkResp.getStatusWord());
            }
            byte[] chunk = chunkResp.getData();
            if (chunk.length == 0) break;
            out.write(chunk);
            offset += chunk.length;
        }
        return out.toByteArray();
    }

    /**
     * Kiểm tra quyền ra vào cửa:
     * - Trả về true nếu 9000 (Granted).
     * - Nếu SW=6982 (SW_SECURITY): thẻ có quyền nhưng khu vực nhạy cảm yêu cầu verify PIN trước.
     * - Nếu SW=6F20 (SW_ACCESS_DENIED): ném CardException từ chối.
     */
    public boolean checkAccess(int zoneBit, int requiredSensitivity) throws IOException, CardException {
        ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_CHECK_ACCESS,
                (byte) zoneBit, (byte) requiredSensitivity, null, null)
                .toBytes()));
        if (resp.isSuccess()) return true;
        if (resp.getStatusWord() == ApduConstants.SW_SECURITY) return false; // cần PIN
        throw new CardException("Từ chối truy cập", resp.getStatusWord());
    }

    // ---------------------------------------------------------
    // 5. Cấp phát thẻ (Personalization & Finalize)
    // ---------------------------------------------------------

    public CardInfo issueFullCard(CardProfile profile, byte[] faceEmbedding128, byte[] photoJpeg,
                                  char[] initialPin, long maxBalance, long maxPerTx)
            throws IOException, CardException {
        CardInfo current = readCardInfo();
        if (current.state() == ApduConstants.ST_BLANK) {
            byte[] pinB = toAscii(initialPin);
            try {
                ApduResponse initResp = new ApduResponse(transport.transmit(new ApduCommand(
                        ApduConstants.CLA_IDENCARD, ApduConstants.INS_INIT_CARD, (byte) 0, (byte) 0, pinB, null)
                        .toBytes()));
                if (!initResp.isSuccess()) {
                    throw new CardException("Khởi tạo thẻ trắng (INIT_CARD) thất bại", initResp.getStatusWord());
                }
            } finally {
                Arrays.fill(pinB, (byte) 0);
            }
            current = readCardInfo();
        } else if (current.state() == ApduConstants.ST_ISSUED) {
            adminAuth();
        }

        if (current.state() == ApduConstants.ST_PERSONALIZING) {
            setAdminPublicKey();
        }

        // Ghi hồ sơ 80 byte
        byte[] packed = new byte[ApduConstants.LEN_PROFILE];
        writeFixed(profile.empId(), packed, 0, ApduConstants.LEN_ID);
        writeFixed(profile.fullName(), packed, 8, ApduConstants.LEN_NAME);
        writeFixed(profile.dob(), packed, 40, ApduConstants.LEN_DOB);
        writeFixed(profile.department(), packed, 50, ApduConstants.LEN_DEPT);
        writeFixed(profile.position(), packed, 66, ApduConstants.LEN_POS);

        ApduResponse profResp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_UPDATE_IDENTITY,
                ApduConstants.FLD_ALL, (byte) 0, packed, null).toBytes()));
        if (!profResp.isSuccess()) {
            throw new CardException("Ghi hồ sơ nhân viên thất bại", profResp.getStatusWord());
        }

        // Quyền truy cập
        byte[] accessData = new byte[] {
                (byte) ((profile.accessMask() >> 8) & 0xFF),
                (byte) (profile.accessMask() & 0xFF),
                (byte) (profile.sensitivityLevel() & 0xFF)
        };
        ApduResponse accResp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_SET_ACCESS, (byte) 0, (byte) 0, accessData, null)
                .toBytes()));
        if (!accResp.isSuccess()) {
            throw new CardException("Ghi quyền truy cập thất bại", accResp.getStatusWord());
        }

        // Hạn mức ví
        if (maxBalance > 0 && maxPerTx > 0) {
            ByteBuffer lim = ByteBuffer.allocate(8);
            lim.putInt((int) maxBalance);
            lim.putInt((int) maxPerTx);
            ApduResponse limResp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_SET_LIMITS, (byte) 0, (byte) 0, lim.array(), null)
                    .toBytes()));
            if (!limResp.isSuccess()) {
                throw new CardException("Cấu hình hạn mức ví thất bại", limResp.getStatusWord());
            }
        }

        // Face embedding 128 byte
        if (faceEmbedding128 != null && faceEmbedding128.length == ApduConstants.LEN_FACE) {
            ApduResponse faceResp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_SET_FACE, (byte) 0, (byte) 0, faceEmbedding128, null)
                    .toBytes()));
            if (!faceResp.isSuccess()) {
                throw new CardException("Ghi Face Embedding thất bại", faceResp.getStatusWord());
            }
        }

        // Ảnh JPEG <= 8192 byte
        if (photoJpeg != null && photoJpeg.length > 0) {
            writePhoto(photoJpeg);
        }

        if (current.state() == ApduConstants.ST_PERSONALIZING) {
            ApduResponse finResp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_FINALIZE, (byte) 0, (byte) 0, null, null)
                    .toBytes()));
            if (!finResp.isSuccess()) {
                throw new CardException("Chốt thẻ (FINALIZE) thất bại", finResp.getStatusWord());
            }
        }
        return readCardInfo();
    }

    private void setAdminPublicKey() throws IOException, CardException {
        byte[] mod = adminKeyManager.getModulus128();
        ApduResponse modResp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_SET_ADMIN_KEY, (byte) 0, (byte) 0, mod, null)
                .toBytes()));
        if (!modResp.isSuccess()) {
            throw new CardException("Nạp Admin Modulus thất bại", modResp.getStatusWord());
        }
        byte[] exp = adminKeyManager.getExponentBytes();
        ApduResponse expResp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_SET_ADMIN_KEY, (byte) 1, (byte) 0, exp, null)
                .toBytes()));
        if (!expResp.isSuccess()) {
            throw new CardException("Nạp Admin Exponent thất bại", expResp.getStatusWord());
        }
    }

    private void writePhoto(byte[] jpegBytes) throws IOException, CardException {
        if (jpegBytes.length > ApduConstants.PHOTO_MAX) {
            throw new CardException("Ảnh vượt quá " + ApduConstants.PHOTO_MAX + " byte");
        }
        ByteBuffer lenBuf = ByteBuffer.allocate(2);
        lenBuf.putShort((short) jpegBytes.length);
        ApduResponse lenResp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_SET_PHOTO_LEN, (byte) 0, (byte) 0, lenBuf.array(), null)
                .toBytes()));
        if (!lenResp.isSuccess()) {
            throw new CardException("Thiết lập độ dài ảnh thất bại", lenResp.getStatusWord());
        }

        int offset = 0; // CHUNK_MAX = 240 là bội số của 16
        while (offset < jpegBytes.length) {
            int len = Math.min(ApduConstants.CHUNK_MAX, jpegBytes.length - offset);
            byte[] slice = Arrays.copyOfRange(jpegBytes, offset, offset + len);
            byte p1 = (byte) ((offset >> 8) & 0xFF);
            byte p2 = (byte) (offset & 0xFF);
            ApduResponse chunkResp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_SET_PHOTO, p1, p2, slice, null).toBytes()));
            if (!chunkResp.isSuccess()) {
                throw new CardException("Ghi khối ảnh thất bại tại offset " + offset, chunkResp.getStatusWord());
            }
            offset += len;
        }
    }

    // ---------------------------------------------------------
    // 6. Ví điện tử: Số dư, TOPUP (RSA Admin), DEBIT (RSA Receipt), Log
    // ---------------------------------------------------------

    public WalletBalance getBalance() throws IOException, CardException {
        ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_BALANCE, (byte) 0, (byte) 0, null, 15)
                .toBytes()));
        if (!resp.isSuccess()) {
            throw new CardException("Không đọc được số dư ví", resp.getStatusWord());
        }
        byte[] d = resp.getData();
        if (d.length < 15) {
            throw new CardException("Phản hồi GET_BALANCE không đủ 15 byte");
        }
        ByteBuffer bb = ByteBuffer.wrap(d);
        long bal = bb.getInt() & 0xFFFFFFFFL;
        int counter = bb.getShort() & 0xFFFF;
        int logCount = bb.get() & 0xFF;
        long maxBal = bb.getInt() & 0xFFFFFFFFL;
        long maxTx = bb.getInt() & 0xFFFFFFFFL;
        return new WalletBalance(bal, counter, logCount, maxBal, maxTx);
    }

    public WalletReceipt topup(int amount, byte[] storedCardPubKeyDer) throws IOException, CardException {
        WalletBalance bal = getBalance();
        int epochSec = (int) Instant.now().getEpochSecond();
        byte[] adminSig = adminKeyManager.signTopup(cardId, bal.txCounter(), amount, epochSec);

        ByteBuffer payload = ByteBuffer.allocate(8 + adminSig.length);
        payload.putInt(amount);
        payload.putInt(epochSec);
        payload.put(adminSig);

        ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                ApduConstants.CLA_IDENCARD, ApduConstants.INS_TOPUP, (byte) 0, (byte) 0, payload.array(), 134)
                .toBytes()));
        if (!resp.isSuccess()) {
            throw new CardException("Nạp tiền vào thẻ thất bại", resp.getStatusWord());
        }
        return parseSignedReceipt(ApduConstants.TX_TOPUP, "TOPUP", amount, new byte[8], epochSec, (short) 0,
                resp.getData(), storedCardPubKeyDer);
    }

    public WalletReceipt debit(int amount, short terminalId, byte[] storedCardPubKeyDer)
            throws IOException, CardException {
        WalletBalance before = getBalance();
        byte[] nonce = new byte[8];
        secureRandom.nextBytes(nonce);
        int epochSec = (int) Instant.now().getEpochSecond();

        ByteBuffer payload = ByteBuffer.allocate(18);
        payload.putInt(amount);
        payload.put(nonce);
        payload.putInt(epochSec);
        payload.putShort(terminalId);

        try {
            ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_DEBIT, (byte) 0, (byte) 0, payload.array(), 134)
                    .toBytes()));
            if (!resp.isSuccess()) {
                throw new CardException("Thanh toán DEBIT thất bại", resp.getStatusWord());
            }
            return parseSignedReceipt(ApduConstants.TX_DEBIT, "DEBIT", amount, nonce, epochSec, terminalId,
                    resp.getData(), storedCardPubKeyDer);
        } catch (IOException ioEx) {
            // Nếu mất kết nối giữa chừng sau commitTransaction(), đọc lại counter để đối chiếu
            try {
                transport.connect();
                selectAndReadInfo(this.selectedAid);
                WalletBalance after = getBalance();
                if (after.txCounter() > before.txCounter()) {
                    return new WalletReceipt("DEBIT", amount, after.balance(), after.txCounter(),
                            ApduConstants.toHex(nonce), true);
                }
            } catch (Exception ignored) {
            }
            throw ioEx;
        }
    }

    public List<CardTxLog> getTxLogs() throws IOException, CardException {
        WalletBalance wb = getBalance();
        List<CardTxLog> logs = new ArrayList<>(wb.logCount());
        for (int i = 0; i < wb.logCount(); i++) {
            ApduResponse resp = new ApduResponse(transport.transmit(new ApduCommand(
                    ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_TX_LOG, (byte) i, (byte) 0, null, 16)
                    .toBytes()));
            if (!resp.isSuccess()) break;
            byte[] d = resp.getData();
            if (d.length < 16) break;
            ByteBuffer bb = ByteBuffer.wrap(d);
            int counter = bb.getShort() & 0xFFFF;
            byte typeCode = bb.get();
            long amt = bb.getInt() & 0xFFFFFFFFL;
            long balAfter = bb.getInt() & 0xFFFFFFFFL;
            long ts = bb.getInt() & 0xFFFFFFFFL;
            int termId = bb.get() & 0xFF;
            logs.add(new CardTxLog(
                    i + 1,
                    counter,
                    typeCode == ApduConstants.TX_TOPUP ? "TOPUP" : "DEBIT",
                    amt,
                    balAfter,
                    Instant.ofEpochSecond(ts),
                    termId
            ));
        }
        return logs;
    }

    private WalletReceipt parseSignedReceipt(byte typeCode, String typeLabel, int amount, byte[] nonce8,
                                             int epochSec, short termId, byte[] d, byte[] pubKeyDer)
            throws CardException {
        if (d == null || d.length < 6) {
            throw new CardException("Biên lai từ thẻ không hợp lệ");
        }
        ByteBuffer bb = ByteBuffer.wrap(d);
        long newBal = bb.getInt() & 0xFFFFFFFFL;
        int counter = bb.getShort() & 0xFFFF;
        byte[] rsaSig = d.length > 6 ? Arrays.copyOfRange(d, 6, d.length) : new byte[0];

        boolean sigOk = authenticator.verifyReceiptSignature(
                pubKeyDer, cardId, nonce8, counter, typeCode, amount, newBal, epochSec, termId, rsaSig);
        if (!sigOk) {
            throw new CardException("Chữ ký RSA trên biên lai ví không hợp lệ!", ApduConstants.SW_BAD_SIG);
        }
        return new WalletReceipt(typeLabel, amount, newBal, counter, ApduConstants.toHex(nonce8), true);
    }

    private static byte[] toAscii(char[] chars) {
        byte[] b = new byte[chars.length];
        for (int i = 0; i < chars.length; i++) b[i] = (byte) chars[i];
        return b;
    }

    private static String extractFixed(byte[] d, int off, int len) {
        int end = off;
        for (int i = off; i < off + len && i < d.length; i++) {
            if (d[i] == 0) break;
            end = i + 1;
        }
        return new String(d, off, end - off, StandardCharsets.UTF_8).trim();
    }

    private static void writeFixed(String s, byte[] dest, int off, int len) {
        Arrays.fill(dest, off, off + len, (byte) 0);
        if (s == null || s.isEmpty()) return;
        byte[] b = s.trim().getBytes(StandardCharsets.UTF_8);
        System.arraycopy(b, 0, dest, off, Math.min(b.length, len));
    }
}
