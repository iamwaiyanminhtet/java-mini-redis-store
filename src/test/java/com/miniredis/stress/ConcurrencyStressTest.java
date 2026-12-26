package com.miniredis.stress;

import com.miniredis.model.Command;
import com.miniredis.model.Response;
import com.miniredis.persistence.AofLogger;
import com.miniredis.protocol.CommandParser;
import com.miniredis.server.MiniRedisServer;
import com.miniredis.store.MiniRedisStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConcurrencyStressTest {

    @TempDir
    Path tempDir;

    @Test
    void concurrentThreadsHammeringSameKeysNeverCorruptStore() {
        MiniRedisStore store = new MiniRedisStore();
        int workers = 32;
        int iterationsPerWorker = 200;

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<Void>> futures = new ArrayList<>(workers);

            for (int w = 0; w < workers; w++) {
                final int workerId = w;
                futures.add(CompletableFuture.runAsync(() -> {
                    for (int i = 0; i < iterationsPerWorker; i++) {
                        // Hot shared keys hammered by all 32 workers simultaneously.
                        String hotKey = "hot:" + (i % 10);
                        store.execute(new Command.Set(hotKey, "w" + workerId + "-" + i, 60L));
                        store.execute(new Command.Get(hotKey));
                        store.execute(new Command.Expire(hotKey, 120));
                        store.execute(new Command.Persist(hotKey));

                        // Worker-owned unique key that must never be lost.
                        String ownKey = "worker:" + workerId + ":" + i;
                        store.execute(new Command.Set(ownKey, "ok-" + i));
                    }
                    store.execute(new Command.Stats());
                }, executor));
            }

            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        }

        long expectedCommands = (long) workers * (iterationsPerWorker * 5L + 1L);
        assertEquals(expectedCommands, store.getMetrics().getTotalCommands());

        // Verify all worker-owned keys survived intact.
        for (int w = 0; w < workers; w++) {
            for (int i = 0; i < iterationsPerWorker; i++) {
                assertEquals(
                        new Response.Value("ok-" + i),
                        store.execute(new Command.Get("worker:" + w + ":" + i)));
            }
        }
    }

    @Test
    void concurrentAofWritesReplayCleanlyWithoutLineScrambling() throws IOException {
        Path aofFile = tempDir.resolve("stress.aof");
        int workers = 16;
        int writesPerWorker = 100;
        int expectedTotalWrites = workers * writesPerWorker;

        try (AofLogger aof = new AofLogger(aofFile);
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {

            MiniRedisStore store = new MiniRedisStore(Clock.systemUTC(), aof);
            List<CompletableFuture<Void>> futures = new ArrayList<>(workers);

            for (int w = 0; w < workers; w++) {
                final int workerId = w;
                futures.add(CompletableFuture.runAsync(() -> {
                    for (int i = 0; i < writesPerWorker; i++) {
                        store.execute(new Command.Set("k:" + workerId + ":" + i, "val " + workerId + " " + i));
                    }
                }, executor));
            }

            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        }

        List<String> lines = Files.readAllLines(aofFile, StandardCharsets.UTF_8);
        assertEquals(expectedTotalWrites, lines.size(), "ReentrantLock must keep every AOF line intact");

        // Replay into a brand-new store and confirm every single key recovered cleanly.
        try (AofLogger replayAof = new AofLogger(aofFile)) {
            MiniRedisStore recovered = new MiniRedisStore(Clock.systemUTC(), replayAof);
            int replayed = replayAof.replay(recovered, new CommandParser());
            assertEquals(expectedTotalWrites, replayed);

            for (int w = 0; w < workers; w++) {
                for (int i = 0; i < writesPerWorker; i++) {
                    assertEquals(
                            new Response.Value("val " + w + " " + i),
                            recovered.execute(new Command.Get("k:" + w + ":" + i)));
                }
            }
        }
    }

    @Test
    void tcpServerHandles200ConcurrentClientsAnd10000CommandsWithZeroErrors() throws Exception {
        MiniRedisStore store = new MiniRedisStore();
        MiniRedisServer server = new MiniRedisServer(0, 256, store);
        Thread.ofVirtual().name("stress-tcp-server").start(() -> {
            try {
                server.start();
            } catch (IOException ignored) {
            }
        });
        server.awaitReady();

        int clients = 200;
        int pairsPerClient = 25; // 25 SET + 25 GET = 50 commands/client -> 10,000 total commands
        AtomicInteger errors = new AtomicInteger(0);

        try (server; ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            int port = server.getLocalPort();
            List<CompletableFuture<Void>> futures = new ArrayList<>(clients);

            for (int c = 0; c < clients; c++) {
                final int clientId = c;
                futures.add(CompletableFuture.runAsync(() -> {
                    try (Socket socket = new Socket("127.0.0.1", port);
                         BufferedReader in = new BufferedReader(
                                 new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                         PrintWriter out = new PrintWriter(
                                 new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {

                        socket.setSoTimeout(10_000);
                        for (int i = 0; i < pairsPerClient; i++) {
                            String key = "tcp:c" + clientId + ":" + i;
                            String val = "v-" + clientId + "-" + i;

                            out.println("SET " + key + " " + val);
                            if (!"OK".equals(in.readLine())) {
                                errors.incrementAndGet();
                            }

                            out.println("GET " + key);
                            if (!("\"" + val + "\"").equals(in.readLine())) {
                                errors.incrementAndGet();
                            }
                        }

                        out.println("QUIT");
                        in.readLine();
                    } catch (IOException e) {
                        errors.incrementAndGet();
                    }
                }, executor));
            }

            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

            // Wait briefly for all client virtual threads to finish onDisconnect cleanup.
            long deadline = System.currentTimeMillis() + 2000;
            while (server.getActiveClientCount() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }

            assertEquals(0, errors.get(), "Expected zero errors across 10,000 concurrent TCP commands");
            assertEquals(0, server.getActiveClientCount(), "All clients should cleanly release permits");
            assertTrue(store.getMetrics().getHits() >= (long) clients * pairsPerClient);
        }
    }
}
