package com.miniredis;

import com.miniredis.model.Command;
import com.miniredis.store.MiniRedisStore;

/**
 * Milestone 1 smoke test demonstrating basic in-memory operations.
 */
public class Main {

    public static void main(String[] args) {
        MiniRedisStore store = new MiniRedisStore();

        System.out.println("PING              -> " + store.execute(new Command.Ping()));
        System.out.println("SET snack:ali     -> " + store.execute(new Command.Set("snack:ali", "cookies")));
        System.out.println("GET snack:ali     -> " + store.execute(new Command.Get("snack:ali")));
        System.out.println("SET overwrite     -> " + store.execute(new Command.Set("snack:ali", "brownies")));
        System.out.println("GET snack:ali     -> " + store.execute(new Command.Get("snack:ali")));
        System.out.println("DEL snack:ali     -> " + store.execute(new Command.Delete("snack:ali")));
        System.out.println("GET after DEL     -> " + store.execute(new Command.Get("snack:ali")));
        System.out.println("SET blank key     -> " + store.execute(new Command.Set("   ", "oops")));
    }
}
