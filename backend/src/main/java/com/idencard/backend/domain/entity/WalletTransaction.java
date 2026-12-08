package com.idencard.backend.domain.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "wallet_transactions")
public class WalletTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String cardSerial;

    @Column(nullable = false)
    private Long employeeId;

    @Column(nullable = false, length = 30)
    private String type; // TOPUP, PAYMENT, OFFLINE_PAYMENT

    @Column(nullable = false)
    private int amount;

    @Column(nullable = false)
    private int balanceAfter;

    private Integer cardTxCounter;

    @Column(length = 128)
    private String macHex;

    @Column(length = 255)
    private String description;

    @Column(nullable = false, length = 20)
    private String status = "COMPLETED"; // COMPLETED, SYNCED

    @Column(length = 64)
    private String clientTxId;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    private Instant syncedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCardSerial() { return cardSerial; }
    public void setCardSerial(String cardSerial) { this.cardSerial = cardSerial; }
    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public int getAmount() { return amount; }
    public void setAmount(int amount) { this.amount = amount; }
    public int getBalanceAfter() { return balanceAfter; }
    public void setBalanceAfter(int balanceAfter) { this.balanceAfter = balanceAfter; }
    public Integer getCardTxCounter() { return cardTxCounter; }
    public void setCardTxCounter(Integer cardTxCounter) { this.cardTxCounter = cardTxCounter; }
    public String getMacHex() { return macHex; }
    public void setMacHex(String macHex) { this.macHex = macHex; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getClientTxId() { return clientTxId; }
    public void setClientTxId(String clientTxId) { this.clientTxId = clientTxId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getSyncedAt() { return syncedAt; }
    public void setSyncedAt(Instant syncedAt) { this.syncedAt = syncedAt; }
}
