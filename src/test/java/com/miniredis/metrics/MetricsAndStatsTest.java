package com.miniredis.metrics;

import com.miniredis.model.Command;
import com.miniredis.model.Response;
import com.miniredis.server.MiniRedisServer;
import com.miniredis.store.MiniRedisStore;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricsAndStatsTest {

    @Test
    void keysFiltersByPrefixSortsAlphabeticallyAndIgnoresExpired() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        MiniRedisStore store = new MiniRedisStore(clock);

        store.execute(new Command.Set("user:2", "Bob"));
        store.execute(new Command.Set("user:1", "Ali"));
        store.execute(new Command.Set("user:expired", "Ghost", 5L));
        store.execute(new Command.Set("otp:99", "1234"));

        clock.advance(Duration.ofSeconds(10));

        assertEquals(
                new Response.KeyList(List.of("user:1", "user:2")),
                store.execute(new Command.Keys("user:")));
        assertEquals(
                new Response.KeyList(List.of("otp:99", "user:1", "user:2")),
                store.execute(new Command.Keys("*")));
        assertEquals(
                new Response.KeyList(List.of()),
                store.execute(new Command.Keys("nope:")));
    }

    @Test
    void statsTracksUptimeHitRateExpiredAndPrefixRankingWithTieBreaker() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        MiniRedisStore store = new MiniRedisStore(clock);

        // Insert keys with tied prefix counts (otp=2, user=2) plus a single unprefixed key (other=1).
        store.execute(new Command.Set("user:1", "Ali"));
        store.execute(new Command.Set("user:2", "Bob"));
        store.execute(new Command.Set("otp:1", "1111"));
        store.execute(new Command.Set("otp:2", "2222"));
        store.execute(new Command.Set("plainkey", "hello"));
        store.execute(new Command.Set("temp:1", "bye", 5L));

        // 3 hits + 1 miss = 75.0% hit rate
        store.execute(new Command.Get("user:1"));
        store.execute(new Command.Get("user:2"));
        store.execute(new Command.Get("otp:1"));
        store.execute(new Command.Get("missing"));

        // Advance 30s and trigger active cleanup of temp:1
        clock.advance(Duration.ofSeconds(30));
        assertEquals(1, store.purgeExpired());

        Response response = store.execute(new Command.Stats());
        Response.StatsReport report = assertInstanceOf(Response.StatsReport.class, response);

        assertEquals(
                "uptime=30s | commands=11 | hits=3 | misses=1 | hit_rate=75.0% | expired=1 | active_clients=0 | keys=5 | prefixes=[otp=2, user=2, other=1]",
                report.summary());
    }

    @Test
    void statsHandlesZeroLookupsWithoutDivideByZero() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        MiniRedisStore store = new MiniRedisStore(clock);

        Response.StatsReport report = assertInstanceOf(
                Response.StatsReport.class,
                store.execute(new Command.Stats()));

        assertTrue(report.summary().contains("hit_rate=0.0%"));
        assertTrue(report.summary().contains("keys=0"));
        assertTrue(report.summary().contains("prefixes=[]"));
    }

    @Test
    void tcpServerTracksLiveActiveClientsInStats() throws Exception {
        MiniRedisStore store = new MiniRedisStore();
        MiniRedisServer server = new MiniRedisServer(0, 10, store);
        Thread.ofVirtual().name("stats-test-server").start(() -> {
            try {
                server.start();
            } catch (IOException ignored) {
            }
        });
        server.awaitReady();

        try (server;
             Socket s1 = new Socket("127.0.0.1", server.getLocalPort());
             Socket s2 = new Socket("127.0.0.1", server.getLocalPort())) {

            s1.setSoTimeout(2000);
            s2.setSoTimeout(2000);

            var out1 = new PrintWriter(new OutputStreamWriter(s1.getOutputStream(), StandardCharsets.UTF_8), true);
            var in1 = new BufferedReader(new InputStreamReader(s1.getInputStream(), StandardCharsets.UTF_8));
            var out2 = new PrintWriter(new OutputStreamWriter(s2.getOutputStream(), StandardCharsets.UTF_8), true);
            var in2 = new BufferedReader(new InputStreamReader(s2.getInputStream(), StandardCharsets.UTF_8));

            out1.println("SET user:1 Ali");
            assertEquals("OK", in1.readLine());
            out2.println("PING");
            assertEquals("PONG", in2.readLine());

            out1.println("STATS");
            String statsLine = in1.readLine();
            assertTrue(statsLine.contains("active_clients=2"), "Expected active_clients=2 in: " + statsLine);
            assertTrue(statsLine.contains("prefixes=[user=1]"), "Expected prefixes=[user=1] in: " + statsLine);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
