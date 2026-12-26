package com.miniredis.protocol;

import com.miniredis.exception.ProtocolException;
import com.miniredis.model.Command;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandParserTest {

    private CommandParser parser;

    @BeforeEach
    void setUp() {
        parser = new CommandParser();
    }

    @Test
    void blankOrNullInputReturnsEmpty() {
        assertTrue(parser.parse(null).isEmpty());
        assertTrue(parser.parse("").isEmpty());
        assertTrue(parser.parse("    \t  ").isEmpty());
    }

    @Test
    void parsesAllBasicCommandsCaseInsensitively() {
        assertEquals(Optional.of(new Command.Ping()), parser.parse("ping"));
        assertEquals(Optional.of(new Command.Set("cat", "meow")), parser.parse("SET cat meow"));
        assertEquals(Optional.of(new Command.Set("cat", "meow", 10L)), parser.parse("set cat meow ex 10"));
        assertEquals(Optional.of(new Command.Get("cat")), parser.parse("Get cat"));
        assertEquals(Optional.of(new Command.Delete("cat")), parser.parse("DEL cat"));
        assertEquals(Optional.of(new Command.Expire("cat", 30)), parser.parse("EXPIRE cat 30"));
        assertEquals(Optional.of(new Command.Ttl("cat")), parser.parse("ttl cat"));
        assertEquals(Optional.of(new Command.Persist("cat")), parser.parse("PERSIST cat"));
        assertEquals(Optional.of(new Command.Exists("cat")), parser.parse("EXISTS cat"));
    }

    @Test
    void parsesQuotedMultiWordValues() {
        Optional<Command> result = parser.parse("SET greeting \"hello world\" EX 60");
        assertEquals(Optional.of(new Command.Set("greeting", "hello world", 60L)), result);
    }

    @Test
    void parsesEmptyQuotedValue() {
        Optional<Command> result = parser.parse("SET empty \"\"");
        assertEquals(Optional.of(new Command.Set("empty", "")), result);
    }

    @Test
    void rejectsUnknownCommand() {
        ProtocolException ex = assertThrows(ProtocolException.class, () -> parser.parse("FOOBAR key"));
        assertTrue(ex.getMessage().contains("Unknown command"));
    }

    @Test
    void rejectsWrongArgumentCounts() {
        assertThrows(ProtocolException.class, () -> parser.parse("PING extra"));
        assertThrows(ProtocolException.class, () -> parser.parse("SET onlyOneArg"));
        assertThrows(ProtocolException.class, () -> parser.parse("SET a b c"));
        assertThrows(ProtocolException.class, () -> parser.parse("GET"));
        assertThrows(ProtocolException.class, () -> parser.parse("DEL a b"));
        assertThrows(ProtocolException.class, () -> parser.parse("EXPIRE key"));
        assertThrows(ProtocolException.class, () -> parser.parse("TTL"));
        assertThrows(ProtocolException.class, () -> parser.parse("PERSIST a b"));
        assertThrows(ProtocolException.class, () -> parser.parse("EXISTS"));
    }

    @Test
    void rejectsInvalidSetOptionAndNonNumericTtl() {
        assertThrows(ProtocolException.class, () -> parser.parse("SET a b XX 10"));
        assertThrows(ProtocolException.class, () -> parser.parse("SET a b EX notANumber"));
        assertThrows(ProtocolException.class, () -> parser.parse("EXPIRE a nope"));
    }

    @Test
    void rejectsUnclosedQuote() {
        ProtocolException ex = assertThrows(ProtocolException.class, () -> parser.parse("SET msg \"hello"));
        assertTrue(ex.getMessage().contains("Unclosed double quote"));
    }

    @Test
    void parsesAbsoluteTimestampCommandsForAofReplay() {
        long epochMillis = 1766484000000L;
        assertEquals(
                Optional.of(new Command.SetAt("otp", "9999", Instant.ofEpochMilli(epochMillis))),
                parser.parse("SET otp \"9999\" PXAT " + epochMillis));
        assertEquals(
                Optional.of(new Command.ExpireAt("otp", Instant.ofEpochMilli(epochMillis))),
                parser.parse("PEXPIREAT otp " + epochMillis));
    }

    @Test
    void parsesKeysAndStatsCommands() {
        assertEquals(Optional.of(new Command.Keys("")), parser.parse("KEYS"));
        assertEquals(Optional.of(new Command.Keys("")), parser.parse("KEYS *"));
        assertEquals(Optional.of(new Command.Keys("user:")), parser.parse("keys user:"));
        assertEquals(Optional.of(new Command.Stats()), parser.parse("stats"));

        assertThrows(ProtocolException.class, () -> parser.parse("KEYS a b"));
        assertThrows(ProtocolException.class, () -> parser.parse("STATS extra"));
    }
}
