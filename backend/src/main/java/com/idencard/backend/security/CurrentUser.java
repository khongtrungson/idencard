package com.idencard.backend.security;

import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.repository.EmployeeRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class CurrentUser {

    private final EmployeeRepository employeeRepository;

    public CurrentUser(EmployeeRepository employeeRepository) {
        this.employeeRepository = employeeRepository;
    }

    public Employee requireEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new IllegalStateException("Chưa đăng nhập");
        }
        Object principal = auth.getPrincipal();
        if (principal instanceof Jwt jwt) {
            String sub = jwt.getSubject();
            return employeeRepository.findBySsoUsername(sub)
                    .or(() -> employeeRepository.findByEmpCode(sub))
                    .orElseGet(() -> {
                        Employee emp = new Employee();
                        emp.setEmpCode("SSO-" + sub.toUpperCase());
                        emp.setFullName(sub);
                        emp.setDateOfBirth("1995-01-01");
                        emp.setDepartment("Nhân viên SSO");
                        emp.setRole("USER");
                        emp.setSsoUsername(sub);
                        emp.setAccessMask(1);
                        return employeeRepository.save(emp);
                    });
        }
        if (principal instanceof LocalPrincipal lp) {
            return employeeRepository.findById(lp.employeeId())
                    .orElseThrow(() -> new IllegalStateException("Không tìm thấy nhân viên"));
        }
        String name = auth.getName();
        return employeeRepository.findBySsoUsername(name)
                .or(() -> employeeRepository.findByEmpCode(name))
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy nhân viên"));
    }

    public boolean isAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return false;
        return auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    public record LocalPrincipal(Long employeeId, String empCode, String username, String fullName, String role) {}
}
