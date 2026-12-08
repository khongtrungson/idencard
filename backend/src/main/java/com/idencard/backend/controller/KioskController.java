package com.idencard.backend.controller;

import com.idencard.backend.card.CardSimulatorClient;
import com.idencard.backend.domain.entity.AccessLog;
import com.idencard.backend.domain.entity.AccessZone;
import com.idencard.backend.domain.entity.CanteenItem;
import com.idencard.backend.domain.entity.SmartCard;
import com.idencard.backend.domain.entity.WalletTransaction;
import com.idencard.backend.repository.CanteenItemRepository;
import com.idencard.backend.repository.EmployeeRepository;
import com.idencard.backend.repository.SmartCardRepository;
import com.idencard.backend.service.AccessControlService;
import com.idencard.backend.service.AttendanceService;
import com.idencard.backend.service.WalletService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/kiosk")
public class KioskController {

    private final AttendanceService attendanceService;
    private final AccessControlService accessService;
    private final WalletService walletService;
    private final CardSimulatorClient simulatorClient;
    private final SmartCardRepository cardRepository;
    private final EmployeeRepository employeeRepository;
    private final CanteenItemRepository canteenItemRepository;

    public KioskController(
            AttendanceService attendanceService,
            AccessControlService accessService,
            WalletService walletService,
            CardSimulatorClient simulatorClient,
            SmartCardRepository cardRepository,
            EmployeeRepository employeeRepository,
            CanteenItemRepository canteenItemRepository) {
        this.attendanceService = attendanceService;
        this.accessService = accessService;
        this.walletService = walletService;
        this.simulatorClient = simulatorClient;
        this.cardRepository = cardRepository;
        this.employeeRepository = employeeRepository;
        this.canteenItemRepository = canteenItemRepository;
    }

    public record CardTapRequest(String cardSerial) {}
    public record DoorTapRequest(String cardSerial, String zoneCode) {}
    public record PosPayRequest(String cardSerial, String pin, int amount, String description) {}
    public record OfflineSyncBody(List<WalletService.OfflinePaymentItem> transactions) {}

    @GetMapping("/cards")
    public List<Map<String, Object>> listKioskCards() {
        return cardRepository.findAll().stream().map(c -> {
            var emp = employeeRepository.findById(c.getEmployeeId()).orElse(null);
            return Map.<String, Object>of(
                    "cardSerial", c.getCardSerial(),
                    "status", c.getStatus(),
                    "walletBalance", c.getWalletBalance(),
                    "empCode", emp != null ? emp.getEmpCode() : "",
                    "fullName", emp != null ? emp.getFullName() : "",
                    "department", emp != null ? emp.getDepartment() : ""
            );
        }).toList();
    }

    @GetMapping("/zones")
    public List<AccessZone> listZones() {
        return accessService.getZones();
    }

    @GetMapping("/canteen/items")
    public List<CanteenItem> listCanteenItems() {
        return canteenItemRepository.findAll().stream().filter(CanteenItem::isAvailable).toList();
    }

    @PostMapping("/attendance/tap")
    public AttendanceService.AttendanceTapResult tapAttendance(@RequestBody CardTapRequest req) {
        return attendanceService.tapAttendance(req.cardSerial());
    }

    @PostMapping("/access/tap")
    public AccessLog tapDoor(@RequestBody DoorTapRequest req) {
        return accessService.tapDoor(req.cardSerial(), req.zoneCode());
    }

    @PostMapping("/canteen/pay")
    public WalletTransaction payOnline(@RequestBody PosPayRequest req) {
        return walletService.payOnCard(req.cardSerial(), req.pin(), req.amount(), req.description());
    }

    /**
     * Simulates POS Offline Payment: debits directly on the smartcard chip without writing to Backend DB.
     * The POS Frontend queues the returned MAC-signed receipt locally and calls /canteen/sync when online.
     */
    @PostMapping("/canteen/debit-card-only")
    public CardSimulatorClient.DebitResult debitCardOffline(@RequestBody PosPayRequest req) {
        SmartCard card = cardRepository.findByCardSerial(req.cardSerial())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thẻ: " + req.cardSerial()));
        if (!"ACTIVE".equals(card.getStatus())) {
            throw new IllegalStateException("Thẻ đang bị khóa");
        }
        return simulatorClient.debitWallet(req.cardSerial(), req.pin(), req.amount());
    }

    @PostMapping("/canteen/sync")
    public WalletService.OfflineSyncResult syncOffline(@RequestBody OfflineSyncBody body) {
        return walletService.syncOfflineTransactions(body.transactions());
    }
}
