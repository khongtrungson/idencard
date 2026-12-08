package com.idencard.backend.controller;

import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.repository.EmployeeRepository;
import com.idencard.backend.security.CurrentUser;
import com.idencard.backend.security.JwtTokenService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class AuthController {

    private final EmployeeRepository employeeRepository;
    private final JwtTokenService jwtTokenService;
    private final CurrentUser currentUser;

    @Value("${idencard.security.allow-demo-login:true}")
    private boolean allowDemoLogin;

    public AuthController(
            EmployeeRepository employeeRepository,
            JwtTokenService jwtTokenService,
            CurrentUser currentUser) {
        this.employeeRepository = employeeRepository;
        this.jwtTokenService = jwtTokenService;
        this.currentUser = currentUser;
    }

    public record DemoLoginRequest(String username) {}

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "idencard-backend");
    }

    @PostMapping("/auth/demo-login")
    public ResponseEntity<?> demoLogin(@RequestBody DemoLoginRequest req) {
        if (!allowDemoLogin) {
            return ResponseEntity.status(403).body(Map.of("error", "Demo login is disabled"));
        }
        String username = req.username() == null ? "admin" : req.username().trim();
        Employee emp = employeeRepository.findBySsoUsername(username)
                .or(() -> employeeRepository.findByEmpCode(username))
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản demo: " + username));

        String token = jwtTokenService.issueDemoToken(
                emp.getId(), emp.getEmpCode(), emp.getSsoUsername(), emp.getFullName(), emp.getRole());

        return ResponseEntity.ok(Map.of(
                "token", token,
                "employee", emp
        ));
    }

    @GetMapping("/auth/me")
    public Employee me() {
        return currentUser.requireEmployee();
    }
}
