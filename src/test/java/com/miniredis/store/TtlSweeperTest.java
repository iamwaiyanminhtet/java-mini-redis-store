package com.miniredis.store;

import com.miniredis.model.Command;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TtlSweeperTest {

    @Test
    void sweeperRemovesUnreadExpiredKeysInBackground() throws InterruptedException {
        var clock = new MiniRedisStoreTest.MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        MiniRedisStore store = new MiniRedisStore(clock);

        store.execute(new Command.Set("unread-expired", "bye", 5L));
        store.execute(new Command.Set("still-alive", "hi", 60L));
        clock.advance(Duration.ofSeconds(10));

        assertEquals(2, store.size());

        try (TtlSweeper sweeper = new TtlSweeper(store, Duration.ofMillis(20))) {
            sweeper.start();

            long deadline = System.currentTimeMillis() + 1000;
            while (store.size() > 1 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
        }

        assertEquals(1, store.size());
    }
}
