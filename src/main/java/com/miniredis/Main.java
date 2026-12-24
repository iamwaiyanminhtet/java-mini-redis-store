package com.miniredis;

import com.miniredis.model.Command;
import com.miniredis.store.MiniRedisStore;
import com.miniredis.store.TtlSweeper;

import java.time.Duration;

/**
 * Milestone 2 smoke test demonstrating lazy and active TTL expiration.
 */
public class Main {

    public static void main(String[] args) throws InterruptedException {
        MiniRedisStore store = new MiniRedisStore();

        try (TtlSweeper sweeper = new TtlSweeper(store, Duration.ofSeconds(1))) {
            sweeper.start();

            System.out.println("--- Demo 1: Lazy Expiration, EXPIRE, TTL, PERSIST ---");
            System.out.println("SET otp:123 (2s)  -> " + store.execute(new Command.Set("otp:123", "998877", 2L)));
            System.out.println("GET otp:123       -> " + store.execute(new Command.Get("otp:123")));
            System.out.println("TTL otp:123       -> " + store.execute(new Command.Ttl("otp:123")));
            System.out.println("EXISTS otp:123    -> " + store.execute(new Command.Exists("otp:123")));

            System.out.println("SET session:ali   -> " + store.execute(new Command.Set("session:ali", "active")));
            System.out.println("EXPIRE session 10 -> " + store.execute(new Command.Expire("session:ali", 10)));
            System.out.println("TTL session:ali   -> " + store.execute(new Command.Ttl("session:ali")));
            System.out.println("PERSIST session   -> " + store.execute(new Command.Persist("session:ali")));
            System.out.println("TTL session:ali   -> " + store.execute(new Command.Ttl("session:ali")));
            System.out.println("SET bad TTL (-5)  -> " + store.execute(new Command.Set("bad", "x", -5L)));

            System.out.println("\nSleeping 2.2 seconds for otp:123 to expire...");
            Thread.sleep(2200);
            System.out.println("GET otp:123       -> " + store.execute(new Command.Get("otp:123")));
            System.out.println("EXISTS otp:123    -> " + store.execute(new Command.Exists("otp:123")));
            System.out.println("TTL otp:123       -> " + store.execute(new Command.Ttl("otp:123")));

            System.out.println("\n--- Demo 2: Active Background Cleanup (Unread Key) ---");
            System.out.println("SET ghost (1s)    -> " + store.execute(new Command.Set("ghost", "boo", 1L)));
            System.out.println("Raw map size now  -> " + store.size());
            System.out.println("Sleeping 2.2 seconds without reading 'ghost'...");
            Thread.sleep(2200);
            System.out.println("Raw map size now  -> " + store.size() + " (only 'session:ali' remains)");
        }
    }
}
