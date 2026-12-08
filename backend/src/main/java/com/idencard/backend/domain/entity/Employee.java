package com.idencard.backend.domain.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "employees")
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String empCode;

    @Column(nullable = false, length = 120)
    private String fullName;

    @Column(nullable = false, length = 20)
    private String dateOfBirth;

    @Column(nullable = false, length = 80)
    private String department;

    @Column(length = 120)
    private String email;

    @Column(nullable = false, length = 20)
    private String role = "USER"; // ADMIN or USER

    @Column(length = 100)
    private String ssoUsername;

    @Column(nullable = false)
    private int accessMask = 1; // Bitmask of AccessZone bits

    @Column(length = 255)
    private String photoFilename;

    @Column(length = 64)
    private String photoHash;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getEmpCode() { return empCode; }
    public void setEmpCode(String empCode) { this.empCode = empCode; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(String dateOfBirth) { this.dateOfBirth = dateOfBirth; }
    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getSsoUsername() { return ssoUsername; }
    public void setSsoUsername(String ssoUsername) { this.ssoUsername = ssoUsername; }
    public int getAccessMask() { return accessMask; }
    public void setAccessMask(int accessMask) { this.accessMask = accessMask; }
    public String getPhotoFilename() { return photoFilename; }
    public void setPhotoFilename(String photoFilename) { this.photoFilename = photoFilename; }
    public String getPhotoHash() { return photoHash; }
    public void setPhotoHash(String photoHash) { this.photoHash = photoHash; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
