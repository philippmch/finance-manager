package com.example.finance.service;

/**
 * Coordinates an orderly application shutdown requested by the local
 * launcher.  This small interface keeps the HTTP boundary independently
 * testable without closing the test application context.
 */
public interface LauncherShutdownCoordinator {

    /**
     * Requests an asynchronous graceful shutdown of the application.
     */
    void requestShutdown();
}
