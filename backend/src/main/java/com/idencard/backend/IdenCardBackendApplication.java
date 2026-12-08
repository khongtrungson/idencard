package com.idencard.backend;

import com.idencard.backend.card.CardSimulatorClient;
import com.idencard.backend.domain.entity.*;
import com.idencard.backend.repository.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

@SpringBootApplication
public class IdenCardBackendApplication {

    public static void main(String[] args) {
        try {
            Files.createDirectories(Paths.get("./data"));
        } catch (Exception ignored) {}
        SpringApplication.run(IdenCardBackendApplication.class, args);
    }

    @Bean
    CommandLineRunner seedData(
            EmployeeRepository employeeRepo,
            SmartCardRepository cardRepo,
            AccessZoneRepository zoneRepo,
            WorkShiftRepository shiftRepo,
            CanteenItemRepository canteenRepo,
            CardSimulatorClient simulatorClient) {
        return args -> {
            if (zoneRepo.count() == 0) {
                zoneRepo.saveAll(List.of(
                        zone("MAIN_GATE", "Cổng chính công ty", 0, "Cửa ra vào sảnh tầng 1"),
                        zone("OFFICE_F2", "Văn phòng tầng 2", 1, "Khu vực làm việc nhân viên"),
                        zone("CANTEEN", "Khu vực Căng-tin", 2, "Nhà ăn & dịch vụ nội bộ"),
                        zone("SERVER_ROOM", "Phòng Máy chủ (VIP)", 3, "Chỉ dành cho IT & Quản trị")
                ));
            }

            if (shiftRepo.count() == 0) {
                WorkShift shift = new WorkShift();
                shift.setName("Ca hành chính");
                shift.setStartTime("08:30");
                shift.setEndTime("17:30");
                shift.setLateGraceMinutes(10);
                shift.setEarlyGraceMinutes(10);
                shiftRepo.save(shift);
            }

            if (canteenRepo.count() == 0) {
                canteenRepo.saveAll(List.of(
                        item("FOOD-01", "Cơm trưa văn phòng", "FOOD", 35000),
                        item("FOOD-02", "Phở bò đặc biệt", "FOOD", 40000),
                        item("FOOD-03", "Bánh mì thịt nướng", "FOOD", 25000),
                        item("DRINK-01", "Cà phê sữa đá", "DRINK", 20000),
                        item("DRINK-02", "Trà đào cam sả", "DRINK", 25000),
                        item("DRINK-03", "Nước suối", "DRINK", 10000),
                        item("SVC-01", "Vé gửi xe ngày", "SERVICE", 5000)
                ));
            }

            if (employeeRepo.count() == 0) {
                Employee admin = new Employee();
                admin.setEmpCode("NV001");
                admin.setFullName("Nguyễn Quản Trị");
                admin.setDateOfBirth("1992-05-15");
                admin.setDepartment("Phòng Công nghệ");
                admin.setEmail("admin@idencard.local");
                admin.setRole("ADMIN");
                admin.setSsoUsername("admin");
                admin.setAccessMask(15);
                admin = employeeRepo.save(admin);

                Employee user = new Employee();
                user.setEmpCode("NV002");
                user.setFullName("Trần Nhân Viên");
                user.setDateOfBirth("1998-09-20");
                user.setDepartment("Phòng Kinh doanh");
                user.setEmail("user@idencard.local");
                user.setRole("USER");
                user.setSsoUsername("user");
                user.setAccessMask(7);
                user = employeeRepo.save(user);

                SmartCard adminCard = new SmartCard();
                adminCard.setCardSerial("IC-2026-0001");
                adminCard.setEmployeeId(admin.getId());
                adminCard.setWalletBalance(500000);
                adminCard.setStatus("ACTIVE");
                cardRepo.save(adminCard);

                SmartCard userCard = new SmartCard();
                userCard.setCardSerial("IC-2026-0002");
                userCard.setEmployeeId(user.getId());
                userCard.setWalletBalance(250000);
                userCard.setStatus("ACTIVE");
                cardRepo.save(userCard);
            }

            // Ensure virtual fallback state is synced with DB on startup
            cardRepo.findAll().forEach(c ->
                    simulatorClient.seedVirtualBalance(c.getCardSerial(), c.getWalletBalance(), c.getTxCounter()));
        };
    }

    private AccessZone zone(String code, String name, int bit, String desc) {
        AccessZone z = new AccessZone();
        z.setCode(code);
        z.setName(name);
        z.setBitPosition(bit);
        z.setDescription(desc);
        return z;
    }

    private CanteenItem item(String code, String name, String category, int price) {
        CanteenItem i = new CanteenItem();
        i.setCode(code);
        i.setName(name);
        i.setCategory(category);
        i.setPrice(price);
        i.setAvailable(true);
        return i;
    }
}
