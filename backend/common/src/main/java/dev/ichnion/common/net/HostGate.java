package dev.ichnion.common.net;

import java.time.Duration;

/** Spaces out requests to one host across all workers. */
@FunctionalInterface
public interface HostGate {
    /** Waits briefly for a slot, or throws HOST_BUSY when the wait would be long. */
    void acquire(String host, Duration spacing);
}
