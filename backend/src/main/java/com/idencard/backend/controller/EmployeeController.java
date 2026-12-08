package com.idencard.backend.controller;

import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.repository.EmployeeRepository;
import com.idencard.backend.service.PhotoStorageService;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api")
public class EmployeeController {

    private final EmployeeRepository employeeRepository;
    private final PhotoStorageService photoStorageService;

    public EmployeeController(EmployeeRepository employeeRepository, PhotoStorageService photoStorageService) {
        this.employeeRepository = employeeRepository;
        this.photoStorageService = photoStorageService;
    }

    @GetMapping("/admin/employees")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Employee> listAll() {
        return employeeRepository.findAll();
    }

    @PostMapping("/admin/employees")
    @PreAuthorize("hasRole('ADMIN')")
    public Employee create(@RequestBody Employee emp) {
        if (employeeRepository.existsByEmpCode(emp.getEmpCode())) {
            throw new IllegalArgumentException("Mã nhân viên đã tồn tại: " + emp.getEmpCode());
        }
        if (emp.getSsoUsername() == null || emp.getSsoUsername().isBlank()) {
            emp.setSsoUsername(emp.getEmpCode().toLowerCase());
        }
        return employeeRepository.save(emp);
    }

    @PutMapping("/admin/employees/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Employee update(@PathVariable Long id, @RequestBody Employee updated) {
        Employee existing = employeeRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy nhân viên"));
        existing.setFullName(updated.getFullName());
        existing.setDateOfBirth(updated.getDateOfBirth());
        existing.setDepartment(updated.getDepartment());
        existing.setEmail(updated.getEmail());
        existing.setRole(updated.getRole());
        existing.setAccessMask(updated.getAccessMask());
        if (updated.getSsoUsername() != null && !updated.getSsoUsername().isBlank()) {
            existing.setSsoUsername(updated.getSsoUsername());
        }
        return employeeRepository.save(existing);
    }

    @DeleteMapping("/admin/employees/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(@PathVariable Long id) {
        employeeRepository.deleteById(id);
    }

    @PostMapping("/admin/employees/{id}/photo")
    @PreAuthorize("hasRole('ADMIN')")
    public Employee uploadPhoto(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        Employee emp = employeeRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy nhân viên"));
        PhotoStorageService.StoredPhoto stored = photoStorageService.store(emp.getEmpCode(), file);
        emp.setPhotoFilename(stored.filename());
        emp.setPhotoHash(stored.sha256Hex());
        return employeeRepository.save(emp);
    }

    @GetMapping("/photos/{filename}")
    public ResponseEntity<Resource> getPhoto(@PathVariable String filename) {
        Resource res = photoStorageService.load(filename);
        if (res == null) {
            return ResponseEntity.notFound().build();
        }
        MediaType type = filename.endsWith(".jpg") || filename.endsWith(".jpeg")
                ? MediaType.IMAGE_JPEG
                : MediaType.IMAGE_PNG;
        return ResponseEntity.ok().contentType(type).body(res);
    }
}
