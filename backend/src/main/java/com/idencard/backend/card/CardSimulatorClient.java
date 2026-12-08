package com.idencard.backend.card;

import com.idencard.protocol.ApduConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Connects to JavaCard Simulator on TCP (default localhost:9025) using length-prefixed APDUs,
 * with optional in-memory Virtual Card fallback when simulator is offline.
 */
@Component
public class CardSimulatorClient {

    private static final byte[] CARD_SECRET = "IDENCARD-SECRET1".getBytes(StandardCharsets.UTF_8);

    @Value("${idencard.simulator.host:localhost}")
    private String host;

    @Value("${idencard.simulator.port:9025}")
    private int port;

    @Value("${idencard.simulator.fallback-virtual:true}")
    private boolean fallbackVirtual;

    private final Map<String, VirtualCardState> virtualCards = new ConcurrentHashMap<>();

    public record CardInfoResult(int triesRemaining, boolean pinValidated, String serial, String mode) {}
    public record BalanceResult(int balance, int txCounter, String mode) {}
    public record DebitResult(int newBalance, int txCounter, String macHex, String mode) {}
    public record ChallengeResult(String serial, String macHex, boolean verified, String mode) {}
    public record SimulatorStatus(boolean connected, String host, int port, String mode) {}

    private static class VirtualCardState {
        String pin = "1234";
        int triesRemaining = 5;
        boolean pinValidated = false;
        String identityPayload = "";
        int balance = 0;
        int txCounter = 0;
    }

    public SimulatorStatus checkStatus() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 400);
            return new SimulatorStatus(true, host, port, "SIMULATOR");
        } catch (Exception e) {
            return new SimulatorStatus(false, host, port, fallbackVirtual ? "VIRTUAL_FALLBACK" : "OFFLINE");
        }
    }

    public CardInfoResult getCardInfo(String cardSerial) {
        try {
            byte[] resp = transmitWithSelect(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_CARD_INFO, null));
            assertSwOk(resp, "GET_CARD_INFO");
            int tries = resp[0] & 0xFF;
            boolean validated = resp[1] == 0x01;
            int serialLen = resp[2] & 0xFF;
            String serial = new String(resp, 3, serialLen, StandardCharsets.UTF_8);
            return new CardInfoResult(tries, validated, serial, "SIMULATOR");
        } catch (SimulatorUnavailableException ex) {
            VirtualCardState vc = getVirtual(cardSerial);
            return new CardInfoResult(vc.triesRemaining, vc.pinValidated, cardSerial, "VIRTUAL");
        }
    }

    public void personalizeCard(String cardSerial, String identityPayload) {
        byte[] data = identityPayload.getBytes(StandardCharsets.UTF_8);
        try {
            byte[] resp = transmitWithSelect(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_SET_IDENTITY, data));
            assertSwOk(resp, "SET_IDENTITY");
        } catch (SimulatorUnavailableException ex) {
            getVirtual(cardSerial).identityPayload = identityPayload;
        }
    }

    public String getIdentity(String cardSerial, String pin) {
        try {
            return executeWithPin(pin, channel -> {
                byte[] resp = channel.send(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_IDENTITY, null));
                assertSwOk(resp, "GET_IDENTITY");
                return new String(resp, 0, resp.length - 2, StandardCharsets.UTF_8);
            });
        } catch (SimulatorUnavailableException ex) {
            VirtualCardState vc = getVirtual(cardSerial);
            verifyVirtualPin(vc, pin);
            return vc.identityPayload;
        }
    }

    public void updatePin(String cardSerial, String oldPin, String newPin) {
        try {
            executeWithPin(oldPin, channel -> {
                byte[] resp = channel.send(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_UPDATE_PIN, newPin.getBytes(StandardCharsets.UTF_8)));
                assertSwOk(resp, "UPDATE_PIN");
                return null;
            });
        } catch (SimulatorUnavailableException ex) {
            VirtualCardState vc = getVirtual(cardSerial);
            verifyVirtualPin(vc, oldPin);
            vc.pin = newPin;
        }
    }

    public void unblockPin(String cardSerial, String newPin) {
        try {
            byte[] resp = transmitWithSelect(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_UNBLOCK_PIN, newPin.getBytes(StandardCharsets.UTF_8)));
            assertSwOk(resp, "UNBLOCK_PIN");
        } catch (SimulatorUnavailableException ex) {
            VirtualCardState vc = getVirtual(cardSerial);
            vc.triesRemaining = 5;
            vc.pin = newPin;
        }
    }

    public BalanceResult getBalance(String cardSerial) {
        try {
            byte[] resp = transmitWithSelect(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_GET_BALANCE, null));
            assertSwOk(resp, "GET_BALANCE");
            ByteBuffer bb = ByteBuffer.wrap(resp);
            return new BalanceResult(bb.getInt(), bb.getInt(), "SIMULATOR");
        } catch (SimulatorUnavailableException ex) {
            VirtualCardState vc = getVirtual(cardSerial);
            return new BalanceResult(vc.balance, vc.txCounter, "VIRTUAL");
        }
    }

    public BalanceResult creditWallet(String cardSerial, int amount) {
        byte[] amtBytes = ByteBuffer.allocate(4).putInt(amount).array();
        try {
            byte[] resp = transmitWithSelect(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_CREDIT_WALLET, amtBytes));
            assertSwOk(resp, "CREDIT_WALLET");
            ByteBuffer bb = ByteBuffer.wrap(resp);
            return new BalanceResult(bb.getInt(), bb.getInt(), "SIMULATOR");
        } catch (SimulatorUnavailableException ex) {
            VirtualCardState vc = getVirtual(cardSerial);
            vc.balance += amount;
            vc.txCounter++;
            return new BalanceResult(vc.balance, vc.txCounter, "VIRTUAL");
        }
    }

    public DebitResult debitWallet(String cardSerial, String pin, int amount) {
        byte[] amtBytes = ByteBuffer.allocate(4).putInt(amount).array();
        try {
            return executeWithPin(pin, channel -> {
                byte[] resp = channel.send(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_DEBIT_WALLET, amtBytes));
                assertSwOk(resp, "DEBIT_WALLET");
                ByteBuffer bb = ByteBuffer.wrap(resp);
                int newBal = bb.getInt();
                int counter = bb.getInt();
                byte[] mac = new byte[32];
                bb.get(mac);
                return new DebitResult(newBal, counter, bytesToHex(mac), "SIMULATOR");
            });
        } catch (SimulatorUnavailableException ex) {
            VirtualCardState vc = getVirtual(cardSerial);
            verifyVirtualPin(vc, pin);
            if (vc.balance < amount) {
                throw new IllegalArgumentException("Số dư trên thẻ không đủ");
            }
            vc.balance -= amount;
            vc.txCounter++;
            byte[] mac = computeDebitMac(cardSerial, vc.balance, vc.txCounter);
            return new DebitResult(vc.balance, vc.txCounter, bytesToHex(mac), "VIRTUAL");
        }
    }

    public ChallengeResult challengeAuth(String cardSerial, byte[] challenge) {
        try {
            byte[] resp = transmitWithSelect(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_CHALLENGE_AUTH, challenge));
            assertSwOk(resp, "CHALLENGE_AUTH");
            int serialLen = resp[0] & 0xFF;
            String serial = new String(resp, 1, serialLen, StandardCharsets.UTF_8);
            byte[] cardMac = Arrays.copyOfRange(resp, 1 + serialLen, 1 + serialLen + 32);
            byte[] expectedMac = computeChallengeMac(challenge, serial);
            boolean ok = Arrays.equals(cardMac, expectedMac);
            return new ChallengeResult(serial, bytesToHex(cardMac), ok, "SIMULATOR");
        } catch (SimulatorUnavailableException ex) {
            byte[] mac = computeChallengeMac(challenge, cardSerial);
            return new ChallengeResult(cardSerial, bytesToHex(mac), true, "VIRTUAL");
        }
    }

    public boolean verifyDebitMac(String cardSerial, int balanceAfter, int txCounter, String macHex) {
        if (macHex == null || macHex.isBlank()) return false;
        String expected = bytesToHex(computeDebitMac(cardSerial, balanceAfter, txCounter));
        return expected.equalsIgnoreCase(macHex);
    }

    public void seedVirtualBalance(String cardSerial, int balance, int txCounter) {
        VirtualCardState vc = getVirtual(cardSerial);
        vc.balance = balance;
        vc.txCounter = txCounter;
    }

    private VirtualCardState getVirtual(String cardSerial) {
        return virtualCards.computeIfAbsent(cardSerial, k -> new VirtualCardState());
    }

    private void verifyVirtualPin(VirtualCardState vc, String pin) {
        if (vc.triesRemaining <= 0) {
            throw new IllegalArgumentException("Thẻ đã bị khóa do nhập sai PIN quá số lần quy định");
        }
        if (!vc.pin.equals(pin)) {
            vc.triesRemaining--;
            throw new IllegalArgumentException("Sai mã PIN. Còn lại " + vc.triesRemaining + " lần thử");
        }
        vc.triesRemaining = 5;
        vc.pinValidated = true;
    }

    private byte[] computeDebitMac(String serial, int balance, int counter) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(serial.getBytes(StandardCharsets.UTF_8));
            md.update(ByteBuffer.allocate(8).putInt(balance).putInt(counter).array());
            md.update(CARD_SECRET);
            return md.digest();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] computeChallengeMac(byte[] challenge, String serial) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(challenge);
            md.update(serial.getBytes(StandardCharsets.UTF_8));
            md.update(CARD_SECRET);
            return md.digest();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @FunctionalInterface
    private interface SessionAction<T> {
        T execute(CardSession session) throws Exception;
    }

    private interface CardSession {
        byte[] send(byte[] apdu) throws Exception;
    }

    private <T> T executeWithPin(String pin, SessionAction<T> action) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 500);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            CardSession session = apdu -> sendRaw(in, out, apdu);

            byte[] sel = session.send(buildApdu(ApduConstants.CLA_ISO7816, ApduConstants.INS_SELECT, ApduConstants.IDENCARD_AID));
            assertSwOk(sel, "SELECT");

            byte[] ver = session.send(buildApdu(ApduConstants.CLA_IDENCARD, ApduConstants.INS_VERIFY_PIN, pin.getBytes(StandardCharsets.UTF_8)));
            assertSwOk(ver, "VERIFY_PIN");

            return action.execute(session);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            if (fallbackVirtual) {
                throw new SimulatorUnavailableException(e);
            }
            throw new IllegalStateException("Không kết nối được tới Card Simulator: " + e.getMessage(), e);
        }
    }

    private byte[] transmitWithSelect(byte[] apdu) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 500);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            byte[] sel = sendRaw(in, out, buildApdu(ApduConstants.CLA_ISO7816, ApduConstants.INS_SELECT, ApduConstants.IDENCARD_AID));
            assertSwOk(sel, "SELECT");
            return sendRaw(in, out, apdu);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            if (fallbackVirtual) {
                throw new SimulatorUnavailableException(e);
            }
            throw new IllegalStateException("Không kết nối được tới Card Simulator: " + e.getMessage(), e);
        }
    }

    private byte[] sendRaw(DataInputStream in, DataOutputStream out, byte[] apdu) throws Exception {
        out.writeShort(apdu.length);
        out.write(apdu);
        out.flush();
        int len = in.readUnsignedShort();
        byte[] resp = new byte[len];
        in.readFully(resp);
        return resp;
    }

    private byte[] buildApdu(byte cla, byte ins, byte[] data) {
        int dataLen = data == null ? 0 : data.length;
        ByteBuffer bb = ByteBuffer.allocate(dataLen > 0 ? 5 + dataLen : 4);
        bb.put(cla).put(ins).put((byte) 0x00).put((byte) 0x00);
        if (dataLen > 0) {
            bb.put((byte) dataLen);
            bb.put(data);
        }
        return bb.array();
    }

    private void assertSwOk(byte[] resp, String op) {
        if (resp == null || resp.length < 2) {
            throw new IllegalStateException("Phản hồi APDU không hợp lệ cho " + op);
        }
        int sw1 = resp[resp.length - 2] & 0xFF;
        int sw2 = resp[resp.length - 1] & 0xFF;
        int sw = (sw1 << 8) | sw2;
        if (sw == 0x9000) return;
        if ((sw & 0xFFF0) == 0x63C0) {
            int tries = sw & 0x0F;
            throw new IllegalArgumentException("Sai mã PIN. Còn lại " + tries + " lần thử");
        }
        if (sw == 0x6983) {
            throw new IllegalArgumentException("Thẻ đã bị khóa PIN (0x6983)");
        }
        if (sw == 0x6984) {
            throw new IllegalArgumentException("Số dư trên thẻ không đủ (0x6984)");
        }
        if (sw == 0x6982) {
            throw new IllegalArgumentException("Chưa xác thực mã PIN (0x6982)");
        }
        throw new IllegalStateException(String.format("Lỗi APDU %s: SW=%04X", op, sw));
    }

    private String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }

    private static class SimulatorUnavailableException extends RuntimeException {
        SimulatorUnavailableException(Throwable cause) {
            super(cause);
        }
    }
}
