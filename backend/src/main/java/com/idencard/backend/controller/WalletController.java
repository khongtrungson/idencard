package com.idencard.backend.controller;

import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.domain.entity.TopupRequest;
import com.idencard.backend.domain.entity.WalletTransaction;
import com.idencard.backend.security.CurrentUser;
import com.idencard.backend.service.WalletService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class WalletController {

    private final WalletService walletService;
    private final CurrentUser currentUser;

    public WalletController(WalletService walletService, CurrentUser currentUser) {
        this.walletService = walletService;
        this.currentUser = currentUser;
    }

    public record AdminTopupBody(String cardSerial, int amount, String note) {}
    public record TopupRequestBody(int amount, String note) {}
    public record ProcessRequestBody(boolean approve) {}

    @GetMapping("/wallet/me/balance")
    public WalletService.WalletBalanceView myBalance() {
        Employee emp = currentUser.requireEmployee();
        return walletService.getBalanceView(emp.getId());
    }

    @GetMapping("/wallet/me/transactions")
    public List<WalletTransaction> myTransactions() {
        Employee emp = currentUser.requireEmployee();
        return walletService.getEmployeeTransactions(emp.getId());
    }

    @GetMapping("/wallet/me/topup-requests")
    public List<TopupRequest> myTopupRequests() {
        Employee emp = currentUser.requireEmployee();
        return walletService.getEmployeeTopupRequests(emp.getId());
    }

    @PostMapping("/wallet/me/topup-requests")
    public TopupRequest requestTopup(@RequestBody TopupRequestBody body) {
        Employee emp = currentUser.requireEmployee();
        return walletService.createTopupRequest(emp.getId(), body.amount(), body.note());
    }

    @PostMapping("/admin/wallet/topup")
    @PreAuthorize("hasRole('ADMIN')")
    public WalletTransaction adminTopup(@RequestBody AdminTopupBody body) {
        return walletService.adminTopup(body.cardSerial(), body.amount(), body.note());
    }

    @GetMapping("/admin/wallet/transactions")
    @PreAuthorize("hasRole('ADMIN')")
    public List<WalletTransaction> allTransactions() {
        return walletService.getAllTransactions();
    }

    @GetMapping("/admin/wallet/topup-requests")
    @PreAuthorize("hasRole('ADMIN')")
    public List<TopupRequest> allTopupRequests() {
        return walletService.getAllTopupRequests();
    }

    @PostMapping("/admin/wallet/topup-requests/{id}/process")
    @PreAuthorize("hasRole('ADMIN')")
    public TopupRequest processTopupRequest(@PathVariable Long id, @RequestBody ProcessRequestBody body) {
        Employee admin = currentUser.requireEmployee();
        return walletService.processTopupRequest(id, body.approve(), admin.getEmpCode());
    }
}
