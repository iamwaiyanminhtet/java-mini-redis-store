package com.miniredis;

import com.miniredis.exception.ProtocolException;
import com.miniredis.model.Response;
import com.miniredis.protocol.CommandParser;
import com.miniredis.protocol.ResponseFormatter;
import com.miniredis.store.MiniRedisStore;
import com.miniredis.store.TtlSweeper;

import java.time.Duration;
import java.util.Scanner;

/**
 * Milestone 3 interactive local CLI for Mini-Redis.
 */
public class Main {

    public static void main(String[] args) {
        MiniRedisStore store = new MiniRedisStore();
        CommandParser parser = new CommandParser();
        ResponseFormatter formatter = new ResponseFormatter();

        try (TtlSweeper sweeper = new TtlSweeper(store, Duration.ofSeconds(5));
             Scanner scanner = new Scanner(System.in)) {

            sweeper.start();

            System.out.println("Mini-Redis CLI ready. Type a command or QUIT to exit.");
            System.out.println("Commands: PING, SET <k> <v> [EX <s>], GET <k>, DEL <k>, EXPIRE <k> <s>, TTL <k>, PERSIST <k>, EXISTS <k>");

            while (true) {
                System.out.print("mini-redis> ");
                if (!scanner.hasNextLine()) {
                    System.out.println("\nBye!");
                    break;
                }

                String line = scanner.nextLine();
                String trimmed = line.trim();
                if (trimmed.equalsIgnoreCase("QUIT") || trimmed.equalsIgnoreCase("EXIT")) {
                    System.out.println("Bye!");
                    break;
                }

                try {
                    parser.parse(line).ifPresent(command -> {
                        Response response = store.execute(command);
                        System.out.println(formatter.format(response));
                    });
                } catch (ProtocolException e) {
                    System.out.println(formatter.format(new Response.Error(e.getMessage())));
                }
            }
        }
    }
}
