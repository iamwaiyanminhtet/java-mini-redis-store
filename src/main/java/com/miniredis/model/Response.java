package com.miniredis.model;

/**
 * Closed hierarchy of responses returned by {@link com.miniredis.store.MiniRedisStore}.
 */
public sealed interface Response
        permits Response.Ok, Response.Value, Response.IntegerValue, Response.NotFound, Response.Error {

    record Ok(String message) implements Response {}

    record Value(String data) implements Response {}

    record IntegerValue(long value) implements Response {}

    record NotFound() implements Response {}

    record Error(String reason) implements Response {}
}
