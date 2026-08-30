package com.example.finance.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class SpringContextShutdownCoordinatorTests {

    private static final String TOKEN = "launcher-secret-ä";

    @Test
    void closesContextBeforeWritingExactDurableAcknowledgement(@TempDir Path tempDirectory)
            throws Exception {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        CountDownLatch closeReturned = new CountDownLatch(1);
        CountDownLatch acknowledgementWritten = new CountDownLatch(1);
        AtomicBoolean closeRanOnNonDaemonThread = new AtomicBoolean();
        AtomicBoolean writerRanOnNonDaemonThread = new AtomicBoolean();
        AtomicBoolean writerObservedClosedContext = new AtomicBoolean();
        AtomicReference<Path> writtenPath = new AtomicReference<>();
        AtomicReference<String> writtenToken = new AtomicReference<>();

        doAnswer(invocation -> {
            closeRanOnNonDaemonThread.set(!Thread.currentThread().isDaemon());
            closeReturned.countDown();
            return null;
        }).when(context).close();

        ShutdownAcknowledgementWriter writer = (path, token) -> {
            writerRanOnNonDaemonThread.set(!Thread.currentThread().isDaemon());
            writerObservedClosedContext.set(closeReturned.getCount() == 0);
            writtenPath.set(path);
            writtenToken.set(token);
            SpringContextShutdownCoordinator.writeAcknowledgement(path, token);
            acknowledgementWritten.countDown();
        };

        Path acknowledgementPath = tempDirectory.resolve("shutdown.ack");
        SpringContextShutdownCoordinator coordinator =
                new SpringContextShutdownCoordinator(TOKEN, acknowledgementPath.toString(), writer);
        coordinator.setApplicationContext(context);

        Thread daemonRequester = new Thread(coordinator::requestShutdown, "daemon-shutdown-requester");
        daemonRequester.setDaemon(true);
        daemonRequester.start();
        daemonRequester.join(5_000);
        assertThat(daemonRequester.isAlive()).isFalse();

        assertThat(closeReturned.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(acknowledgementWritten.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(closeRanOnNonDaemonThread).isTrue();
        assertThat(writerRanOnNonDaemonThread).isTrue();
        assertThat(writerObservedClosedContext).isTrue();
        assertThat(writtenPath).hasValue(acknowledgementPath);
        assertThat(writtenToken).hasValue(TOKEN);
        assertThat(Files.readString(acknowledgementPath, StandardCharsets.UTF_8))
                .isEqualTo(TOKEN);
    }

    @Test
    void doesNotWriteAcknowledgementWhenContextCloseFails(@TempDir Path tempDirectory)
            throws Exception {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        CountDownLatch closeAttempted = new CountDownLatch(1);
        AtomicBoolean writerCalled = new AtomicBoolean();
        doAnswer(invocation -> {
            closeAttempted.countDown();
            throw new IllegalStateException("close failed");
        }).when(context).close();

        Path acknowledgementPath = tempDirectory.resolve("shutdown.ack");
        ShutdownAcknowledgementWriter writer = (path, token) -> writerCalled.set(true);
        SpringContextShutdownCoordinator coordinator =
                new SpringContextShutdownCoordinator(TOKEN, acknowledgementPath.toString(), writer);
        coordinator.setApplicationContext(context);

        coordinator.requestShutdown();

        assertThat(closeAttempted.await(5, TimeUnit.SECONDS)).isTrue();
        // The failed close returns from the worker without invoking the writer.
        assertThat(writerCalled).isFalse();
        assertThat(Files.exists(acknowledgementPath)).isFalse();
    }

    @Test
    void blankAcknowledgementPathStillClosesWithoutWriting() throws Exception {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        CountDownLatch closeReturned = new CountDownLatch(1);
        AtomicBoolean writerCalled = new AtomicBoolean();
        doAnswer(invocation -> {
            closeReturned.countDown();
            return null;
        }).when(context).close();

        ShutdownAcknowledgementWriter writer = (path, token) -> writerCalled.set(true);
        SpringContextShutdownCoordinator coordinator =
                new SpringContextShutdownCoordinator(TOKEN, "  ", writer);
        coordinator.setApplicationContext(context);

        coordinator.requestShutdown();

        assertThat(closeReturned.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(writerCalled).isFalse();
    }

    @Test
    void durableWriterUsesCreateNewAndDoesNotOverwriteExistingFile(@TempDir Path tempDirectory)
            throws Exception {
        Path acknowledgementPath = tempDirectory.resolve("shutdown.ack");
        Files.writeString(acknowledgementPath, "existing", StandardCharsets.UTF_8);

        org.junit.jupiter.api.Assertions.assertThrows(
                java.nio.file.FileAlreadyExistsException.class,
                () -> SpringContextShutdownCoordinator.writeAcknowledgement(
                        acknowledgementPath, TOKEN));

        assertThat(Files.readString(acknowledgementPath, StandardCharsets.UTF_8))
                .isEqualTo("existing");
    }
}
