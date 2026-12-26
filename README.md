# Mini-Redis (Java 21)

A lightweight, Redis-inspired in-memory key-value store built from scratch in **plain Java 21** (zero external runtime frameworks) across 7 incremental milestones.

## Features
* **In-Memory Store (`ConcurrentHashMap`):** Thread-safe `SET`, `GET`, `DEL`, `PING`, `EXISTS` backed by `sealed interface` + `record` ADTs and exhaustive Java 21 `switch` pattern matching.
* **Lazy & Active TTL Expiration:** `SET ... EX <seconds>`, `EXPIRE`, `TTL`, `PERSIST` with atomic lazy cleanup (`store.remove(key, entry)`) and a background `ScheduledExecutorService` janitor (`TtlSweeper`).
* **Text Protocol:** Quote-aware `CommandParser`, `ResponseFormatter`, and custom unchecked exception hierarchy (`MiniRedisException` → `ProtocolException`, `PersistenceException`).
* **Multi-Client TCP Server:** `ServerSocket` + Java 21 **Virtual Threads** (`Executors.newVirtualThreadPerTaskExecutor()`) + `Semaphore` connection limiter.
* **AOF Crash Recovery (`appendonly.aof`):** `java.nio.file` + `ReentrantLock` logging using absolute expiry timestamps (`PXAT` / `PEXPIREAT`), startup replay, and a `Ctrl+C` shutdown hook.
* **Live Analytics (`KEYS` & `STATS`):** Lock-free `AtomicLong` metrics, Java Stream API grouping (`groupingBy`, `counting`, `collectingAndThen`), and `TreeSet` prefix ranking.
* **Stress Tests & Load Generator:** Concurrency tests (`ConcurrencyStressTest`) and a `CompletableFuture` TCP load generator (`LoadGenerator`).

---

## Build & Run Tests
```bash
mvn test
```

## Run the Server
```bash
# Default port 6379 and appendonly.aof
java -cp target/classes com.miniredis.Main

# Or with explicit heap & ZGC flags (Milestone 7)
java -Xms128m -Xmx256m -XX:+UseZGC -cp target/classes com.miniredis.Main 6379
```

Connect from another terminal with `nc` (netcat):
```bash
nc localhost 6379
```

Supported commands:
```text
PING
SET <key> <value> [EX <seconds> | PXAT <epochMillis>]
GET <key>
DEL <key>
EXPIRE <key> <seconds>
PEXPIREAT <key> <epochMillis>
TTL <key>
PERSIST <key>
EXISTS <key>
KEYS [prefix | *]
STATS
QUIT
```

---

## Run the Mini Load Generator (Milestone 7)
With the server running in Terminal 1, run the load generator in Terminal 2:
```bash
# Default: 200 concurrent Virtual Thread clients x 50 commands = 10,000 SET/GET commands
java -cp target/classes com.miniredis.tools.LoadGenerator

# Compare Virtual Threads vs Platform Threads:
java -cp target/classes com.miniredis.tools.LoadGenerator 127.0.0.1 6379 200 25 virtual 0
java -cp target/classes com.miniredis.tools.LoadGenerator 127.0.0.1 6379 200 25 platform 0

# Load 50,000 short-lived keys (5-second TTL) for GC / heap inspection:
java -cp target/classes com.miniredis.tools.LoadGenerator 127.0.0.1 6379 100 500 virtual 5
```

---

## JVM Diagnostics X-Ray Playbook (Milestone 7)
1. **Start Mini-Redis with explicit heap + ZGC:**
   ```bash
   java -Xms128m -Xmx256m -XX:+UseZGC -cp target/classes com.miniredis.Main
   ```
2. **Find its PID:**
   ```bash
   jps -l
   ```
3. **Inspect live threads (including Virtual Threads & `ttl-sweeper`):**
   ```bash
   jcmd <PID> Thread.dump_to_file threads.txt
   ```
4. **Watch TTL Sweeper + GC reclaim memory:**
   ```bash
   # Load 50,000 keys with a 5-second TTL
   java -cp target/classes com.miniredis.tools.LoadGenerator 127.0.0.1 6379 100 500 virtual 5

   # Inspect heap right after loading (or take a full heap dump)
   jcmd <PID> GC.heap_info
   jcmd <PID> GC.heap_dump before_gc.hprof

   # Wait ~10 seconds for TtlSweeper to purge expired keys, trigger GC, and compare!
   jcmd <PID> GC.run
   jcmd <PID> GC.heap_info
   ```
