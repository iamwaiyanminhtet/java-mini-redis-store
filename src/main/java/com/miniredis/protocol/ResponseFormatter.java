package com.miniredis.protocol;

import com.miniredis.model.Response;

import java.util.Objects;

/**
 * Formats {@link Response} records into clean, redis-cli style text lines.
 */
public class ResponseFormatter {

    public String format(Response response) {
        Objects.requireNonNull(response, "response must not be null");

        return switch (response) {
            case Response.Ok(var message) -> message;
            case Response.Value(var data) -> "\"" + data + "\"";
            case Response.IntegerValue(var value) -> "(integer) " + value;
            case Response.KeyList(var keys) -> keys.isEmpty() ? "(empty list)" : keys.toString();
            case Response.StatsReport(var summary) -> summary;
            case Response.NotFound() -> "(nil)";
            case Response.Error(var reason) -> "(error) " + reason;
        };
    }
}
