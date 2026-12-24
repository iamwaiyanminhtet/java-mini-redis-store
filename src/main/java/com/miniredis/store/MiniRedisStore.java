package com.miniredis.store;

import com.miniredis.model.CacheEntry;
import com.miniredis.model.Command;
import com.miniredis.model.Response;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory key-value store ("The Whiteboard").
 */
public class MiniRedisStore {

    private final ConcurrentHashMap<String, CacheEntry> store = new ConcurrentHashMap<>();

    public Response execute(Command command) {
        if (command == null) {
            return new Response.Error("Command cannot be null");
        }

        return switch (command) {
            case Command.Set(var key, var value) -> handleSet(key, value);
            case Command.Get(var key) -> handleGet(key);
            case Command.Delete(var key) -> handleDelete(key);
            case Command.Ping() -> new Response.Ok("PONG");
        };
    }

    public int size() {
        return store.size();
    }

    private Response handleSet(String key, String value) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }
        if (value == null) {
            return new Response.Error("Value must not be null");
        }

        store.put(key, new CacheEntry(value));
        return new Response.Ok("OK");
    }

    private Response handleGet(String key) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry entry = store.get(key);
        if (entry == null) {
            return new Response.NotFound();
        }
        return new Response.Value(entry.value());
    }

    private Response handleDelete(String key) {
        if (isInvalidKey(key)) {
            return new Response.Error("Key must not be null or blank");
        }

        CacheEntry removed = store.remove(key);
        if (removed == null) {
            return new Response.NotFound();
        }
        return new Response.Ok("OK");
    }

    private boolean isInvalidKey(String key) {
        return key == null || key.isBlank();
    }
}
