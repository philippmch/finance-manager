package com.example.finance;

import com.example.finance.controller.LauncherShutdownController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies that ordinary local runs do not expose a shutdown route. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LauncherShutdownAbsentTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void routeIsNotRegisteredWithoutAConfiguredLauncherToken() throws Exception {
        mockMvc.perform(post(LauncherShutdownController.SHUTDOWN_PATH))
                .andExpect(status().isNotFound());
    }
}
