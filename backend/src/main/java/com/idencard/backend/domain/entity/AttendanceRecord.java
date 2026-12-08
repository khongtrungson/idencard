package com.idencard.backend.domain.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "attendance_records")
public class AttendanceRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long employeeId;

    @Column(nullable = false, length = 32)
    private String cardSerial;

    @Column(nullable = false, length = 16)
    private String workDate; // YYYY-MM-DD

    private Instant checkInTime;

    private Instant checkOutTime;

    @Column(nullable = false, length = 30)
    private String status = "ON_TIME"; // ON_TIME, LATE, EARLY_LEAVE, LATE_AND_EARLY

    @Column(nullable = false)
    private int lateMinutes = 0;

    @Column(nullable = false)
    private int earlyLeaveMinutes = 0;

    @Column(nullable = false)
    private int totalMinutes = 0;

    @Column(nullable = false)
    private boolean challengeVerified = true;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public String getCardSerial() { return cardSerial; }
    public void setCardSerial(String cardSerial) { this.cardSerial = cardSerial; }
    public String getWorkDate() { return workDate; }
    public void setWorkDate(String workDate) { this.workDate = workDate; }
    public Instant getCheckInTime() { return checkInTime; }
    public void setCheckInTime(Instant checkInTime) { this.checkInTime = checkInTime; }
    public Instant getCheckOutTime() { return checkOutTime; }
    public void setCheckOutTime(Instant checkOutTime) { this.checkOutTime = checkOutTime; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getLateMinutes() { return lateMinutes; }
    public void setLateMinutes(int lateMinutes) { this.lateMinutes = lateMinutes; }
    public int getEarlyLeaveMinutes() { return earlyLeaveMinutes; }
    public void setEarlyLeaveMinutes(int earlyLeaveMinutes) { this.earlyLeaveMinutes = earlyLeaveMinutes; }
    public int getTotalMinutes() { return totalMinutes; }
    public void setTotalMinutes(int totalMinutes) { this.totalMinutes = totalMinutes; }
    public boolean isChallengeVerified() { return challengeVerified; }
    public void setChallengeVerified(boolean challengeVerified) { this.challengeVerified = challengeVerified; }
}
