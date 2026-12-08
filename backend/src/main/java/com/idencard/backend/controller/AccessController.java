package com.idencard.backend.controller;

import com.idencard.backend.domain.entity.AccessLog;
import com.idencard.backend.domain.entity.AccessZone;
import com.idencard.backend.domain.entity.Employee;
import com.idencard.backend.security.CurrentUser;
import com.idencard.backend.service.AccessControlService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class AccessController {

    private final AccessControlService accessService;
    private final CurrentUser currentUser;

    public AccessController(AccessControlService accessService, CurrentUser currentUser) {
        this.accessService = accessService;
        this.currentUser = currentUser;
    }

    @GetMapping("/access/zones")
    public List<AccessZone> listZones() {
        return accessService.getZones();
    }

    @PostMapping("/admin/access/zones")
    @PreAuthorize("hasRole('ADMIN')")
    public AccessZone saveZone(@RequestBody AccessZone zone) {
        return accessService.saveZone(zone);
    }

    @GetMapping("/access/me/logs")
    public List<AccessLog> myLogs() {
        Employee emp = currentUser.requireEmployee();
        return accessService.getEmployeeLogs(emp.getId());
    }

    @GetMapping("/admin/access/logs")
    @PreAuthorize("hasRole('ADMIN')")
    public List<AccessLog> allLogs() {
        return accessService.getAllLogs();
    }
}
