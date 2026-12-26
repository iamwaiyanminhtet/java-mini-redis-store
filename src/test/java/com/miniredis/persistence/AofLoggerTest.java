package com.miniredis.persistence;

import com.miniredis.exception.PersistenceException;
import com.miniredis.model.Command;
import com.miniredis.model.Response;
import com.miniredis.protocol.CommandParser;
import com.miniredis.store.MiniRedisStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

class AofLoggerTest {

    @TempDir
    Path tempDir;

    @Test
    void replaysWritesIncludingSpacesDeleteAndPersistAfterRestart() {
        Path aofFile = tempDir.resolve("appendonly.aof");
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        CommandParser parser = new CommandParser();

        // Session 1: write several commands, then shut down.
        try (AofLogger aof1 = new AofLogger(aofFile)) {
            MiniRedisStore store1 = new MiniRedisStore(clock, aof1);
            store1.execute(new Command.Set("hero", "batman"));
            store1.execute(new Command.Set("quote", "say \"hello world\""));
            store1.execute(new Command.Set("temp", "gone"));
            store1.execute(new Command.Delete("temp"));
            store1.execute(new Command.Set("session", "keep-me", 10L));
            store1.execute(new Command.Persist("session"));
        }

        // Session 2: brand-new empty store replays the AOF file after 5 minutes.
        clock.advance(Duration.ofMinutes(5));
        try (AofLogger aof2 = new AofLogger(aofFile)) {
            MiniRedisStore store2 = new MiniRedisStore(clock, aof2);
            int replayed = aof2.replay(store2, parser);

            assertEquals(6, replayed);
            assertEquals(new Response.Value("batman"), store2.execute(new Command.Get("hero")));
            assertEquals(new Response.Value("say \"hello world\""), store2.execute(new Command.Get("quote")));
            assertEquals(new Response.NotFound(), store2.execute(new Command.Get("temp")));
            assertEquals(new Response.Value("keep-me"), store2.execute(new Command.Get("session")));
            assertEquals(new Response.IntegerValue(-1), store2.execute(new Command.Ttl("session")));
        }
    }

    @Test
    void expiredKeysDoNotResurrectAfterRestart() {
        Path aofFile = tempDir.resolve("appendonly.aof");
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        CommandParser parser = new CommandParser();

        // Session 1: save two expiring keys (one via SET EX, one via EXPIRE).
        try (AofLogger aof1 = new AofLogger(aofFile)) {
            MiniRedisStore store1 = new MiniRedisStore(clock, aof1);
            store1.execute(new Command.Set("otp", "1234", 60L));
            store1.execute(new Command.Set("token", "xyz"));
            store1.execute(new Command.Expire("token", 30));
            store1.execute(new Command.Set("still-valid", "yes", 300L));
        }

        // Server was offline for 2 minutes (120 seconds).
        clock.advance(Duration.ofSeconds(120));

        // Session 2: replay after restart.
        try (AofLogger aof2 = new AofLogger(aofFile)) {
            MiniRedisStore store2 = new MiniRedisStore(clock, aof2);
            aof2.replay(store2, parser);

            assertEquals(new Response.NotFound(), store2.execute(new Command.Get("otp")));
            assertEquals(new Response.NotFound(), store2.execute(new Command.Get("token")));
            assertEquals(new Response.Value("yes"), store2.execute(new Command.Get("still-valid")));
            assertEquals(new Response.IntegerValue(180), store2.execute(new Command.Ttl("still-valid")));
        }
    }

    @Test
    void replayDoesNotDuplicateLinesInAofFile() throws IOException {
        Path aofFile = tempDir.resolve("appendonly.aof");
        CommandParser parser = new CommandParser();

        try (AofLogger aof1 = new AofLogger(aofFile)) {
            MiniRedisStore store1 = new MiniRedisStore(Clock.systemUTC(), aof1);
            store1.execute(new Command.Set("a", "1"));
            store1.execute(new Command.Set("b", "2"));
        }

        List<String> linesBeforeReplay = Files.readAllLines(aofFile);
        assertEquals(2, linesBeforeReplay.size());

        try (AofLogger aof2 = new AofLogger(aofFile)) {
            MiniRedisStore store2 = new MiniRedisStore(Clock.systemUTC(), aof2);
            assertEquals(2, aof2.replay(store2, parser));
        }

        List<String> linesAfterReplay = Files.readAllLines(aofFile);
        assertEquals(2, linesAfterReplay.size());
    }

    @Test
    void readOnlyAndFailedCommandsAreNotLogged() throws IOException {
        Path aofFile = tempDir.resolve("appendonly.aof");

        try (AofLogger aof = new AofLogger(aofFile)) {
            MiniRedisStore store = new MiniRedisStore(Clock.systemUTC(), aof);
            store.execute(new Command.Ping());
            store.execute(new Command.Get("missing"));
            store.execute(new Command.Exists("missing"));
            store.execute(new Command.Ttl("missing"));
            store.execute(new Command.Delete("missing"));
            store.execute(new Command.Expire("missing", 10));
            store.execute(new Command.Set("bad", "val", -5L));
        }

        assertEquals(List.of(), Files.readAllLines(aofFile));
    }

    @Test
    void persistenceExceptionChainsUnderlyingIoException() {
        IOException rootCause = new IOException("Disk full");
        PersistenceException ex = new PersistenceException("Failed to write AOF", rootCause);

        assertInstanceOf(PersistenceException.class, ex);
        assertSame(rootCause, ex.getCause());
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
