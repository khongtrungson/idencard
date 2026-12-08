package com.idencard.backend.domain.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "access_zones")
public class AccessZone {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private int bitPosition; // 0..30 -> mask = 1 << bitPosition

    @Column(length = 255)
    private String description;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getBitPosition() { return bitPosition; }
    public void setBitPosition(int bitPosition) { this.bitPosition = bitPosition; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
