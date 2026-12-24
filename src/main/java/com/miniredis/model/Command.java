package com.miniredis.model;

/**
 * Closed hierarchy of commands supported by Mini-Redis.
 */
public sealed interface Command
        permits Command.Set, Command.Get, Command.Delete, Command.Ping {

    record Set(String key, String value) implements Command {}

    record Get(String key) implements Command {}

    record Delete(String key) implements Command {}

    record Ping() implements Command {}
}
