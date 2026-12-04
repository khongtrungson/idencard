package com.idencard.desktop.card;

/**
 * Hằng số APDU đồng bộ 1-1 với IdenCardApplet.java (AID: F00000000101020304).
 */
public final class ApduConstants {

    private ApduConstants() {}

    public static final byte[] IDENCARD_AID = new byte[] {
            (byte) 0xF0, 0x00, 0x00, 0x00, 0x01, 0x01, 0x02, 0x03, 0x04
    };

    // AID mặc định của project JCIDE (D:\SmartCard\IdenCard)
    public static final byte[] JCIDE_DEFAULT_AID = new byte[] {
            0x11, 0x22, 0x33, 0x44, 0x55, 0x00
    };

    public static final byte CLA_ISO = (byte) 0x00;
    public static final byte CLA_IDENCARD = (byte) 0x80;

    // Lệnh ISO & IdenCardApplet
    public static final byte INS_SELECT          = (byte) 0xA4;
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

    // Trạng thái thẻ
    public static final byte ST_BLANK         = 0;
    public static final byte ST_PERSONALIZING = 1;
    public static final byte ST_ISSUED        = 2;

    // Mã trường UPDATE_IDENTITY (P1)
    public static final byte FLD_ALL  = 0;
    public static final byte FLD_ID   = 1;
    public static final byte FLD_NAME = 2;
    public static final byte FLD_DOB  = 3;
    public static final byte FLD_DEPT = 4;
    public static final byte FLD_POS  = 5;

    // Độ dài trường
    public static final int LEN_ID      = 8;
    public static final int LEN_NAME    = 32;
    public static final int LEN_DOB     = 10;
    public static final int LEN_DEPT    = 16;
    public static final int LEN_POS     = 16;
    public static final int LEN_PROFILE = 96;
    public static final int LEN_FACE    = 128;
    public static final int PHOTO_MAX   = 8192;
    public static final int CHUNK_MAX   = 240;

    // Tiền tố thông điệp ký RSA
    public static final byte MSG_CARD_AUTH  = (byte) 'A';
    public static final byte MSG_ADMIN_AUTH = (byte) 'M';
    public static final byte MSG_TOPUP      = (byte) 'T';
    public static final byte MSG_RECEIPT    = (byte) 'R';

    public static final byte TX_TOPUP = 1;
    public static final byte TX_DEBIT = 2;

    // Status Words
    public static final short SW_SUCCESS       = (short) 0x9000;
    public static final short SW_SECURITY      = (short) 0x6982;
    public static final short SW_PIN_BLOCKED   = (short) 0x6983;
    public static final short SW_BAD_STATE     = (short) 0x6985;
    public static final short SW_WRONG_DATA    = (short) 0x6A80;
    public static final short SW_NO_SPACE      = (short) 0x6A84;
    public static final short SW_BAD_P1P2      = (short) 0x6A86;
    public static final short SW_NOT_FOUND     = (short) 0x6A88;
    public static final short SW_CLA_NOT_SUPP  = (short) 0x6E00;
    public static final short SW_INSUFFICIENT  = (short) 0x6F10;
    public static final short SW_LIMIT         = (short) 0x6F11;
    public static final short SW_BAD_SIG       = (short) 0x6F12;
    public static final short SW_COUNTER_FULL  = (short) 0x6F13;
    public static final short SW_ACCESS_DENIED = (short) 0x6F20;

    public static String describeSw(short sw) {
        int code = sw & 0xFFFF;
        if (code == 0x9000) return "Thành công";
        if ((code & 0xFFF0) == 0x63C0) {
            return "Sai mã PIN — còn " + (code & 0x0F) + " lần thử";
        }
        return switch (code) {
            case 0x6700 -> "Sai độ dài dữ liệu APDU";
            case 0x6982 -> "Chưa xác thực PIN hoặc quyền Admin";
            case 0x6983 -> "Thẻ đã bị khóa (nhập sai PIN quá 3 lần)";
            case 0x6985 -> "Thẻ chưa được khởi tạo";
            case 0x6A80 -> "Dữ liệu không hợp lệ";
            case 0x6A82 -> "Không tìm thấy Applet";
            case 0x6A84 -> "Không đủ bộ nhớ trên thẻ";
            case 0x6A86 -> "Sai tham số P1/P2";
            case 0x6A88 -> "Chưa có dữ liệu trên thẻ";
            case 0x6D00 -> "Lệnh INS không được hỗ trợ";
            case 0x6E00 -> "CLA không được hỗ trợ";
            case 0x6F10 -> "Số dư ví trên thẻ không đủ";
            case 0x6F11 -> "Vượt hạn mức ví hoặc hạn mức mỗi giao dịch";
            case 0x6F12 -> "Chữ ký RSA không hợp lệ";
            case 0x6F13 -> "Bộ đếm giao dịch đã đầy";
            case 0x6F20 -> "Từ chối quyền truy cập khu vực";
            default -> String.format("Lỗi thẻ (SW=%04X)", code);
        };
    }

    public static String stateName(byte state) {
        return switch (state) {
            case ST_BLANK -> "THẺ TRẮNG";
            case ST_PERSONALIZING -> "ĐANG CẤP PHÁT";
            case ST_ISSUED -> "ĐÃ PHÁT HÀNH";
            default -> "KHÔNG XÁC ĐỊNH (" + state + ")";
        };
    }

    public static String toHex(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return "";
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.toString();
    }

    public static byte[] fromHex(String hex) {
        String clean = hex == null ? "" : hex.replaceAll("[\\s:_-]+", "");
        if ((clean.length() & 1) != 0) {
            throw new IllegalArgumentException("Chuỗi hex phải có độ dài chẵn");
        }
        byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(clean.charAt(i * 2), 16);
            int lo = Character.digit(clean.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) throw new IllegalArgumentException("Ký tự hex không hợp lệ");
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
