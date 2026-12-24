package com.miniredis.store;

import com.miniredis.model.Command;
import com.miniredis.model.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class MiniRedisStoreTest {

    private MutableClock clock;
    private MiniRedisStore store;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        store = new MiniRedisStore(clock);
    }

    @Test
    void pingReturnsPong() {
        Response response = store.execute(new Command.Ping());
        assertEquals(new Response.Ok("PONG"), response);
    }

    @Test
    void setAndGetReturnsValue() {
        Response setResponse = store.execute(new Command.Set("name", "Ali"));
        Response getResponse = store.execute(new Command.Get("name"));

        assertEquals(new Response.Ok("OK"), setResponse);
        assertEquals(new Response.Value("Ali"), getResponse);
        assertEquals(1, store.size());
    }

    @Test
    void setOverwritesExistingValue() {
        store.execute(new Command.Set("snack:ali", "cookies"));
        store.execute(new Command.Set("snack:ali", "brownies"));

        assertEquals(new Response.Value("brownies"), store.execute(new Command.Get("snack:ali")));
        assertEquals(1, store.size());
    }

    @Test
    void getMissingKeyReturnsNotFound() {
        Response response = store.execute(new Command.Get("does-not-exist"));
        assertEquals(new Response.NotFound(), response);
    }

    @Test
    void deleteExistingKeyRemovesEntry() {
        store.execute(new Command.Set("temp", "123"));

        Response deleteResponse = store.execute(new Command.Delete("temp"));
        Response getResponse = store.execute(new Command.Get("temp"));

        assertEquals(new Response.Ok("OK"), deleteResponse);
        assertEquals(new Response.NotFound(), getResponse);
        assertEquals(0, store.size());
    }

    @Test
    void deleteMissingKeyReturnsNotFound() {
        Response response = store.execute(new Command.Delete("missing"));
        assertEquals(new Response.NotFound(), response);
    }

    @Test
    void invalidInputReturnsError() {
        assertInstanceOf(Response.Error.class, store.execute(null));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Set(null, "val")));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Set("   ", "val")));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Set("key", null)));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Get("")));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Delete("  ")));
        assertEquals(0, store.size());
    }

    @Test
    void setWithTtlExpiresLazilyAfterDuration() {
        store.execute(new Command.Set("otp:1", "4242", 10L));

        clock.advance(Duration.ofSeconds(9));
        assertEquals(new Response.Value("4242"), store.execute(new Command.Get("otp:1")));

        clock.advance(Duration.ofSeconds(1));
        assertEquals(new Response.NotFound(), store.execute(new Command.Get("otp:1")));
        assertEquals(0, store.size());
    }

    @Test
    void nonPositiveTtlIsRejectedByWhenGuard() {
        assertInstanceOf(Response.Error.class, store.execute(new Command.Set("k", "v", 0L)));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Set("k", "v", -10L)));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Expire("k", 0)));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Expire("k", -5)));
        assertEquals(0, store.size());
    }

    @Test
    void expireUpdatesTtlAndRejectsMissingOrExpiredKeys() {
        assertEquals(new Response.NotFound(), store.execute(new Command.Expire("missing", 5)));

        store.execute(new Command.Set("token", "abc"));
        assertEquals(new Response.Ok("OK"), store.execute(new Command.Expire("token", 5)));

        clock.advance(Duration.ofSeconds(6));
        assertEquals(new Response.NotFound(), store.execute(new Command.Expire("token", 10)));
        assertEquals(0, store.size());
    }

    @Test
    void ttlReturnsRemainingSecondsMinusOneOrMinusTwo() {
        assertEquals(new Response.IntegerValue(-2), store.execute(new Command.Ttl("missing")));

        store.execute(new Command.Set("permanent", "yes"));
        assertEquals(new Response.IntegerValue(-1), store.execute(new Command.Ttl("permanent")));

        store.execute(new Command.Set("short", "val", 30L));
        clock.advance(Duration.ofSeconds(12));
        assertEquals(new Response.IntegerValue(18), store.execute(new Command.Ttl("short")));

        clock.advance(Duration.ofSeconds(20));
        assertEquals(new Response.IntegerValue(-2), store.execute(new Command.Ttl("short")));
    }

    @Test
    void persistClearsExpiration() {
        store.execute(new Command.Set("session", "xyz", 5L));
        assertEquals(new Response.Ok("OK"), store.execute(new Command.Persist("session")));
        assertEquals(new Response.IntegerValue(-1), store.execute(new Command.Ttl("session")));

        clock.advance(Duration.ofSeconds(100));
        assertEquals(new Response.Value("xyz"), store.execute(new Command.Get("session")));
        assertEquals(new Response.NotFound(), store.execute(new Command.Persist("missing")));
    }

    @Test
    void existsReflectsLiveAndExpiredKeys() {
        assertEquals(new Response.IntegerValue(0), store.execute(new Command.Exists("k")));

        store.execute(new Command.Set("k", "v", 5L));
        assertEquals(new Response.IntegerValue(1), store.execute(new Command.Exists("k")));

        clock.advance(Duration.ofSeconds(5));
        assertEquals(new Response.IntegerValue(0), store.execute(new Command.Exists("k")));
        assertEquals(0, store.size());
    }

    @Test
    void deleteOnExpiredKeyReturnsNotFound() {
        store.execute(new Command.Set("old", "v", 2L));
        clock.advance(Duration.ofSeconds(3));

        assertEquals(new Response.NotFound(), store.execute(new Command.Delete("old")));
        assertEquals(0, store.size());
    }

    @Test
    void purgeExpiredRemovesOnlyExpiredKeys() {
        store.execute(new Command.Set("keep-forever", "a"));
        store.execute(new Command.Set("keep-live", "b", 60L));
        store.execute(new Command.Set("drop-1", "c", 5L));
        store.execute(new Command.Set("drop-2", "d", 10L));

        clock.advance(Duration.ofSeconds(10));
        int purged = store.purgeExpired();

        assertEquals(2, purged);
        assertEquals(2, store.size());
        assertEquals(new Response.Value("a"), store.execute(new Command.Get("keep-forever")));
        assertEquals(new Response.Value("b"), store.execute(new Command.Get("keep-live")));
    }

    /**
     * Controllable clock for fast, deterministic TTL unit tests without Thread.sleep.
     */
    static final class MutableClock extends Clock {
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
