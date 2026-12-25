package com.miniredis.server;

import com.miniredis.store.MiniRedisStore;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiniRedisServerTest {

    @Test
    void twoClientsShareSameStore() throws Exception {
        MiniRedisStore store = new MiniRedisStore();

        try (MiniRedisServer server = startServerInBackground(store, 10)) {
            int port = server.getLocalPort();

            try (TestClient client1 = new TestClient(port);
                 TestClient client2 = new TestClient(port)) {

                assertEquals("PONG", client1.send("PING"));
                assertEquals("OK", client1.send("SET msg \"hello from client 1\""));
                assertEquals("\"hello from client 1\"", client2.send("GET msg"));
                assertEquals("(integer) 1", client2.send("EXISTS msg"));
                assertEquals("OK", client2.send("DEL msg"));
                assertEquals("(nil)", client1.send("GET msg"));
            }
        }
    }

    @Test
    void invalidCommandReturnsErrorWithoutDisconnecting() throws Exception {
        MiniRedisStore store = new MiniRedisStore();

        try (MiniRedisServer server = startServerInBackground(store, 10);
             TestClient client = new TestClient(server.getLocalPort())) {

            String errorReply = client.send("FOOBAR key");
            assertTrue(errorReply.startsWith("(error) "));

            // The same TCP connection should stay alive after a syntax error.
            assertEquals("PONG", client.send("PING"));
        }
    }

    @Test
    void quitClosesConnectionGracefully() throws Exception {
        MiniRedisStore store = new MiniRedisStore();

        try (MiniRedisServer server = startServerInBackground(store, 10);
             TestClient client = new TestClient(server.getLocalPort())) {

            assertEquals("BYE", client.send("QUIT"));
            assertNull(client.readLine());
        }
    }

    @Test
    void rejectsConnectionsWhenSemaphoreLimitReached() throws Exception {
        MiniRedisStore store = new MiniRedisStore();

        try (MiniRedisServer server = startServerInBackground(store, 2)) {
            int port = server.getLocalPort();

            TestClient client1 = new TestClient(port);
            TestClient client2 = new TestClient(port);
            try {
                // Confirm both clients are actively handled and holding Semaphore permits.
                assertEquals("PONG", client1.send("PING"));
                assertEquals("PONG", client2.send("PING"));
                assertEquals(2, server.getActiveClientCount());

                // 3rd client should be rejected immediately with a busy error.
                try (TestClient client3 = new TestClient(port)) {
                    String busyReply = client3.readLine();
                    assertEquals("(error) Server is busy: max connections reached", busyReply);
                }

                // Close client1 and wait briefly for its virtual thread to release the permit.
                client1.close();
                waitUntilActiveClientsAtMost(server, 1);

                // A new client should now be accepted.
                try (TestClient client4 = new TestClient(port)) {
                    assertEquals("PONG", client4.send("PING"));
                }
            } finally {
                client1.close();
                client2.close();
            }
        }
    }

    private MiniRedisServer startServerInBackground(MiniRedisStore store, int maxConnections)
            throws InterruptedException {
        // Port 0 tells the OS to automatically pick any free ephemeral port.
        MiniRedisServer server = new MiniRedisServer(0, maxConnections, store);
        Thread.ofVirtual().name("test-server").start(() -> {
            try {
                server.start();
            } catch (IOException ignored) {
                // Expected during shutdown.
            }
        });
        server.awaitReady();
        return server;
    }

    private void waitUntilActiveClientsAtMost(MiniRedisServer server, int expectedMax)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + 1000;
        while (server.getActiveClientCount() > expectedMax && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    /**
     * Minimal TCP client wrapper used by integration tests.
     */
    private static final class TestClient implements AutoCloseable {
        private final Socket socket;
        private final BufferedReader in;
        private final PrintWriter out;

        TestClient(int port) throws IOException {
            this.socket = new Socket("127.0.0.1", port);
            this.socket.setSoTimeout(2000);
            this.in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            this.out = new PrintWriter(
                    new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
        }

        String send(String command) throws IOException {
            out.println(command);
            return in.readLine();
        }

        String readLine() throws IOException {
            return in.readLine();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
