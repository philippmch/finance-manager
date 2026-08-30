package com.example.finance.service;

import com.example.finance.config.LauncherShutdownTokenCondition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Production shutdown implementation. The controller commits the HTTP 202
 * before this coordinator is invoked; a dedicated non-daemon worker then
 * closes the context and must finish its JPA/H2 destruction callbacks before
 * the JVM can naturally exit.
 */
@Component
@Conditional(LauncherShutdownTokenCondition.class)
public class SpringContextShutdownCoordinator
        implements LauncherShutdownCoordinator, ApplicationContextAware {

    private static final Logger LOGGER = LoggerFactory.getLogger(SpringContextShutdownCoordinator.class);

    private final String configuredToken;
    private final String configuredAcknowledgementPath;
    private final ShutdownAcknowledgementWriter acknowledgementWriter;
    private final AtomicBoolean requested = new AtomicBoolean();
    private volatile ConfigurableApplicationContext applicationContext;

    @Autowired
    public SpringContextShutdownCoordinator(
            @Value("${finance.launcher.shutdown-token:${FINANCE_LAUNCHER_SHUTDOWN_TOKEN:}}")
            String configuredToken,
            @Value("${finance.launcher.shutdown-ack-file:${FINANCE_LAUNCHER_SHUTDOWN_ACK_FILE:}}")
            String configuredAcknowledgementPath) {
        this(configuredToken, configuredAcknowledgementPath,
                SpringContextShutdownCoordinator::writeAcknowledgement);
    }

    SpringContextShutdownCoordinator(
            String configuredToken,
            String configuredAcknowledgementPath,
            ShutdownAcknowledgementWriter acknowledgementWriter) {
        this.configuredToken = configuredToken;
        this.configuredAcknowledgementPath = configuredAcknowledgementPath;
        this.acknowledgementWriter = acknowledgementWriter;
    }

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) {
        if (applicationContext instanceof ConfigurableApplicationContext configurable) {
            this.applicationContext = configurable;
        }
    }

    @Override
    public void requestShutdown() {
        if (!requested.compareAndSet(false, true)) {
            return;
        }

        ConfigurableApplicationContext context = applicationContext;
        if (context == null) {
            return;
        }

        LOGGER.info("Graceful launcher shutdown requested; acknowledgement configured: {}",
                configuredAcknowledgementPath != null && !configuredAcknowledgementPath.isBlank());

        Thread shutdownThread = new Thread(() -> {
            try {
                context.close();
            } catch (RuntimeException ignored) {
                LOGGER.warn("Spring context shutdown did not complete; no launcher acknowledgement was written");
                return;
            }

            if (configuredAcknowledgementPath == null
                    || configuredAcknowledgementPath.isBlank()) {
                return;
            }

            try {
                acknowledgementWriter.write(
                        Path.of(configuredAcknowledgementPath), configuredToken);
            } catch (IOException | RuntimeException ignored) {
                // Do not include the private path, exception, or token.
                LOGGER.warn("Launcher shutdown completed, but its acknowledgement could not be written");
                return;
            }
            LOGGER.info("Launcher shutdown completed and was acknowledged");
        }, "finance-launcher-shutdown");
        // Servlet workers may themselves be daemon threads. Thread daemon
        // status is inherited by default, so set this explicitly to ensure
        // the JVM cannot exit between context.close() and the durable ack.
        shutdownThread.setDaemon(false);
        shutdownThread.start();
    }

    /**
     * Creates a new, durable acknowledgement file without overwriting an
     * existing signal. Partial files are removed when possible so a failed
     * write cannot be mistaken for a completed acknowledgement.
     */
    static void writeAcknowledgement(Path acknowledgementPath, String token)
            throws IOException {
        Path target = acknowledgementPath.toAbsolutePath().normalize();
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        boolean created = false;
        try {
            try (FileChannel channel = FileChannel.open(
                    target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                created = true;
                ByteBuffer content = ByteBuffer.wrap(token.getBytes(StandardCharsets.UTF_8));
                while (content.hasRemaining()) {
                    channel.write(content);
                }
                channel.force(true);
            }
        } catch (IOException | RuntimeException failure) {
            if (created) {
                try {
                    Files.deleteIfExists(target);
                } catch (IOException ignored) {
                    // Best effort cleanup; do not expose token or file data.
                }
            }
            throw failure;
        }
    }
}
