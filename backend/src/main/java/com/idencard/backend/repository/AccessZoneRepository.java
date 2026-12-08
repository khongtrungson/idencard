package com.idencard.backend.repository;

import com.idencard.backend.domain.entity.AccessZone;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface AccessZoneRepository extends JpaRepository<AccessZone, Long> {
    Optional<AccessZone> findByCode(String code);
}
