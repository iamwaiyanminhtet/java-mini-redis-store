package com.miniredis.store;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Background janitor that periodically removes unread expired keys from {@link MiniRedisStore}.
 */
public class TtlSweeper implements AutoCloseable {

    private final MiniRedisStore store;
    private final Duration interval;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean started = new AtomicBoolean(false);

    public TtlSweeper(MiniRedisStore store, Duration interval) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.interval = Objects.requireNonNull(interval, "interval must not be null");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive");
        }

        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ttl-sweeper");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        if (started.compareAndSet(false, true)) {
            long intervalMillis = interval.toMillis();
            scheduler.scheduleAtFixedRate(this::sweep, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
        }
    }

    private void sweep() {
        try {
            int removed = store.purgeExpired();
            if (removed > 0) {
                System.out.println("[TtlSweeper] Purged " + removed + " expired key(s)");
            }
        } catch (Exception e) {
            // Never let an uncaught exception escape; otherwise ScheduledExecutorService stops future runs.
            System.err.println("[TtlSweeper] Error during sweep: " + e.getMessage());
        }
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
    }
}
