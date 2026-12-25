package com.miniredis.server;

import com.miniredis.exception.ProtocolException;
import com.miniredis.model.Response;
import com.miniredis.protocol.CommandParser;
import com.miniredis.protocol.ResponseFormatter;
import com.miniredis.store.MiniRedisStore;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Handles one connected TCP client on its own virtual thread.
 * Reuses the exact same CommandParser -> MiniRedisStore -> ResponseFormatter pipeline as the CLI.
 */
public class ClientHandler implements Runnable {

    private final Socket socket;
    private final MiniRedisStore store;
    private final CommandParser parser;
    private final ResponseFormatter formatter;
    private final Runnable onDisconnect;

    public ClientHandler(
            Socket socket,
            MiniRedisStore store,
            CommandParser parser,
            ResponseFormatter formatter,
            Runnable onDisconnect) {
        this.socket = Objects.requireNonNull(socket, "socket must not be null");
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.parser = Objects.requireNonNull(parser, "parser must not be null");
        this.formatter = Objects.requireNonNull(formatter, "formatter must not be null");
        this.onDisconnect = Objects.requireNonNull(onDisconnect, "onDisconnect must not be null");
    }

    @Override
    public void run() {
        try (socket;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {

            String line;
            while ((line = in.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.equalsIgnoreCase("QUIT") || trimmed.equalsIgnoreCase("EXIT")) {
                    out.println("BYE");
                    break;
                }

                try {
                    parser.parse(line).ifPresent(command -> {
                        Response response = store.execute(command);
                        out.println(formatter.format(response));
                    });
                } catch (ProtocolException e) {
                    out.println(formatter.format(new Response.Error(e.getMessage())));
                }
            }
        } catch (IOException e) {
            // Normal when a client disconnects abruptly or the server closes sockets on shutdown.
        } finally {
            onDisconnect.run();
        }
    }
}
