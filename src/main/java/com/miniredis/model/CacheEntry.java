package com.miniredis.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Holds a stored value and an optional expiration timestamp.
 * A {@code null} {@code expiresAt} means the key never expires.
 */
public record CacheEntry(String value, Instant expiresAt) {

    public CacheEntry {
        Objects.requireNonNull(value, "value must not be null");
    }

    public CacheEntry(String value) {
        this(value, null);
    }

    public boolean hasExpiration() {
        return expiresAt != null;
    }

    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return expiresAt != null && !now.isBefore(expiresAt);
    }

    public CacheEntry withExpiresAt(Instant newExpiresAt) {
        return new CacheEntry(value, newExpiresAt);
    }
}
