package com.miniredis.model;

/**
 * Closed hierarchy of commands supported by Mini-Redis.
 */
public sealed interface Command
        permits Command.Set, Command.Get, Command.Delete, Command.Ping,
                Command.Expire, Command.Ttl, Command.Persist, Command.Exists {

    record Set(String key, String value, Long ttlSeconds) implements Command {
        public Set(String key, String value) {
            this(key, value, null);
        }
    }

    record Get(String key) implements Command {}

    record Delete(String key) implements Command {}

    record Ping() implements Command {}

    record Expire(String key, long seconds) implements Command {}

    record Ttl(String key) implements Command {}

    record Persist(String key) implements Command {}

    record Exists(String key) implements Command {}
}
