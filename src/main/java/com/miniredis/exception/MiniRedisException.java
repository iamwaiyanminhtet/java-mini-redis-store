package com.miniredis.exception;

/**
 * Base unchecked exception for all Mini-Redis specific errors.
 */
public class MiniRedisException extends RuntimeException {

    public MiniRedisException(String message) {
        super(message);
    }

    public MiniRedisException(String message, Throwable cause) {
        super(message, cause);
    }
}
