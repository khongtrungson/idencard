package com.idencard.backend.repository;

import com.idencard.backend.domain.entity.Employee;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {
    Optional<Employee> findByEmpCode(String empCode);
    Optional<Employee> findBySsoUsername(String ssoUsername);
    boolean existsByEmpCode(String empCode);
}
