package com.idencard.backend.controller;

import com.idencard.backend.card.CardSimulatorClient;
import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.domain.entity.SmartCard;
import com.idencard.backend.security.CurrentUser;
import com.idencard.backend.service.CardService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class CardController {

    private final CardService cardService;
    private final CardSimulatorClient simulatorClient;
    private final CurrentUser currentUser;

    public CardController(
            CardService cardService,
            CardSimulatorClient simulatorClient,
            CurrentUser currentUser) {
        this.cardService = cardService;
        this.simulatorClient = simulatorClient;
        this.currentUser = currentUser;
    }

    public record IssueCardRequest(Long employeeId, String cardSerial) {}
    public record PinRequest(String pin) {}
    public record UpdatePinRequest(String oldPin, String newPin) {}
    public record UnblockPinRequest(String newPin) {}
    public record StatusRequest(String status) {}

    @GetMapping("/cards/simulator/status")
    public CardSimulatorClient.SimulatorStatus simulatorStatus() {
        return simulatorClient.checkStatus();
    }

    @GetMapping("/admin/cards")
    @PreAuthorize("hasRole('ADMIN')")
    public List<SmartCard> listAllCards() {
        return cardService.findAll();
    }

    @PostMapping("/admin/cards/personalize")
    @PreAuthorize("hasRole('ADMIN')")
    public SmartCard personalize(@RequestBody IssueCardRequest req) {
        return cardService.issueOrPersonalizeCard(req.employeeId(), req.cardSerial());
    }

    @PostMapping("/admin/cards/{serial}/unblock-pin")
    @PreAuthorize("hasRole('ADMIN')")
    public SmartCard unblockPin(@PathVariable String serial, @RequestBody UnblockPinRequest req) {
        return cardService.unblockAndResetPin(serial, req.newPin() == null ? "1234" : req.newPin());
    }

    @PatchMapping("/admin/cards/{serial}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public SmartCard updateStatus(@PathVariable String serial, @RequestBody StatusRequest req) {
        return cardService.updateStatus(serial, req.status());
    }

    @GetMapping("/cards/me")
    public Map<String, Object> myCard() {
        Employee emp = currentUser.requireEmployee();
        SmartCard card = cardService.findByEmployeeId(emp.getId());
        CardSimulatorClient.CardInfoResult info = cardService.readCardInfo(card.getCardSerial());
        return Map.of(
                "card", card,
                "chipInfo", info,
                "employee", emp
        );
    }

    @PostMapping("/cards/me/read-identity")
    public Map<String, String> readMyOnCardIdentity(@RequestBody PinRequest req) {
        Employee emp = currentUser.requireEmployee();
        SmartCard card = cardService.findByEmployeeId(emp.getId());
        String rawPayload = cardService.readOnCardIdentity(card.getCardSerial(), req.pin());
        return Map.of("cardSerial", card.getCardSerial(), "rawPayload", rawPayload);
    }

    @PostMapping("/cards/me/update-pin")
    public Map<String, String> updateMyPin(@RequestBody UpdatePinRequest req) {
        Employee emp = currentUser.requireEmployee();
        SmartCard card = cardService.findByEmployeeId(emp.getId());
        cardService.updatePin(card.getCardSerial(), req.oldPin(), req.newPin());
        return Map.of("message", "Đổi mã PIN thành công");
    }
}
