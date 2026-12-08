package com.idencard.backend.service;

import com.idencard.backend.card.CardSimulatorClient;
import com.idencard.backend.domain.entity.SmartCard;
import com.idencard.backend.domain.entity.TopupRequest;
import com.idencard.backend.domain.entity.WalletTransaction;
import com.idencard.backend.repository.SmartCardRepository;
import com.idencard.backend.repository.TopupRequestRepository;
import com.idencard.backend.repository.WalletTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class WalletService {

    private final SmartCardRepository cardRepository;
    private final WalletTransactionRepository txRepository;
    private final TopupRequestRepository topupRequestRepository;
    private final CardSimulatorClient simulatorClient;

    public WalletService(
            SmartCardRepository cardRepository,
            WalletTransactionRepository txRepository,
            TopupRequestRepository topupRequestRepository,
            CardSimulatorClient simulatorClient) {
        this.cardRepository = cardRepository;
        this.txRepository = txRepository;
        this.topupRequestRepository = topupRequestRepository;
        this.simulatorClient = simulatorClient;
    }

    public record WalletBalanceView(
            String cardSerial,
            int backendBalance,
            int onCardBalance,
            int onCardTxCounter,
            String cardMode
    ) {}

    public record OfflinePaymentItem(
            String clientTxId,
            String cardSerial,
            int amount,
            int balanceAfter,
            int cardTxCounter,
            String macHex,
            String description,
            String createdAtIso
    ) {}

    public record OfflineSyncResult(int syncedCount, int skippedCount, List<String> errors) {}

    public WalletBalanceView getBalanceView(Long employeeId) {
        SmartCard card = cardRepository.findByEmployeeId(employeeId)
                .orElseThrow(() -> new IllegalArgumentException("Nhân viên chưa có thẻ"));
        simulatorClient.seedVirtualBalance(card.getCardSerial(), card.getWalletBalance(), card.getTxCounter());
        CardSimulatorClient.BalanceResult onCard = simulatorClient.getBalance(card.getCardSerial());
        return new WalletBalanceView(
                card.getCardSerial(),
                card.getWalletBalance(),
                onCard.balance(),
                onCard.txCounter(),
                onCard.mode()
        );
    }

    @Transactional
    public WalletTransaction adminTopup(String cardSerial, int amount, String note) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Số tiền nạp phải lớn hơn 0");
        }
        SmartCard card = cardRepository.findByCardSerial(cardSerial)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thẻ: " + cardSerial));

        simulatorClient.seedVirtualBalance(card.getCardSerial(), card.getWalletBalance(), card.getTxCounter());
        CardSimulatorClient.BalanceResult res = simulatorClient.creditWallet(card.getCardSerial(), amount);

        card.setWalletBalance(res.balance());
        card.setTxCounter(res.txCounter());
        card.setLastSyncedAt(Instant.now());
        cardRepository.save(card);

        WalletTransaction tx = new WalletTransaction();
        tx.setCardSerial(card.getCardSerial());
        tx.setEmployeeId(card.getEmployeeId());
        tx.setType("TOPUP");
        tx.setAmount(amount);
        tx.setBalanceAfter(res.balance());
        tx.setCardTxCounter(res.txCounter());
        tx.setDescription(note != null && !note.isBlank() ? note : "Admin nạp tiền vào thẻ");
        tx.setStatus("COMPLETED");
        tx.setSyncedAt(Instant.now());
        return txRepository.save(tx);
    }

    @Transactional
    public TopupRequest createTopupRequest(Long employeeId, int amount, String note) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Số tiền yêu cầu phải lớn hơn 0");
        }
        SmartCard card = cardRepository.findByEmployeeId(employeeId)
                .orElseThrow(() -> new IllegalArgumentException("Nhân viên chưa có thẻ"));
        TopupRequest req = new TopupRequest();
        req.setEmployeeId(employeeId);
        req.setCardSerial(card.getCardSerial());
        req.setAmount(amount);
        req.setNote(note);
        req.setStatus("PENDING");
        return topupRequestRepository.save(req);
    }

    @Transactional
    public TopupRequest processTopupRequest(Long requestId, boolean approve, String adminUsername) {
        TopupRequest req = topupRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy yêu cầu nạp tiền"));
        if (!"PENDING".equals(req.getStatus())) {
            throw new IllegalStateException("Yêu cầu đã được xử lý trước đó");
        }
        if (approve) {
            adminTopup(req.getCardSerial(), req.getAmount(), "Duyệt yêu cầu nạp #" + req.getId());
            req.setStatus("APPROVED");
        } else {
            req.setStatus("REJECTED");
        }
        req.setProcessedAt(Instant.now());
        req.setProcessedBy(adminUsername);
        return topupRequestRepository.save(req);
    }

    @Transactional
    public WalletTransaction payOnCard(String cardSerial, String pin, int amount, String description) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Số tiền thanh toán phải lớn hơn 0");
        }
        SmartCard card = cardRepository.findByCardSerial(cardSerial)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thẻ: " + cardSerial));
        if (!"ACTIVE".equals(card.getStatus())) {
            throw new IllegalStateException("Thẻ đang bị khóa hoặc không hoạt động");
        }

        simulatorClient.seedVirtualBalance(card.getCardSerial(), card.getWalletBalance(), card.getTxCounter());
        CardSimulatorClient.DebitResult debit = simulatorClient.debitWallet(card.getCardSerial(), pin, amount);

        card.setWalletBalance(debit.newBalance());
        card.setTxCounter(debit.txCounter());
        card.setLastSyncedAt(Instant.now());
        cardRepository.save(card);

        WalletTransaction tx = new WalletTransaction();
        tx.setCardSerial(card.getCardSerial());
        tx.setEmployeeId(card.getEmployeeId());
        tx.setType("PAYMENT");
        tx.setAmount(amount);
        tx.setBalanceAfter(debit.newBalance());
        tx.setCardTxCounter(debit.txCounter());
        tx.setMacHex(debit.macHex());
        tx.setDescription(description);
        tx.setStatus("COMPLETED");
        tx.setSyncedAt(Instant.now());
        return txRepository.save(tx);
    }

    @Transactional
    public OfflineSyncResult syncOfflineTransactions(List<OfflinePaymentItem> items) {
        int synced = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();

        for (OfflinePaymentItem item : items) {
            if (item.clientTxId() != null && txRepository.existsByClientTxId(item.clientTxId())) {
                skipped++;
                continue;
            }
            SmartCard card = cardRepository.findByCardSerial(item.cardSerial()).orElse(null);
            if (card == null) {
                errors.add("Không tìm thấy thẻ " + item.cardSerial());
                continue;
            }
            boolean macOk = simulatorClient.verifyDebitMac(
                    item.cardSerial(), item.balanceAfter(), item.cardTxCounter(), item.macHex());
            if (!macOk) {
                errors.add("Chữ ký MAC không hợp lệ cho giao dịch " + item.clientTxId());
                continue;
            }

            if (item.cardTxCounter() > card.getTxCounter()) {
                card.setWalletBalance(item.balanceAfter());
                card.setTxCounter(item.cardTxCounter());
                card.setLastSyncedAt(Instant.now());
                cardRepository.save(card);
                simulatorClient.seedVirtualBalance(card.getCardSerial(), card.getWalletBalance(), card.getTxCounter());
            }

            WalletTransaction tx = new WalletTransaction();
            tx.setClientTxId(item.clientTxId());
            tx.setCardSerial(card.getCardSerial());
            tx.setEmployeeId(card.getEmployeeId());
            tx.setType("OFFLINE_PAYMENT");
            tx.setAmount(item.amount());
            tx.setBalanceAfter(item.balanceAfter());
            tx.setCardTxCounter(item.cardTxCounter());
            tx.setMacHex(item.macHex());
            tx.setDescription(item.description() + " [Đồng bộ Offline]");
            tx.setStatus("SYNCED");
            tx.setCreatedAt(item.createdAtIso() != null ? Instant.parse(item.createdAtIso()) : Instant.now());
            tx.setSyncedAt(Instant.now());
            txRepository.save(tx);
            synced++;
        }
        return new OfflineSyncResult(synced, skipped, errors);
    }

    public List<WalletTransaction> getEmployeeTransactions(Long employeeId) {
        return txRepository.findByEmployeeIdOrderByCreatedAtDesc(employeeId);
    }

    public List<WalletTransaction> getAllTransactions() {
        return txRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<TopupRequest> getEmployeeTopupRequests(Long employeeId) {
        return topupRequestRepository.findByEmployeeIdOrderByCreatedAtDesc(employeeId);
    }

    public List<TopupRequest> getAllTopupRequests() {
        return topupRequestRepository.findAllByOrderByCreatedAtDesc();
    }
}
