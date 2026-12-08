package com.idencard.backend.service;

import com.idencard.backend.card.CardSimulatorClient;
import com.idencard.backend.domain.entity.AccessLog;
import com.idencard.backend.domain.entity.AccessZone;
import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.domain.entity.SmartCard;
import com.idencard.backend.repository.AccessLogRepository;
import com.idencard.backend.repository.AccessZoneRepository;
import com.idencard.backend.repository.EmployeeRepository;
import com.idencard.backend.repository.SmartCardRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.List;

@Service
public class AccessControlService {

    private final AccessZoneRepository zoneRepository;
    private final AccessLogRepository logRepository;
    private final SmartCardRepository cardRepository;
    private final EmployeeRepository employeeRepository;
    private final CardSimulatorClient simulatorClient;
    private final SecureRandom random = new SecureRandom();

    public AccessControlService(
            AccessZoneRepository zoneRepository,
            AccessLogRepository logRepository,
            SmartCardRepository cardRepository,
            EmployeeRepository employeeRepository,
            CardSimulatorClient simulatorClient) {
        this.zoneRepository = zoneRepository;
        this.logRepository = logRepository;
        this.cardRepository = cardRepository;
        this.employeeRepository = employeeRepository;
        this.simulatorClient = simulatorClient;
    }

    @Transactional
    public AccessLog tapDoor(String cardSerial, String zoneCode) {
        AccessZone zone = zoneRepository.findByCode(zoneCode)
                .orElseThrow(() -> new IllegalArgumentException("Khu vực không tồn tại: " + zoneCode));

        AccessLog log = new AccessLog();
        log.setCardSerial(cardSerial);
        log.setZoneCode(zone.getCode());
        log.setZoneName(zone.getName());

        SmartCard card = cardRepository.findByCardSerial(cardSerial).orElse(null);
        if (card == null) {
            log.setGranted(false);
            log.setReason("Thẻ chưa được đăng ký trong hệ thống");
            return logRepository.save(log);
        }

        log.setEmployeeId(card.getEmployeeId());
        if (!"ACTIVE".equals(card.getStatus())) {
            log.setGranted(false);
            log.setReason("Thẻ đang bị khóa (" + card.getStatus() + ")");
            return logRepository.save(log);
        }

        byte[] challenge = new byte[8];
        random.nextBytes(challenge);
        CardSimulatorClient.ChallengeResult auth = simulatorClient.challengeAuth(cardSerial, challenge);
        if (!auth.verified()) {
            log.setGranted(false);
            log.setReason("Xác thực Challenge-Response thất bại");
            return logRepository.save(log);
        }

        Employee emp = employeeRepository.findById(card.getEmployeeId()).orElse(null);
        if (emp == null) {
            log.setGranted(false);
            log.setReason("Không tìm thấy hồ sơ nhân viên");
            return logRepository.save(log);
        }

        int requiredBit = 1 << zone.getBitPosition();
        boolean hasPermission = (emp.getAccessMask() & requiredBit) != 0;
        log.setGranted(hasPermission);
        log.setReason(hasPermission
                ? "Mở cửa thành công (" + emp.getFullName() + " - " + emp.getDepartment() + ")"
                : "Từ chối: Nhân viên không có quyền vào khu vực " + zone.getName());
        return logRepository.save(log);
    }

    public List<AccessZone> getZones() {
        return zoneRepository.findAll();
    }

    @Transactional
    public AccessZone saveZone(AccessZone zone) {
        return zoneRepository.save(zone);
    }

    public List<AccessLog> getAllLogs() {
        return logRepository.findAllByOrderByTappedAtDesc();
    }

    public List<AccessLog> getEmployeeLogs(Long employeeId) {
        return logRepository.findByEmployeeIdOrderByTappedAtDesc(employeeId);
    }
}
