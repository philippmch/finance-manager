package com.example.finance.service;

import java.io.IOException;
import java.nio.file.Path;

/** Internal seam for testing the post-shutdown acknowledgement safely. */
@FunctionalInterface
interface ShutdownAcknowledgementWriter {

    void write(Path path, String token) throws IOException;
}
