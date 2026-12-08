package com.idencard.backend.domain.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "work_shifts")
public class WorkShift {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false, length = 10)
    private String startTime = "08:30"; // HH:mm

    @Column(nullable = false, length = 10)
    private String endTime = "17:30"; // HH:mm

    @Column(nullable = false)
    private int lateGraceMinutes = 10;

    @Column(nullable = false)
    private int earlyGraceMinutes = 10;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getStartTime() { return startTime; }
    public void setStartTime(String startTime) { this.startTime = startTime; }
    public String getEndTime() { return endTime; }
    public void setEndTime(String endTime) { this.endTime = endTime; }
    public int getLateGraceMinutes() { return lateGraceMinutes; }
    public void setLateGraceMinutes(int lateGraceMinutes) { this.lateGraceMinutes = lateGraceMinutes; }
    public int getEarlyGraceMinutes() { return earlyGraceMinutes; }
    public void setEarlyGraceMinutes(int earlyGraceMinutes) { this.earlyGraceMinutes = earlyGraceMinutes; }
}
