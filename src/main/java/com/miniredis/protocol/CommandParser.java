package com.miniredis.protocol;

import com.miniredis.exception.ProtocolException;
import com.miniredis.model.Command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Translates a raw line of text (e.g. {@code SET user:1 "Ali Khan" EX 60})
 * into a strongly typed {@link Command}.
 */
public class CommandParser {

    public Optional<Command> parse(String rawLine) {
        if (rawLine == null || rawLine.isBlank()) {
            return Optional.empty();
        }

        List<String> tokens = tokenize(rawLine);
        if (tokens.isEmpty()) {
            return Optional.empty();
        }

        String verb = tokens.getFirst().toUpperCase(Locale.ROOT);
        Command command = switch (verb) {
            case "PING" -> parsePing(tokens);
            case "SET" -> parseSet(tokens);
            case "GET" -> parseGet(tokens);
            case "DEL" -> parseDelete(tokens);
            case "EXPIRE" -> parseExpire(tokens);
            case "TTL" -> parseTtl(tokens);
            case "PERSIST" -> parsePersist(tokens);
            case "EXISTS" -> parseExists(tokens);
            default -> throw new ProtocolException("Unknown command '" + tokens.getFirst() + "'");
        };

        return Optional.of(command);
    }

    private Command parsePing(List<String> tokens) {
        requireArgCount(tokens, 1, "PING");
        return new Command.Ping();
    }

    private Command parseSet(List<String> tokens) {
        if (tokens.size() == 3) {
            return new Command.Set(tokens.get(1), tokens.get(2));
        }
        if (tokens.size() == 5) {
            if (!tokens.get(3).equalsIgnoreCase("EX")) {
                throw new ProtocolException(
                        "Invalid option '" + tokens.get(3) + "'. Usage: SET <key> <value> [EX <seconds>]");
            }
            long ttlSeconds = parseLong(tokens.get(4), "EX seconds");
            return new Command.Set(tokens.get(1), tokens.get(2), ttlSeconds);
        }
        throw new ProtocolException("Wrong number of arguments for SET. Usage: SET <key> <value> [EX <seconds>]");
    }

    private Command parseGet(List<String> tokens) {
        requireArgCount(tokens, 2, "GET <key>");
        return new Command.Get(tokens.get(1));
    }

    private Command parseDelete(List<String> tokens) {
        requireArgCount(tokens, 2, "DEL <key>");
        return new Command.Delete(tokens.get(1));
    }

    private Command parseExpire(List<String> tokens) {
        requireArgCount(tokens, 3, "EXPIRE <key> <seconds>");
        long seconds = parseLong(tokens.get(2), "EXPIRE seconds");
        return new Command.Expire(tokens.get(1), seconds);
    }

    private Command parseTtl(List<String> tokens) {
        requireArgCount(tokens, 2, "TTL <key>");
        return new Command.Ttl(tokens.get(1));
    }

    private Command parsePersist(List<String> tokens) {
        requireArgCount(tokens, 2, "PERSIST <key>");
        return new Command.Persist(tokens.get(1));
    }

    private Command parseExists(List<String> tokens) {
        requireArgCount(tokens, 2, "EXISTS <key>");
        return new Command.Exists(tokens.get(1));
    }

    private void requireArgCount(List<String> tokens, int expected, String usage) {
        if (tokens.size() != expected) {
            throw new ProtocolException(
                    "Wrong number of arguments for " + tokens.getFirst().toUpperCase(Locale.ROOT)
                            + ". Usage: " + usage);
        }
    }

    private long parseLong(String raw, String fieldName) {
        return tryParseLong(raw).orElseThrow(() ->
                new ProtocolException("Invalid integer for " + fieldName + ": '" + raw + "'"));
    }

    private Optional<Long> tryParseLong(String raw) {
        try {
            return Optional.of(Long.parseLong(raw));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Splits a command line on whitespace while keeping double-quoted phrases as a single token.
     */
    private List<String> tokenize(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        boolean hasToken = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
                hasToken = true;
            } else if (Character.isWhitespace(c) && !inQuotes) {
                if (hasToken) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    hasToken = false;
                }
            } else {
                current.append(c);
                hasToken = true;
            }
        }

        if (inQuotes) {
            throw new ProtocolException("Unclosed double quote in command");
        }
        if (hasToken) {
            tokens.add(current.toString());
        }
        return tokens;
    }
}
