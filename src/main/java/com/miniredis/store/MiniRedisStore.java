package com.miniredis.store;

import com.miniredis.metrics.MetricsTracker;
import com.miniredis.model.CacheEntry;
import com.miniredis.model.Command;
import com.miniredis.model.Response;
import com.miniredis.persistence.AofLogger;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Thread-safe in-memory key-value store with TTL expiration, AOF logging, and live metrics.
 */
public class MiniRedisStore {

    private final ConcurrentHashMap<String, CacheEntry> store = new ConcurrentHashMap<>();
    private final Clock clock;
    private final AofLogger aofLogger;
    private final MetricsTracker metrics;

    public MiniRedisStore() {
        this(Clock.systemUTC(), null);
    }

    public MiniRedisStore(Clock clock) {
        this(clock, null);
    }

    public MiniRedisStore(Clock clock, AofLogger aofLogger) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.aofLogger = aofLogger;
        this.metrics = new MetricsTracker(this.clock);
    }

    public MetricsTracker getMetrics() {
        return metrics;
    }

    /**
     * Executes a command and appends successful write commands to the AOF logger (if configured).
     */
    public Response execute(Command command) {
        return executeInternal(command, false);
    }

    /**
     * Executes a command during AOF startup replay without writing it back to the AOF file.
     * Replay mode preserves intermediate historical timestamps until replay finishes and
     * {@link #purgeExpired()} sweeps any keys still expired at current wall-clock time.
     */
    public Response executeReplay(Command command) {
        return executeInternal(command, true);
    }

    private Response executeInternal(Command command, boolean replayMode) {
        if (command == null) {
            return new Response.Error("Command cannot be null");
        }

        if (!replayMode) {
            metrics.recordCommand();
        }

        Instant now = clock.instant();
        Response response = switch (command) {
            case Command.Set(var key, var value, var ttl) when ttl != null && ttl <= 0 ->
                    new Response.Error("TTL must be greater than 0");
            case Command.Set(var key, var value, var ttl) -> handleSet(key, value, ttl, now);
            case Command.SetAt(var key, var value, var expiresAt) -> handleSetAt(key, value, expiresAt, now, replayMode);
            case Command.Get(var key) -> handleGet(key, now, replayMode);
            case Command.Delete(var key) -> handleDelete(key, now);
            case Command.Ping() -> new Response.Ok("PONG");
            case Command.Expire(var key, var seconds) when seconds <= 0 ->
                    new Response.Error("TTL must be greater than 0");
            case Command.Expire(var key, var seconds) -> handleExpire(key, seconds, now);
            case Command.ExpireAt(var key, var expiresAt) -> handleExpireAt(key, expiresAt, now, replayMode);
            case Command.Ttl(var key) -> handleTtl(key, now);
            case Command.Persist(var key) -> handlePersist(key, now, replayMode);
            case Command.Exists(var key) -> handleExists(key, now);
            case Command.Keys(var prefix) -> handleKeys(prefix, now);
            case Command.Stats() -> handleStats(now);
        };

        if (!replayMode && aofLogger != null && response instanceof Response.Ok) {
            aofLogger.append(command, now);
        }

        return response;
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
        metrics.recordExpired(removedCount);
        return removedCount;
    }

    /**
     * Returns the raw number of entries currently held in the underlying map
     * (including any unread expired entries not yet swept).
     */
    public int size() {
        return store.size();
    }

    private Response handleSet(String key, String value, Long ttlSeconds, Instant now) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }
        if (value == null) {
            return new Response.Error("Value must not be null");
        }

        Instant expiresAt = (ttlSeconds == null) ? null : now.plusSeconds(ttlSeconds);
        store.put(key, new CacheEntry(value, expiresAt));
        return new Response.Ok("OK");
    }

    private Response handleSetAt(String key, String value, Instant expiresAt, Instant now, boolean replayMode) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }
        if (value == null) {
            return new Response.Error("Value must not be null");
        }

        if (!replayMode && expiresAt != null && !now.isBefore(expiresAt)) {
            store.remove(key);
            return new Response.Ok("OK");
        }

        store.put(key, new CacheEntry(value, expiresAt));
        return new Response.Ok("OK");
    }

    private Response handleGet(String key, Instant now, boolean replayMode) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry entry = getLiveEntry(key, now);
        if (entry == null) {
            if (!replayMode) {
                metrics.recordMiss();
            }
            return new Response.NotFound();
        }
        if (!replayMode) {
            metrics.recordHit();
        }
        return new Response.Value(entry.value());
    }

    private Response handleDelete(String key, Instant now) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry removed = store.remove(key);
        if (removed == null || removed.isExpired(now)) {
            if (removed != null) {
                metrics.recordExpired(1);
            }
            return new Response.NotFound();
        }
        return new Response.Ok("OK");
    }

    private Response handleExpire(String key, long seconds, Instant now) {
        return handleExpireAt(key, now.plusSeconds(seconds), now, false);
    }

    private Response handleExpireAt(String key, Instant expiresAt, Instant now, boolean replayMode) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }
        if (expiresAt == null) {
            return new Response.Error("Expiration timestamp must not be null");
        }

        CacheEntry updated = store.compute(key, (k, existing) -> {
            if (existing == null || (!replayMode && existing.isExpired(now))) {
                return null;
            }
            if (!replayMode && !now.isBefore(expiresAt)) {
                return null;
            }
            return existing.withExpiresAt(expiresAt);
        });

        return (updated == null) ? new Response.NotFound() : new Response.Ok("OK");
    }

    private Response handleTtl(String key, Instant now) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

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

    private Response handlePersist(String key, Instant now, boolean replayMode) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry updated = store.compute(key, (k, existing) -> {
            if (existing == null || (!replayMode && existing.isExpired(now))) {
                return null;
            }
            return existing.withExpiresAt(null);
        });

        return (updated == null) ? new Response.NotFound() : new Response.Ok("OK");
    }

    private Response handleExists(String key, Instant now) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry entry = getLiveEntry(key, now);
        return new Response.IntegerValue(entry != null ? 1 : 0);
    }

    private Response handleKeys(String prefix, Instant now) {
        List<String> matchingKeys = store.entrySet().stream()
                .filter(entry -> !entry.getValue().isExpired(now))
                .map(Map.Entry::getKey)
                .filter(key -> key.startsWith(prefix))
                .sorted()
                .toList();

        return new Response.KeyList(matchingKeys);
    }

    private Response handleStats(Instant now) {
        List<String> liveKeys = store.entrySet().stream()
                .filter(entry -> !entry.getValue().isExpired(now))
                .map(Map.Entry::getKey)
                .toList();

        // Group live keys by prefix (text before ':'), count each group, then rank with TreeSet.
        TreeSet<Map.Entry<String, Long>> rankedPrefixes = liveKeys.stream()
                .collect(Collectors.collectingAndThen(
                        Collectors.groupingBy(this::extractPrefix, Collectors.counting()),
                        this::rankPrefixes));

        String formattedPrefixes = rankedPrefixes.stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining(", ", "[", "]"));

        String summary = String.format(
                Locale.ROOT,
                "uptime=%ds | commands=%d | hits=%d | misses=%d | hit_rate=%.1f%% | expired=%d | active_clients=%d | keys=%d | prefixes=%s",
                metrics.getUptime().toSeconds(),
                metrics.getTotalCommands(),
                metrics.getHits(),
                metrics.getMisses(),
                metrics.getHitRatePercent(),
                metrics.getExpiredKeys(),
                metrics.getActiveClients(),
                liveKeys.size(),
                formattedPrefixes);

        return new Response.StatsReport(summary);
    }

    private String extractPrefix(String key) {
        int colonIndex = key.indexOf(':');
        return (colonIndex > 0) ? key.substring(0, colonIndex) : "other";
    }

    private TreeSet<Map.Entry<String, Long>> rankPrefixes(Map<String, Long> prefixCounts) {
        // Tie-breaker (.thenComparing) is critical so TreeSet never drops two prefixes with equal counts!
        Comparator<Map.Entry<String, Long>> byCountDescThenName = Comparator
                .comparingLong(Map.Entry<String, Long>::getValue).reversed()
                .thenComparing(Map.Entry::getKey);

        TreeSet<Map.Entry<String, Long>> ranked = new TreeSet<>(byCountDescThenName);
        ranked.addAll(prefixCounts.entrySet());
        return ranked;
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
            if (store.remove(key, entry)) {
                metrics.recordExpired(1);
            }
            return null;
        }
        return entry;
    }

    private boolean isInvalidKey(String key) {
        return key == null || key.isBlank();
    }
}
