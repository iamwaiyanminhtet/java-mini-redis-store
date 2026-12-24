package com.miniredis.store;

import com.miniredis.model.Command;
import com.miniredis.model.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class  MiniRedisStoreTest {

    private MiniRedisStore store;

    @BeforeEach
    void setUp() {
        store = new MiniRedisStore();
    }

    @Test
    void pingReturnsPong() {
        Response response = store.execute(new Command.Ping());
        assertEquals(new Response.Ok("PONG"), response);
    }

    @Test
    void setAndGetReturnsValue() {
        Response setResponse = store.execute(new Command.Set("name", "Ali"));
        Response getResponse = store.execute(new Command.Get("name"));

        assertEquals(new Response.Ok("OK"), setResponse);
        assertEquals(new Response.Value("Ali"), getResponse);
        assertEquals(1, store.size());
    }

    @Test
    void setOverwritesExistingValue() {
        store.execute(new Command.Set("snack:ali", "cookies"));
        store.execute(new Command.Set("snack:ali", "brownies"));

        assertEquals(new Response.Value("brownies"), store.execute(new Command.Get("snack:ali")));
        assertEquals(1, store.size());
    }

    @Test
    void getMissingKeyReturnsNotFound() {
        Response response = store.execute(new Command.Get("does-not-exist"));
        assertEquals(new Response.NotFound(), response);
    }

    @Test
    void deleteExistingKeyRemovesEntry() {
        store.execute(new Command.Set("temp", "123"));

        Response deleteResponse = store.execute(new Command.Delete("temp"));
        Response getResponse = store.execute(new Command.Get("temp"));

        assertEquals(new Response.Ok("OK"), deleteResponse);
        assertEquals(new Response.NotFound(), getResponse);
        assertEquals(0, store.size());
    }

    @Test
    void deleteMissingKeyReturnsNotFound() {
        Response response = store.execute(new Command.Delete("missing"));
        assertEquals(new Response.NotFound(), response);
    }

    @Test
    void invalidInputReturnsError() {
        assertInstanceOf(Response.Error.class, store.execute(null));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Set(null, "val")));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Set("   ", "val")));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Set("key", null)));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Get("")));
        assertInstanceOf(Response.Error.class, store.execute(new Command.Delete("  ")));
        assertEquals(0, store.size());
    }
}
