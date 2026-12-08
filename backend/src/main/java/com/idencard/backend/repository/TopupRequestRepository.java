package com.idencard.backend.repository;

import com.idencard.backend.domain.entity.TopupRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface TopupRequestRepository extends JpaRepository<TopupRequest, Long> {
    List<TopupRequest> findByEmployeeIdOrderByCreatedAtDesc(Long employeeId);
    List<TopupRequest> findAllByOrderByCreatedAtDesc();
}
