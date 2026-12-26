package com.miniredis.exception;

/**
 * Thrown when reading from or writing to the Append-Only File (AOF) fails.
 * Wraps underlying {@link java.io.IOException} errors via exception chaining.
 */
public class PersistenceException extends MiniRedisException {

    public PersistenceException(String message) {
        super(message);
    }

    public PersistenceException(String message, Throwable cause) {
        super(message, cause);
    }
}
