package com.idencard.backend.repository;

import com.idencard.backend.domain.entity.CanteenItem;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CanteenItemRepository extends JpaRepository<CanteenItem, Long> {
}
