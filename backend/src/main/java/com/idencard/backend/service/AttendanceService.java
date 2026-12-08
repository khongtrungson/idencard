package com.idencard.backend.service;

import com.idencard.backend.card.CardSimulatorClient;
import com.idencard.backend.domain.entity.AttendanceRecord;
import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.domain.entity.SmartCard;
import com.idencard.backend.domain.entity.WorkShift;
import com.idencard.backend.repository.AttendanceRecordRepository;
import com.idencard.backend.repository.EmployeeRepository;
import com.idencard.backend.repository.SmartCardRepository;
import com.idencard.backend.repository.WorkShiftRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.*;
import java.util.List;

@Service
public class AttendanceService {

    private final AttendanceRecordRepository attendanceRepository;
    private final WorkShiftRepository shiftRepository;
    private final SmartCardRepository cardRepository;
    private final EmployeeRepository employeeRepository;
    private final CardSimulatorClient simulatorClient;
    private final SecureRandom random = new SecureRandom();

    public AttendanceService(
            AttendanceRecordRepository attendanceRepository,
            WorkShiftRepository shiftRepository,
            SmartCardRepository cardRepository,
            EmployeeRepository employeeRepository,
            CardSimulatorClient simulatorClient) {
        this.attendanceRepository = attendanceRepository;
        this.shiftRepository = shiftRepository;
        this.cardRepository = cardRepository;
        this.employeeRepository = employeeRepository;
        this.simulatorClient = simulatorClient;
    }

    public record AttendanceTapResult(
            String action, // CHECK_IN or CHECK_OUT
            String empCode,
            String fullName,
            String department,
            String workDate,
            String status,
            int lateMinutes,
            int earlyLeaveMinutes,
            int totalMinutes,
            boolean challengeVerified,
            String cardMode
    ) {}

    @Transactional
    public AttendanceTapResult tapAttendance(String cardSerial) {
        SmartCard card = cardRepository.findByCardSerial(cardSerial)
                .orElseThrow(() -> new IllegalArgumentException("Thẻ không tồn tại: " + cardSerial));
        if (!"ACTIVE".equals(card.getStatus())) {
            throw new IllegalStateException("Thẻ đang bị khóa hoặc vô hiệu hóa");
        }
        Employee emp = employeeRepository.findById(card.getEmployeeId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy nhân viên"));

        byte[] challenge = new byte[8];
        random.nextBytes(challenge);
        CardSimulatorClient.ChallengeResult authRes = simulatorClient.challengeAuth(cardSerial, challenge);
        if (!authRes.verified()) {
            throw new SecurityException("Xác thực Challenge-Response thẻ thất bại (nghi vấn thẻ giả mạo)");
        }

        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        ZonedDateTime nowZoned = ZonedDateTime.now(zone);
        String today = nowZoned.toLocalDate().toString();
        Instant nowInstant = nowZoned.toInstant();

        WorkShift shift = shiftRepository.findAll().stream().findFirst().orElseGet(() -> {
            WorkShift s = new WorkShift();
            s.setName("Ca hành chính");
            s.setStartTime("08:30");
            s.setEndTime("17:30");
            s.setLateGraceMinutes(10);
            s.setEarlyGraceMinutes(10);
            return s;
        });

        LocalTime shiftStart = LocalTime.parse(shift.getStartTime());
        LocalTime shiftEnd = LocalTime.parse(shift.getEndTime());
        LocalTime currentTime = nowZoned.toLocalTime();

        AttendanceRecord record = attendanceRepository.findByEmployeeIdAndWorkDate(emp.getId(), today).orElse(null);
        String action;

        if (record == null) {
            action = "CHECK_IN";
            record = new AttendanceRecord();
            record.setEmployeeId(emp.getId());
            record.setCardSerial(cardSerial);
            record.setWorkDate(today);
            record.setCheckInTime(nowInstant);
            record.setChallengeVerified(true);

            long diffMin = Duration.between(shiftStart, currentTime).toMinutes();
            if (diffMin > shift.getLateGraceMinutes()) {
                record.setLateMinutes((int) diffMin);
                record.setStatus("LATE");
            } else {
                record.setLateMinutes(0);
                record.setStatus("ON_TIME");
            }
        } else {
            action = "CHECK_OUT";
            record.setCheckOutTime(nowInstant);
            long workedMin = Duration.between(record.getCheckInTime(), nowInstant).toMinutes();
            record.setTotalMinutes((int) Math.max(0, workedMin));

            long earlyMin = Duration.between(currentTime, shiftEnd).toMinutes();
            if (earlyMin > shift.getEarlyGraceMinutes()) {
                record.setEarlyLeaveMinutes((int) earlyMin);
                record.setStatus(record.getLateMinutes() > 0 ? "LATE_AND_EARLY" : "EARLY_LEAVE");
            } else {
                record.setEarlyLeaveMinutes(0);
                if (record.getLateMinutes() == 0) {
                    record.setStatus("ON_TIME");
                }
            }
        }

        attendanceRepository.save(record);
        return new AttendanceTapResult(
                action,
                emp.getEmpCode(),
                emp.getFullName(),
                emp.getDepartment(),
                record.getWorkDate(),
                record.getStatus(),
                record.getLateMinutes(),
                record.getEarlyLeaveMinutes(),
                record.getTotalMinutes(),
                true,
                authRes.mode()
        );
    }

    public List<AttendanceRecord> getEmployeeRecords(Long employeeId) {
        return attendanceRepository.findByEmployeeIdOrderByWorkDateDesc(employeeId);
    }

    public List<AttendanceRecord> getAllRecords() {
        return attendanceRepository.findAllByOrderByWorkDateDescCheckInTimeDesc();
    }

    public List<WorkShift> getShifts() {
        return shiftRepository.findAll();
    }

    @Transactional
    public WorkShift saveShift(WorkShift shift) {
        return shiftRepository.save(shift);
    }
}
