package com.miniredis.model;

import java.util.Objects;

/**
 * Holds a single stored value in the in-memory key-value store.
 * Milestone 2 will extend this record with expiration metadata (TTL).
 */
public record CacheEntry(String value) {

    public CacheEntry {
        Objects.requireNonNull(value, "value must not be null");
    }
}
