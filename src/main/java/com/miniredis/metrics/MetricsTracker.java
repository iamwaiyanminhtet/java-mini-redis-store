package com.miniredis.metrics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lock-free server metrics tracker ("The Clicker Counter").
 * Uses {@link AtomicLong} so many virtual threads can update counters concurrently without locks.
 */
public class MetricsTracker {

    private final Clock clock;
    private final Instant startTime;
    private final AtomicLong hits = new AtomicLong(0);
    private final AtomicLong misses = new AtomicLong(0);
    private final AtomicLong totalCommands = new AtomicLong(0);
    private final AtomicLong expiredKeys = new AtomicLong(0);
    private final AtomicLong activeClients = new AtomicLong(0);

    public MetricsTracker() {
        this(Clock.systemUTC());
    }

    public MetricsTracker(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.startTime = clock.instant();
    }

    public void recordCommand() {
        totalCommands.incrementAndGet();
    }

    public void recordHit() {
        hits.incrementAndGet();
    }

    public void recordMiss() {
        misses.incrementAndGet();
    }

    public void recordExpired(long count) {
        if (count > 0) {
            expiredKeys.addAndGet(count);
        }
    }

    public void clientConnected() {
        activeClients.incrementAndGet();
    }

    public void clientDisconnected() {
        activeClients.decrementAndGet();
    }

    public long getHits() {
        return hits.get();
    }

    public long getMisses() {
        return misses.get();
    }

    public long getTotalCommands() {
        return totalCommands.get();
    }

    public long getExpiredKeys() {
        return expiredKeys.get();
    }

    public long getActiveClients() {
        return activeClients.get();
    }

    public Duration getUptime() {
        Duration uptime = Duration.between(startTime, clock.instant());
        return uptime.isNegative() ? Duration.ZERO : uptime;
    }

    public double getHitRatePercent() {
        long hitCount = hits.get();
        long totalLookups = hitCount + misses.get();
        if (totalLookups == 0) {
            return 0.0;
        }
        return (hitCount * 100.0) / totalLookups;
    }
}
