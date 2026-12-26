package com.miniredis.model;

import java.util.List;
import java.util.Objects;

/**
 * Closed hierarchy of responses returned by {@link com.miniredis.store.MiniRedisStore}.
 */
public sealed interface Response
        permits Response.Ok, Response.Value, Response.IntegerValue,
                Response.KeyList, Response.StatsReport, Response.NotFound, Response.Error {

    record Ok(String message) implements Response {}

    record Value(String data) implements Response {}

    record IntegerValue(long value) implements Response {}

    record KeyList(List<String> keys) implements Response {
        public KeyList {
            keys = List.copyOf(Objects.requireNonNull(keys, "keys must not be null"));
        }
    }

    record StatsReport(String summary) implements Response {
        public StatsReport {
            Objects.requireNonNull(summary, "summary must not be null");
        }
    }

    record NotFound() implements Response {}

    record Error(String reason) implements Response {}
}
