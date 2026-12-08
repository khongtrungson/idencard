package com.idencard.backend.repository;

import com.idencard.backend.domain.entity.AttendanceRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface AttendanceRecordRepository extends JpaRepository<AttendanceRecord, Long> {
    Optional<AttendanceRecord> findByEmployeeIdAndWorkDate(Long employeeId, String workDate);
    List<AttendanceRecord> findByEmployeeIdOrderByWorkDateDesc(Long employeeId);
    List<AttendanceRecord> findAllByOrderByWorkDateDescCheckInTimeDesc();
}
