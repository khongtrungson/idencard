package com.idencard.backend.repository;

import com.idencard.backend.domain.entity.WalletTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long> {
    List<WalletTransaction> findByEmployeeIdOrderByCreatedAtDesc(Long employeeId);
    List<WalletTransaction> findAllByOrderByCreatedAtDesc();
    boolean existsByClientTxId(String clientTxId);
}
