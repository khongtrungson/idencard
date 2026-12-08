package com.idencard.backend.repository;

import com.idencard.backend.domain.entity.AccessLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AccessLogRepository extends JpaRepository<AccessLog, Long> {
    List<AccessLog> findByEmployeeIdOrderByTappedAtDesc(Long employeeId);
    List<AccessLog> findAllByOrderByTappedAtDesc();
}
