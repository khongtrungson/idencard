package com.idencard.backend.domain.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "smart_cards")
public class SmartCard {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String cardSerial;

    @Column(nullable = false)
    private Long employeeId;

    @Column(nullable = false, length = 20)
    private String status = "ACTIVE"; // ACTIVE, LOCKED, LOST

    @Column(nullable = false)
    private int pinTriesRemaining = 5;

    @Column(nullable = false)
    private int walletBalance = 0; // VND

    @Column(nullable = false)
    private int txCounter = 0;

    private Instant lastSyncedAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCardSerial() { return cardSerial; }
    public void setCardSerial(String cardSerial) { this.cardSerial = cardSerial; }
    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getPinTriesRemaining() { return pinTriesRemaining; }
    public void setPinTriesRemaining(int pinTriesRemaining) { this.pinTriesRemaining = pinTriesRemaining; }
    public int getWalletBalance() { return walletBalance; }
    public void setWalletBalance(int walletBalance) { this.walletBalance = walletBalance; }
    public int getTxCounter() { return txCounter; }
    public void setTxCounter(int txCounter) { this.txCounter = txCounter; }
    public Instant getLastSyncedAt() { return lastSyncedAt; }
    public void setLastSyncedAt(Instant lastSyncedAt) { this.lastSyncedAt = lastSyncedAt; }
}
