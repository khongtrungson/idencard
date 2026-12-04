package com.idencard.desktop.card;

/**
 * Ngoại lệ khi giao tiếp với thẻ ảo JCIDE hoặc khi thẻ trả về mã lỗi SW != 9000.
 */
public class CardException extends Exception {

    private final short statusWord;
    private final boolean hasStatusWord;

    public CardException(String message) {
        super(message);
        this.statusWord = 0;
        this.hasStatusWord = false;
    }

    public CardException(String message, short statusWord) {
        super(String.format("%s (%s - SW=%04X)", message, ApduConstants.describeSw(statusWord), statusWord & 0xFFFF));
        this.statusWord = statusWord;
        this.hasStatusWord = true;
    }

    public short getStatusWord() {
        return statusWord;
    }

    public boolean hasStatusWord() {
        return hasStatusWord;
    }
}
