package com.idencard.backend.service;

import com.idencard.backend.card.CardSimulatorClient;
import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.domain.entity.SmartCard;
import com.idencard.backend.repository.EmployeeRepository;
import com.idencard.backend.repository.SmartCardRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class CardService {

    private final SmartCardRepository cardRepository;
    private final EmployeeRepository employeeRepository;
    private final CardSimulatorClient simulatorClient;

    public CardService(
            SmartCardRepository cardRepository,
            EmployeeRepository employeeRepository,
            CardSimulatorClient simulatorClient) {
        this.cardRepository = cardRepository;
        this.employeeRepository = employeeRepository;
        this.simulatorClient = simulatorClient;
    }

    public List<SmartCard> findAll() {
        return cardRepository.findAll();
    }

    public SmartCard findByEmployeeId(Long employeeId) {
        return cardRepository.findByEmployeeId(employeeId)
                .orElseThrow(() -> new IllegalArgumentException("Nhân viên chưa được cấp thẻ"));
    }

    public SmartCard findBySerial(String serial) {
        return cardRepository.findByCardSerial(serial)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thẻ: " + serial));
    }

    @Transactional
    public SmartCard issueOrPersonalizeCard(Long employeeId, String cardSerial) {
        Employee emp = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy nhân viên"));

        SmartCard card = cardRepository.findByEmployeeId(employeeId).orElseGet(() -> {
            SmartCard c = new SmartCard();
            c.setEmployeeId(employeeId);
            c.setCardSerial(cardSerial);
            return c;
        });

        if (cardSerial != null && !cardSerial.isBlank()) {
            card.setCardSerial(cardSerial.trim());
        }

        String payload = buildOnCardIdentityPayload(emp);
        simulatorClient.personalizeCard(card.getCardSerial(), payload);
        simulatorClient.seedVirtualBalance(card.getCardSerial(), card.getWalletBalance(), card.getTxCounter());

        card.setLastSyncedAt(Instant.now());
        return cardRepository.save(card);
    }

    public String readOnCardIdentity(String cardSerial, String pin) {
        return simulatorClient.getIdentity(cardSerial, pin);
    }

    public CardSimulatorClient.CardInfoResult readCardInfo(String cardSerial) {
        return simulatorClient.getCardInfo(cardSerial);
    }

    @Transactional
    public void updatePin(String cardSerial, String oldPin, String newPin) {
        simulatorClient.updatePin(cardSerial, oldPin, newPin);
    }

    @Transactional
    public SmartCard unblockAndResetPin(String cardSerial, String newPin) {
        SmartCard card = findBySerial(cardSerial);
        simulatorClient.unblockPin(cardSerial, newPin);
        card.setPinTriesRemaining(5);
        card.setStatus("ACTIVE");
        return cardRepository.save(card);
    }

    @Transactional
    public SmartCard updateStatus(String cardSerial, String status) {
        SmartCard card = findBySerial(cardSerial);
        card.setStatus(status);
        return cardRepository.save(card);
    }

    public String buildOnCardIdentityPayload(Employee emp) {
        String hash = emp.getPhotoHash() == null ? "none" : emp.getPhotoHash();
        return String.join("|",
                emp.getEmpCode(),
                emp.getFullName(),
                emp.getDateOfBirth(),
                emp.getDepartment(),
                String.valueOf(emp.getAccessMask()),
                hash
        );
    }
}
