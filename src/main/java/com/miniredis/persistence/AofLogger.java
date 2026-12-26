package com.miniredis.persistence;

import com.miniredis.exception.PersistenceException;
import com.miniredis.model.Command;
import com.miniredis.protocol.CommandParser;
import com.miniredis.store.MiniRedisStore;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Append-Only File (AOF) logger ("The Backup Diary").
 * Records every successful write command to disk and replays it on startup.
 */
public class AofLogger implements AutoCloseable {

    private final Path filePath;
    private final ReentrantLock writeLock = new ReentrantLock();
    private final BufferedWriter writer;
    private volatile boolean closed = false;

    public AofLogger(Path filePath) {
        this.filePath = Objects.requireNonNull(filePath, "filePath must not be null");
        this.writer = openWriter(filePath);
    }

    /**
     * Appends a mutating command to the AOF file in a thread-safe manner.
     * Read-only commands are ignored. Relative TTLs are converted to absolute timestamps
     * (PXAT / PEXPIREAT) so expired keys never resurrect after a restart.
     */
    public void append(Command command, Instant now) {
        Objects.requireNonNull(command, "command must not be null");
        Objects.requireNonNull(now, "now must not be null");

        String line = formatCommand(command, now);
        if (line == null) {
            return;
        }

        writeLock.lock();
        try {
            if (closed) {
                throw new PersistenceException("Cannot append: AOF logger is already closed");
            }
            writer.write(line);
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            throw new PersistenceException("Failed to append to AOF file: " + filePath, e);
        } finally {
            writeLock.unlock();
        }
    }

    /**
     * Replays all commands stored in the AOF file into the given store without re-logging them.
     *
     * @return the number of commands replayed
     */
    public int replay(MiniRedisStore store, CommandParser parser) {
        Objects.requireNonNull(store, "store must not be null");
        Objects.requireNonNull(parser, "parser must not be null");

        writeLock.lock();
        try {
            if (!Files.exists(filePath)) {
                return 0;
            }

            int replayedCount = 0;
            try (BufferedReader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    var maybeCommand = parser.parse(line);
                    if (maybeCommand.isPresent()) {
                        store.executeReplay(maybeCommand.get());
                        replayedCount++;
                    }
                }
            }
            // Sweep any keys whose final replayed state is already expired at current wall-clock time.
            store.purgeExpired();
            return replayedCount;
        } catch (IOException e) {
            throw new PersistenceException("Failed to replay AOF file: " + filePath, e);
        } finally {
            writeLock.unlock();
        }
    }

    public Path getFilePath() {
        return filePath;
    }

    @Override
    public void close() {
        writeLock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            writer.flush();
            writer.close();
        } catch (IOException e) {
            throw new PersistenceException("Failed to close AOF file: " + filePath, e);
        } finally {
            writeLock.unlock();
        }
    }

    private BufferedWriter openWriter(Path path) {
        try {
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            return Files.newBufferedWriter(
                    path,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new PersistenceException("Failed to open AOF file: " + path, e);
        }
    }

    private String formatCommand(Command command, Instant now) {
        return switch (command) {
            case Command.Set(var key, var value, var ttlSeconds) -> {
                if (ttlSeconds == null) {
                    yield "SET " + key + " " + quote(value);
                }
                long expiresAtMillis = now.plusSeconds(ttlSeconds).toEpochMilli();
                yield "SET " + key + " " + quote(value) + " PXAT " + expiresAtMillis;
            }
            case Command.SetAt(var key, var value, var expiresAt) -> {
                if (expiresAt == null) {
                    yield "SET " + key + " " + quote(value);
                }
                yield "SET " + key + " " + quote(value) + " PXAT " + expiresAt.toEpochMilli();
            }
            case Command.Delete(var key) -> "DEL " + key;
            case Command.Expire(var key, var seconds) ->
                    "PEXPIREAT " + key + " " + now.plusSeconds(seconds).toEpochMilli();
            case Command.ExpireAt(var key, var expiresAt) ->
                    "PEXPIREAT " + key + " " + expiresAt.toEpochMilli();
            case Command.Persist(var key) -> "PERSIST " + key;
            case Command.Get ignored -> null;
            case Command.Ping ignored -> null;
            case Command.Ttl ignored -> null;
            case Command.Exists ignored -> null;
            case Command.Keys ignored -> null;
            case Command.Stats ignored -> null;
        };
    }

    private String quote(String value) {
        String escaped = value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
        return "\"" + escaped + "\"";
    }
}
