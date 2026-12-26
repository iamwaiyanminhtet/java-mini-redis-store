package com.miniredis.server;

import com.miniredis.model.Response;
import com.miniredis.protocol.CommandParser;
import com.miniredis.protocol.ResponseFormatter;
import com.miniredis.store.MiniRedisStore;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Multi-client TCP server backed by Java 21 Virtual Threads and a Semaphore connection limiter.
 */
public class MiniRedisServer implements AutoCloseable {

    public static final int DEFAULT_PORT = 6379;
    public static final int DEFAULT_MAX_CONNECTIONS = 256;

    private final int port;
    private final MiniRedisStore store;
    private final CommandParser parser = new CommandParser();
    private final ResponseFormatter formatter = new ResponseFormatter();
    private final Semaphore connectionLimiter;
    private final ExecutorService clientExecutor;
    private final Set<Socket> activeClients = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final CountDownLatch readyLatch = new CountDownLatch(1);

    private volatile ServerSocket serverSocket;

    public MiniRedisServer(int port, MiniRedisStore store) {
        this(port, DEFAULT_MAX_CONNECTIONS, store);
    }

    public MiniRedisServer(int port, int maxConnections, MiniRedisStore store) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port must be between 0 and 65535");
        }
        if (maxConnections <= 0) {
            throw new IllegalArgumentException("maxConnections must be positive");
        }
        this.port = port;
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.connectionLimiter = new Semaphore(maxConnections);
        this.clientExecutor = Executors.newVirtualThreadPerTaskExecutor();
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }

        try (ServerSocket boundSocket = new ServerSocket(port, Math.max(512, connectionLimiter.availablePermits()))) {
            this.serverSocket = boundSocket;
            readyLatch.countDown();
            System.out.println("Mini-Redis server listening on port " + boundSocket.getLocalPort());

            while (running.get()) {
                Socket clientSocket;
                try {
                    clientSocket = boundSocket.accept();
                } catch (SocketException e) {
                    if (!running.get()) {
                        break;
                    }
                    throw e;
                }

                if (!connectionLimiter.tryAcquire()) {
                    rejectBusyClient(clientSocket);
                    continue;
                }

                activeClients.add(clientSocket);
                store.getMetrics().clientConnected();
                Runnable onDisconnect = () -> {
                    activeClients.remove(clientSocket);
                    store.getMetrics().clientDisconnected();
                    connectionLimiter.release();
                };

                try {
                    clientExecutor.submit(new ClientHandler(clientSocket, store, parser, formatter, onDisconnect));
                } catch (RejectedExecutionException e) {
                    onDisconnect.run();
                    closeQuietly(clientSocket);
                }
            }
        } finally {
            running.set(false);
            readyLatch.countDown();
        }
    }

    public void awaitReady() throws InterruptedException {
        readyLatch.await();
    }

    public int getLocalPort() {
        ServerSocket current = this.serverSocket;
        if (current == null) {
            throw new IllegalStateException("Server has not started yet");
        }
        return current.getLocalPort();
    }

    public int getActiveClientCount() {
        return activeClients.size();
    }

    @Override
    public void close() {
        running.set(false);
        readyLatch.countDown();

        ServerSocket current = this.serverSocket;
        if (current != null) {
            closeQuietly(current);
        }

        for (Socket client : activeClients) {
            closeQuietly(client);
        }

        clientExecutor.shutdownNow();
    }

    private void rejectBusyClient(Socket clientSocket) {
        try (clientSocket;
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(clientSocket.getOutputStream(), StandardCharsets.UTF_8), true)) {
            out.println(formatter.format(new Response.Error("Server is busy: max connections reached")));
        } catch (IOException ignored) {
            // Client already disconnected.
        }
    }

    private void closeQuietly(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception ignored) {
            // Best-effort cleanup during shutdown.
        }
    }
}
