package com.miniredis.tools;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Milestone 7 mini load generator using {@link CompletableFuture} and Virtual (or Platform) Threads.
 *
 * <p>Usage:
 * <pre>
 *   java -cp target/classes com.miniredis.tools.LoadGenerator [host] [port] [clients] [pairsPerClient] [virtual|platform] [ttlSeconds]
 * </pre>
 * Default: {@code localhost 6379 200 25 virtual 0} (200 concurrent clients x 50 commands = 10,000 SET/GET commands).
 */
public class LoadGenerator {

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 6379;
        int clients = args.length > 2 ? Integer.parseInt(args[2]) : 200;
        int pairsPerClient = args.length > 3 ? Integer.parseInt(args[3]) : 25;
        String mode = args.length > 4 ? args[4].toLowerCase(Locale.ROOT) : "virtual";
        long ttlSeconds = args.length > 5 ? Long.parseLong(args[5]) : 0;

        boolean useVirtual = !mode.equals("platform");
        long totalPlannedCommands = (long) clients * pairsPerClient * 2;

        System.out.printf(
                Locale.ROOT,
                "Starting load test -> target=%s:%d | clients=%d | commands=%d | threads=%s | ttl=%ds%n",
                host, port, clients, totalPlannedCommands, useVirtual ? "virtual" : "platform", ttlSeconds);

        ExecutorService executor = useVirtual
                ? Executors.newVirtualThreadPerTaskExecutor()
                : Executors.newFixedThreadPool(Math.min(clients, 64));

        AtomicLong completedCommands = new AtomicLong(0);
        AtomicInteger errors = new AtomicInteger(0);
        Instant start = Instant.now();

        try (executor) {
            List<CompletableFuture<Void>> futures = new ArrayList<>(clients);

            for (int clientId = 0; clientId < clients; clientId++) {
                final int id = clientId;
                CompletableFuture<Void> future = CompletableFuture.runAsync(
                        () -> runClient(host, port, id, pairsPerClient, ttlSeconds, completedCommands, errors),
                        executor);
                futures.add(future);
            }

            // Wait for every concurrent client task to complete.
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        }

        Duration elapsed = Duration.between(start, Instant.now());
        double seconds = Math.max(elapsed.toNanos() / 1_000_000_000.0, 0.0001);
        double throughput = completedCommands.get() / seconds;

        System.out.printf(
                Locale.ROOT,
                "Finished in %d ms | completed=%d | errors=%d | throughput=%.0f cmds/sec%n",
                elapsed.toMillis(), completedCommands.get(), errors.get(), throughput);
    }

    private static void runClient(
            String host,
            int port,
            int clientId,
            int pairsPerClient,
            long ttlSeconds,
            AtomicLong completedCommands,
            AtomicInteger errors) {

        try (Socket socket = new Socket(host, port);
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {

            socket.setSoTimeout(10_000);

            for (int i = 0; i < pairsPerClient; i++) {
                String key = "load:c" + clientId + ":k" + i;
                String value = "val-" + clientId + "-" + i;

                String setCommand = (ttlSeconds > 0)
                        ? "SET " + key + " " + value + " EX " + ttlSeconds
                        : "SET " + key + " " + value;

                out.println(setCommand);
                String setReply = in.readLine();
                if (!"OK".equals(setReply)) {
                    errors.incrementAndGet();
                } else {
                    completedCommands.incrementAndGet();
                }

                out.println("GET " + key);
                String getReply = in.readLine();
                if (!("\"" + value + "\"").equals(getReply)) {
                    errors.incrementAndGet();
                } else {
                    completedCommands.incrementAndGet();
                }
            }

            out.println("QUIT");
            in.readLine();
        } catch (IOException e) {
            errors.incrementAndGet();
        }
    }
}
