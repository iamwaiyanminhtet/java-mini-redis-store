package com.miniredis;

import com.miniredis.server.MiniRedisServer;
import com.miniredis.store.MiniRedisStore;
import com.miniredis.store.TtlSweeper;

import java.io.IOException;
import java.time.Duration;

/**
 * Milestone 4 entrypoint: launches the multi-client Mini-Redis TCP server.
 */
public class Main {

    public static void main(String[] args) throws IOException {
        int port = (args.length > 0) ? Integer.parseInt(args[0]) : MiniRedisServer.DEFAULT_PORT;

        MiniRedisStore store = new MiniRedisStore();

        try (TtlSweeper sweeper = new TtlSweeper(store, Duration.ofSeconds(5));
             MiniRedisServer server = new MiniRedisServer(port, store)) {

            sweeper.start();
            System.out.println("Connect from another terminal using: nc localhost " + port);
            server.start();
        }
    }
}
