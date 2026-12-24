package com.miniredis.store;

import com.miniredis.model.CacheEntry;
import com.miniredis.model.Command;
import com.miniredis.model.Response;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory key-value store with lazy and active TTL expiration.
 */
public class MiniRedisStore {

    private final ConcurrentHashMap<String, CacheEntry> store = new ConcurrentHashMap<>();
    private final Clock clock;

    public MiniRedisStore() {
        this(Clock.systemUTC());
    }

    public MiniRedisStore(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public Response execute(Command command) {
        if (command == null) {
            return new Response.Error("Command cannot be null");
        }

        return switch (command) {
            case Command.Set(var key, var value, var ttl) when ttl != null && ttl <= 0 ->
                    new Response.Error("TTL must be greater than 0");
            case Command.Set(var key, var value, var ttl) -> handleSet(key, value, ttl);
            case Command.Get(var key) -> handleGet(key);
            case Command.Delete(var key) -> handleDelete(key);
            case Command.Ping() -> new Response.Ok("PONG");
            case Command.Expire(var key, var seconds) when seconds <= 0 ->
                    new Response.Error("TTL must be greater than 0");
            case Command.Expire(var key, var seconds) -> handleExpire(key, seconds);
            case Command.Ttl(var key) -> handleTtl(key);
            case Command.Persist(var key) -> handlePersist(key);
            case Command.Exists(var key) -> handleExists(key);
        };
    }

    /**
     * Scans the store and atomically removes any entries whose TTL has elapsed.
     * Intended to be called periodically by {@link TtlSweeper}.
     */
    public int purgeExpired() {
        Instant now = clock.instant();
        int removedCount = 0;

        for (var mapEntry : store.entrySet()) {
            String key = mapEntry.getKey();
            CacheEntry entry = mapEntry.getValue();
            if (entry.isExpired(now) && store.remove(key, entry)) {
                removedCount++;
            }
        }
        return removedCount;
    }

    /**
     * Returns the raw number of entries currently held in the underlying map
     * (including any unread expired entries not yet swept).
     */
    public int size() {
        return store.size();
    }

    private Response handleSet(String key, String value, Long ttlSeconds) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }
        if (value == null) {
            return new Response.Error("Value must not be null");
        }

        Instant expiresAt = (ttlSeconds == null) ? null : clock.instant().plusSeconds(ttlSeconds);
        store.put(key, new CacheEntry(value, expiresAt));
        return new Response.Ok("OK");
    }

    private Response handleGet(String key) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry entry = getLiveEntry(key, clock.instant());
        if (entry == null) {
            return new Response.NotFound();
        }
        return new Response.Value(entry.value());
    }

    private Response handleDelete(String key) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry removed = store.remove(key);
        if (removed == null || removed.isExpired(clock.instant())) {
            return new Response.NotFound();
        }
        return new Response.Ok("OK");
    }

    private Response handleExpire(String key, long seconds) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        Instant now = clock.instant();
        CacheEntry updated = store.compute(key, (k, existing) -> {
            if (existing == null || existing.isExpired(now)) {
                return null;
            }
            return existing.withExpiresAt(now.plusSeconds(seconds));
        });

        return (updated == null) ? new Response.NotFound() : new Response.Ok("OK");
    }

    private Response handleTtl(String key) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        Instant now = clock.instant();
        CacheEntry entry = getLiveEntry(key, now);
        if (entry == null) {
            return new Response.IntegerValue(-2);
        }
        if (!entry.hasExpiration()) {
            return new Response.IntegerValue(-1);
        }

        long remainingSeconds = Duration.between(now, entry.expiresAt()).toSeconds();
        return new Response.IntegerValue(Math.max(0, remainingSeconds));
    }

    private Response handlePersist(String key) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        Instant now = clock.instant();
        CacheEntry updated = store.compute(key, (k, existing) -> {
            if (existing == null || existing.isExpired(now)) {
                return null;
            }
            return existing.withExpiresAt(null);
        });

        return (updated == null) ? new Response.NotFound() : new Response.Ok("OK");
    }

    private Response handleExists(String key) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry entry = getLiveEntry(key, clock.instant());
        return new Response.IntegerValue(entry != null ? 1 : 0);
    }

    /**
     * Looks up a key and performs atomic lazy expiration if its timer has elapsed.
     */
    private CacheEntry getLiveEntry(String key, Instant now) {
        CacheEntry entry = store.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired(now)) {
            store.remove(key, entry);
            return null;
        }
        return entry;
    }

    private boolean isInvalidKey(String key) {
        return key == null || key.isBlank();
    }
}
