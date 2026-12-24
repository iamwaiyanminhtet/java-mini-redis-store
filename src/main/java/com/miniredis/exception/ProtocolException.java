package com.miniredis.exception;

/**
 * Thrown when a raw text command has invalid syntax or bad arguments.
 */
public class ProtocolException extends MiniRedisException {

    public ProtocolException(String message) {
        super(message);
    }
}
