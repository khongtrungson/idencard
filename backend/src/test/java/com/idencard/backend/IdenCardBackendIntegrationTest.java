package com.idencard.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdenCardBackendIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String loginAs(String username) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/demo-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", username))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return root.get("token").asText();
    }

    @Test
    void fullWorkflow_AdminTopup_OfflinePosSync_Attendance_AccessControl() throws Exception {
        String adminToken = loginAs("admin");
        String userToken = loginAs("user");

        // 1. User cannot access admin endpoint
        mockMvc.perform(get("/api/admin/employees")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // 2. Admin tops up user's card IC-2026-0002 by 100,000 VND
        mockMvc.perform(post("/api/admin/wallet/topup")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "cardSerial", "IC-2026-0002",
                                "amount", 100000,
                                "note", "Test topup"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAfter").value(350000));

        // 3. Kiosk Offline Debit on card (does not touch DB yet)
        MvcResult debitRes = mockMvc.perform(post("/api/kiosk/canteen/debit-card-only")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "cardSerial", "IC-2026-0002",
                                "pin", "1234",
                                "amount", 35000,
                                "description", "Cơm trưa văn phòng"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode debitJson = objectMapper.readTree(debitRes.getResponse().getContentAsString());
        int newBal = debitJson.get("newBalance").asInt();
        int txCounter = debitJson.get("txCounter").asInt();
        String macHex = debitJson.get("macHex").asText();
        assertThat(newBal).isEqualTo(315000);

        // 4. Sync offline transaction back to Backend
        mockMvc.perform(post("/api/kiosk/canteen/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "transactions", List.of(Map.of(
                                        "clientTxId", "OFFLINE-TEST-001",
                                        "cardSerial", "IC-2026-0002",
                                        "amount", 35000,
                                        "balanceAfter", newBal,
                                        "cardTxCounter", txCounter,
                                        "macHex", macHex,
                                        "description", "Cơm trưa văn phòng",
                                        "createdAtIso", Instant.now().toString()
                                ))
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.syncedCount").value(1));

        // 5. Smart Attendance Check-In & Check-Out
        mockMvc.perform(post("/api/kiosk/attendance/tap")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("cardSerial", "IC-2026-0002"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action").value("CHECK_IN"))
                .andExpect(jsonPath("$.challengeVerified").value(true));

        mockMvc.perform(post("/api/kiosk/attendance/tap")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("cardSerial", "IC-2026-0002"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action").value("CHECK_OUT"));

        // 6. Access Control: NV002 has bitmask 7 (MAIN_GATE allowed, SERVER_ROOM denied)
        mockMvc.perform(post("/api/kiosk/access/tap")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "cardSerial", "IC-2026-0002",
                                "zoneCode", "MAIN_GATE"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.granted").value(true));

        mockMvc.perform(post("/api/kiosk/access/tap")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "cardSerial", "IC-2026-0002",
                                "zoneCode", "SERVER_ROOM"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.granted").value(false));
    }
}
