package com.idencard.backend.controller;

import com.idencard.backend.domain.entity.AttendanceRecord;
import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.domain.entity.WorkShift;
import com.idencard.backend.security.CurrentUser;
import com.idencard.backend.service.AttendanceService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class AttendanceController {

    private final AttendanceService attendanceService;
    private final CurrentUser currentUser;

    public AttendanceController(AttendanceService attendanceService, CurrentUser currentUser) {
        this.attendanceService = attendanceService;
        this.currentUser = currentUser;
    }

    @GetMapping("/attendance/me")
    public List<AttendanceRecord> myAttendance() {
        Employee emp = currentUser.requireEmployee();
        return attendanceService.getEmployeeRecords(emp.getId());
    }

    @GetMapping("/admin/attendance")
    @PreAuthorize("hasRole('ADMIN')")
    public List<AttendanceRecord> allAttendance() {
        return attendanceService.getAllRecords();
    }

    @GetMapping("/admin/shifts")
    @PreAuthorize("hasRole('ADMIN')")
    public List<WorkShift> listShifts() {
        return attendanceService.getShifts();
    }

    @PostMapping("/admin/shifts")
    @PreAuthorize("hasRole('ADMIN')")
    public WorkShift saveShift(@RequestBody WorkShift shift) {
        return attendanceService.saveShift(shift);
    }
}
