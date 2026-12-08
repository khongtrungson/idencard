package com.idencard.backend.repository;

import com.idencard.backend.domain.entity.SmartCard;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SmartCardRepository extends JpaRepository<SmartCard, Long> {
    Optional<SmartCard> findByCardSerial(String cardSerial);
    Optional<SmartCard> findByEmployeeId(Long employeeId);
}
