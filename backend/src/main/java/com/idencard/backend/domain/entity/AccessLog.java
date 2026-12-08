package com.idencard.backend.domain.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "access_logs")
public class AccessLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String cardSerial;

    private Long employeeId;

    @Column(nullable = false, length = 32)
    private String zoneCode;

    @Column(nullable = false, length = 100)
    private String zoneName;

    @Column(nullable = false)
    private boolean granted;

    @Column(length = 255)
    private String reason;

    @Column(nullable = false)
    private Instant tappedAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCardSerial() { return cardSerial; }
    public void setCardSerial(String cardSerial) { this.cardSerial = cardSerial; }
    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public String getZoneCode() { return zoneCode; }
    public void setZoneCode(String zoneCode) { this.zoneCode = zoneCode; }
    public String getZoneName() { return zoneName; }
    public void setZoneName(String zoneName) { this.zoneName = zoneName; }
    public boolean isGranted() { return granted; }
    public void setGranted(boolean granted) { this.granted = granted; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Instant getTappedAt() { return tappedAt; }
    public void setTappedAt(Instant tappedAt) { this.tappedAt = tappedAt; }
}
