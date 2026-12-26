package com.miniredis;

import com.miniredis.persistence.AofLogger;
import com.miniredis.protocol.CommandParser;
import com.miniredis.server.MiniRedisServer;
import com.miniredis.store.MiniRedisStore;
import com.miniredis.store.TtlSweeper;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;

/**
 * Milestone 5 entrypoint: replays appendonly.aof on startup, runs the TCP server,
 * and registers a graceful Ctrl+C shutdown hook.
 */
public class Main {

    public static void main(String[] args) throws IOException {
        int port = (args.length > 0) ? Integer.parseInt(args[0]) : MiniRedisServer.DEFAULT_PORT;
        Path aofPath = (args.length > 1) ? Path.of(args[1]) : Path.of("appendonly.aof");

        AofLogger aofLogger = new AofLogger(aofPath);
        MiniRedisStore store = new MiniRedisStore(Clock.systemUTC(), aofLogger);
        TtlSweeper sweeper = new TtlSweeper(store, Duration.ofSeconds(5));
        MiniRedisServer server = new MiniRedisServer(port, store);

        // Register a graceful shutdown hook so Ctrl+C closes sockets, stops the sweeper, and flushes AOF.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("\nShutting down Mini-Redis gracefully...");
            server.close();
            sweeper.close();
            aofLogger.close();
            System.out.println("Shutdown complete.");
        }, "shutdown-hook"));

        try (aofLogger; sweeper; server) {
            int replayed = aofLogger.replay(store, new CommandParser());
            System.out.println("Replayed " + replayed + " command(s) from " + aofPath.toAbsolutePath());

            sweeper.start();
            System.out.println("Connect from another terminal using: nc localhost " + port);
            server.start();
        }
    }
}
