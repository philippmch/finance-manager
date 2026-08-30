package com.example.finance.controller;

import com.example.finance.config.LauncherShutdownTokenCondition;
import com.example.finance.service.LauncherShutdownCoordinator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Authenticated local-only hook used by the launcher to stop bootRun cleanly.
 * The controller is not registered unless the launcher token is configured.
 */
@RestController
@RequestMapping("/api/launcher")
@Conditional(LauncherShutdownTokenCondition.class)
public class LauncherShutdownController {

    public static final String SHUTDOWN_PATH = "/api/launcher/shutdown";
    public static final String TOKEN_HEADER = "X-Finance-Launcher-Token";

    private final LauncherShutdownCoordinator coordinator;
    private final byte[] configuredToken;

    public LauncherShutdownController(
            LauncherShutdownCoordinator coordinator,
            @Value("${finance.launcher.shutdown-token:${FINANCE_LAUNCHER_SHUTDOWN_TOKEN:}}")
            String configuredToken) {
        this.coordinator = coordinator;
        this.configuredToken = configuredToken.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/shutdown")
    public ResponseEntity<Void> shutdown(
            @RequestHeader(name = TOKEN_HEADER, required = false) String presentedToken,
            HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        if (!isLoopback(request) || !matchesToken(presentedToken)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        // Commit the empty response while the request thread still owns the
        // servlet response. The coordinator may close this application
        // context immediately after it is invoked.
        response.setStatus(HttpServletResponse.SC_ACCEPTED);
        response.setContentLength(0);
        response.flushBuffer();
        coordinator.requestShutdown();
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }

    private boolean matchesToken(String presentedToken) {
        if (presentedToken == null) {
            return false;
        }
        return MessageDigest.isEqual(
                configuredToken,
                presentedToken.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isLoopback(HttpServletRequest request) {
        String remoteAddress = request.getRemoteAddr();
        if (remoteAddress == null || remoteAddress.isBlank()) {
            return false;
        }
        try {
            return InetAddress.getByName(remoteAddress).isLoopbackAddress();
        } catch (UnknownHostException ignored) {
            return false;
        }
    }
}
