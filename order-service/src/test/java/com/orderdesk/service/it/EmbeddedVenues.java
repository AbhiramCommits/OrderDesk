package com.orderdesk.service.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.orderdesk.sim.config.VenueConfigLoader;
import com.orderdesk.sim.venue.VenueServer;

/**
 * Starts the real exchange-sim venue acceptors in-process for integration
 * tests. Ports 19901-19904 are reserved for tests (see venues-test.yml).
 */
public final class EmbeddedVenues {

    private static VenueServer server;

    private EmbeddedVenues() {
    }

    public static synchronized void start() {
        if (server != null) {
            return;
        }
        try {
            Path data = Files.createTempDirectory("orderdesk-sim-test");
            server = new VenueServer(new VenueConfigLoader("classpath:venues-test.yml"), data.toString());
            server.start();
        } catch (IOException e) {
            throw new IllegalStateException("cannot create embedded venue data dir", e);
        }
    }

    public static synchronized void stop() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }
}
