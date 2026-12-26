package com.miniredis.model;

import java.time.Instant;

/**
 * Closed hierarchy of commands supported by Mini-Redis.
 */
public sealed interface Command
        permits Command.Set, Command.SetAt, Command.Get, Command.Delete, Command.Ping,
                Command.Expire, Command.ExpireAt, Command.Ttl, Command.Persist, Command.Exists,
                Command.Keys, Command.Stats {

    record Set(String key, String value, Long ttlSeconds) implements Command {
        public Set(String key, String value) {
            this(key, value, null);
        }
    }

    /**
     * Sets a key with an absolute expiration timestamp (used for AOF PXAT replay).
     */
    record SetAt(String key, String value, Instant expiresAt) implements Command {}

    record Get(String key) implements Command {}

    record Delete(String key) implements Command {}

    record Ping() implements Command {}

    record Expire(String key, long seconds) implements Command {}

    /**
     * Updates a key's expiration to an absolute timestamp (used for AOF PEXPIREAT replay).
     */
    record ExpireAt(String key, Instant expiresAt) implements Command {}

    record Ttl(String key) implements Command {}

    record Persist(String key) implements Command {}

    record Exists(String key) implements Command {}

    record Keys(String prefix) implements Command {
        public Keys {
            if (prefix == null || prefix.equals("*")) {
                prefix = "";
            }
        }

        public Keys() {
            this("");
        }
    }

    record Stats() implements Command {}
}
