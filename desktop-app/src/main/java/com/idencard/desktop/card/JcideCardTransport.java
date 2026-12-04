package com.idencard.desktop.card;

import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import javax.smartcardio.TerminalFactory;
import java.io.BufferedReader;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Tầng kết nối tới thẻ ảo JCIDE / jCardSim:
 * - JCIDE_VIRTUAL_READER: kết nối trực tiếp đầu đọc ảo của JCIDE (JAVACOS Virtual Contact Reader)
 * - JCARDSIM_LENGTH_PREFIX: kết nối jCardSim TCP Socket (port 9025, 2-byte length prefix)
 * - CARD_BRIDGE_HEX_LINE: kết nối Card Bridge TCP Socket (port 5050, chuỗi hex theo dòng)
 */
public class JcideCardTransport implements Closeable {

    static {
        System.setProperty("sun.security.smartcardio.t0GetResponse", "true");
        System.setProperty("sun.security.smartcardio.t1GetResponse", "true");
    }

    public enum ConnectionMode {
        JCIDE_VIRTUAL_READER("JCIDE Simulator (Virtual Reader)"),
        JCARDSIM_LENGTH_PREFIX("jCardSim Socket (9025)"),
        CARD_BRIDGE_HEX_LINE("Card Bridge (5050)");

        private final String label;

        ConnectionMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final String host;
    private final int port;
    private final ConnectionMode mode;

    // Socket fields
    private Socket socket;
    private DataInputStream binIn;
    private DataOutputStream binOut;
    private BufferedReader textIn;
    private PrintWriter textOut;

    // JCIDE Virtual Reader fields
    private CardTerminal virtualTerminal;
    private Card virtualCard;
    private CardChannel virtualChannel;
    private String connectedReaderName = "";

    public JcideCardTransport() {
        this("127.0.0.1", 9025, ConnectionMode.JCIDE_VIRTUAL_READER);
    }

    public JcideCardTransport(String host, int port, ConnectionMode mode) {
        this.host = host;
        this.port = port;
        this.mode = mode;
    }

    public synchronized void connect() throws IOException {
        close();
        if (mode == ConnectionMode.JCIDE_VIRTUAL_READER) {
            connectVirtualReader();
            return;
        }

        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 3000);
        socket.setSoTimeout(6000);

        if (mode == ConnectionMode.JCARDSIM_LENGTH_PREFIX) {
            binIn = new DataInputStream(socket.getInputStream());
            binOut = new DataOutputStream(socket.getOutputStream());
        } else {
            textIn = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            textOut = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
        }
    }

    private void connectVirtualReader() throws IOException {
        try {
            TerminalFactory tf = TerminalFactory.getDefault();
            List<CardTerminal> terminals = tf.terminals().list();
            if (terminals.isEmpty()) {
                throw new IOException("Không tìm thấy đầu đọc ảo JCIDE (JAVACOS Virtual Reader). Hãy mở JCIDE.");
            }
            CardTerminal chosen = null;
            for (CardTerminal t : terminals) {
                if (t.getName().toLowerCase().contains("javacos") && t.getName().toLowerCase().contains("contact ")) {
                    chosen = t;
                    break;
                }
            }
            if (chosen == null) {
                for (CardTerminal t : terminals) {
                    if (t.getName().toLowerCase().contains("javacos") || t.getName().toLowerCase().contains("virtual")) {
                        chosen = t;
                        break;
                    }
                }
            }
            if (chosen == null) {
                chosen = terminals.get(0);
            }
            if (!chosen.isCardPresent()) {
                throw new IOException("JCIDE chưa chạy (không có thẻ ảo trong " + chosen.getName() + "). Hãy nhấn Run trong JCIDE.");
            }
            this.virtualTerminal = chosen;
            this.virtualCard = connectWithFallbackProtocol(chosen);
            this.virtualChannel = virtualCard.getBasicChannel();
            this.connectedReaderName = chosen.getName();
        } catch (IOException e) {
            close();
            throw e;
        } catch (Exception e) {
            close();
            String detail = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
            if (detail != null && detail.contains("SCARD_E_SHARING_VIOLATION")) {
                throw new IOException(
                        "Đầu đọc ảo JCIDE đang bị JCOSPanel giữ khóa độc quyền (SCARD_E_SHARING_VIOLATION).\n"
                        + "→ Trong JCIDE, hãy bấm nút Disconnect ở cửa sổ JCOSPanel (giữ Simulator đang chạy) rồi bấm 'Quẹt thẻ' lại,\n"
                        + "→ Hoặc chọn 'jCardSim Socket (9025)' trên thanh tiêu đề để dùng với smartcard\\run-sim.ps1.",
                        e);
            }
            throw new IOException("Không kết nối được JCIDE Virtual Reader (" + detail + ")", e);
        }
    }

    private static Card connectWithFallbackProtocol(CardTerminal terminal) throws javax.smartcardio.CardException {
        try {
            return terminal.connect("*");
        } catch (javax.smartcardio.CardException ex) {
            try {
                return terminal.connect("T=1");
            } catch (javax.smartcardio.CardException ex2) {
                return terminal.connect("T=0");
            }
        }
    }

    public synchronized boolean isConnected() {
        if (mode == ConnectionMode.JCIDE_VIRTUAL_READER) {
            if (virtualTerminal == null || virtualCard == null || virtualChannel == null) {
                return false;
            }
            try {
                return virtualTerminal.isCardPresent();
            } catch (Exception e) {
                return false;
            }
        }
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    public synchronized byte[] transmit(byte[] capdu) throws IOException {
        if (!isConnected()) {
            throw new IOException("Mất kết nối tới thẻ ảo JCIDE (" + getEndpointLabel() + ")");
        }
        if (mode == ConnectionMode.JCIDE_VIRTUAL_READER) {
            try {
                ResponseAPDU resp = virtualChannel.transmit(new CommandAPDU(capdu));
                return resp.getBytes();
            } catch (Exception e) {
                throw new IOException("Lỗi truyền APDU tới JCIDE: " + e.getMessage(), e);
            }
        }
        if (mode == ConnectionMode.JCARDSIM_LENGTH_PREFIX) {
            binOut.writeShort(capdu.length);
            binOut.write(capdu);
            binOut.flush();

            int len = binIn.readUnsignedShort();
            if (len < 2 || len > 65535) {
                throw new IOException("Phản hồi R-APDU không hợp lệ từ thẻ ảo: len=" + len);
            }
            byte[] rapdu = new byte[len];
            binIn.readFully(rapdu);
            return rapdu;
        }

        textOut.println(ApduConstants.toHex(capdu));
        String line = textIn.readLine();
        if (line == null) {
            throw new IOException("Card Bridge đã đóng kết nối");
        }
        return ApduConstants.fromHex(line);
    }

    public synchronized void reset() throws IOException {
        if (mode == ConnectionMode.CARD_BRIDGE_HEX_LINE && isConnected()) {
            textOut.println("RESET");
            String ack = textIn.readLine();
            if (ack == null) {
                throw new IOException("Không nhận được phản hồi RESET từ Card Bridge");
            }
            return;
        }
        connect();
    }

    public String getEndpointLabel() {
        if (mode == ConnectionMode.JCIDE_VIRTUAL_READER) {
            return connectedReaderName.isEmpty() ? "JCIDE Virtual Reader" : connectedReaderName;
        }
        return host + ":" + port;
    }

    public ConnectionMode getMode() {
        return mode;
    }

    @Override
    public synchronized void close() throws IOException {
        if (virtualCard != null) {
            try {
                virtualCard.disconnect(false);
            } catch (Exception ignored) {
            }
            virtualCard = null;
            virtualChannel = null;
            virtualTerminal = null;
            connectedReaderName = "";
        }
        if (socket != null) {
            try {
                socket.close();
            } finally {
                socket = null;
                binIn = null;
                binOut = null;
                textIn = null;
                textOut = null;
            }
        }
    }
}
