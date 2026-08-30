package com.example.finance;

import com.example.finance.service.LauncherShutdownCoordinator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the enabled endpoint with a mocked coordinator so a valid request
 * cannot close this test application context.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(LauncherShutdownEnabledTests.MockCoordinatorConfiguration.class)
class LauncherShutdownEnabledTests {

    private static final String TOKEN = "test-launcher-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LauncherShutdownCoordinator coordinator;

    @DynamicPropertySource
    static void launcherProperties(DynamicPropertyRegistry registry) {
        registry.add("finance.launcher.shutdown-token", () -> TOKEN);
    }

    @BeforeEach
    void resetCoordinator() {
        Mockito.reset(coordinator);
    }

    @Test
    void missingTokenIsRejectedWithoutCallingCoordinator() throws Exception {
        mockMvc.perform(post("/api/launcher/shutdown"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(coordinator);
    }

    @Test
    void wrongTokenIsRejectedWithoutCallingCoordinator() throws Exception {
        mockMvc.perform(post("/api/launcher/shutdown")
                        .header("X-Finance-Launcher-Token", "wrong"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(coordinator);
    }

    @Test
    void nonLoopbackRequestIsRejectedWithoutCallingCoordinator() throws Exception {
        mockMvc.perform(post("/api/launcher/shutdown")
                        .header("X-Finance-Launcher-Token", TOKEN)
                        .with(request -> {
                            request.setRemoteAddr("192.0.2.1");
                            return request;
                        }))
                .andExpect(status().isForbidden());

        verifyNoInteractions(coordinator);
    }

    @Test
    void exactTokenReturnsAcceptedAndRequestsGracefulShutdown() throws Exception {
        AtomicBoolean committedBeforeCoordinator = new AtomicBoolean();
        doAnswer(invocation -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                committedBeforeCoordinator.set(attributes.getResponse().isCommitted());
            }
            return null;
        }).when(coordinator).requestShutdown();

        mockMvc.perform(post("/api/launcher/shutdown")
                        .header("X-Finance-Launcher-Token", TOKEN))
                .andExpect(status().isAccepted())
                .andExpect(result -> {
                    if (result.getResponse().getContentAsByteArray().length != 0) {
                        throw new AssertionError("shutdown response must not contain a body");
                    }
                });

        verify(coordinator).requestShutdown();
        assertThat(committedBeforeCoordinator).isTrue();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MockCoordinatorConfiguration {

        @Bean
        @Primary
        LauncherShutdownCoordinator coordinator() {
            return Mockito.mock(LauncherShutdownCoordinator.class);
        }
    }
}
