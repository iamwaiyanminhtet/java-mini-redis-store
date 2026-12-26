package com.miniredis.protocol;

import com.miniredis.model.Response;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResponseFormatterTest {

    private final ResponseFormatter formatter = new ResponseFormatter();

    @Test
    void formatsAllResponseVariants() {
        assertEquals("OK", formatter.format(new Response.Ok("OK")));
        assertEquals("PONG", formatter.format(new Response.Ok("PONG")));
        assertEquals("\"cookies\"", formatter.format(new Response.Value("cookies")));
        assertEquals("(integer) 42", formatter.format(new Response.IntegerValue(42)));
        assertEquals("(integer) -2", formatter.format(new Response.IntegerValue(-2)));
        assertEquals("(empty list)", formatter.format(new Response.KeyList(List.of())));
        assertEquals("[otp:1, user:1]", formatter.format(new Response.KeyList(List.of("otp:1", "user:1"))));
        assertEquals("uptime=5s", formatter.format(new Response.StatsReport("uptime=5s")));
        assertEquals("(nil)", formatter.format(new Response.NotFound()));
        assertEquals("(error) bad TTL", formatter.format(new Response.Error("bad TTL")));
    }
}
