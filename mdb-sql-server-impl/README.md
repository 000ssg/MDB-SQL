# mdb-sql-server — PostgreSQL Wire Protocol Server

![Java 25](https://img.shields.io/badge/Java-25-blue?logo=openjdk)
![Version 0.2.0-SNAPSHOT](https://img.shields.io/badge/version-0.2.0-SNAPSHOT-orange)
![Tests 55](https://img.shields.io/badge/tests-55-brightgreen)
![License MIT](https://img.shields.io/badge/license-MIT-green)

PostgreSQL wire protocol v3 TCP server for MDB-SQL. Enables any PostgreSQL-compatible
client (psql, JDBC, pgAdmin, DBeaver) to connect to an MDB-backed SQL engine.

The networking layer is abstracted behind `NetworkTransport`, with two built-in
implementations: `BlockingTransport` (default, pure NIO + virtual threads) and
`LegoFlowTransport` (lego-flow service lifecycle integration).

> **Architecture and design details**: [ARCHITECTURE.md](doc/ARCHITECTURE.md)

---

## Table of Contents

- [Architecture](#architecture)
- [NetworkTransport Abstraction](#networktransport-abstraction)
- [Implementations](#implementations)
  - [BlockingTransport (default)](#blockingtransport)
  - [LegoFlowTransport](#legoflowtransport)
- [ConnectionHandler](#connectionhandler)
- [SocketDataChannel](#socketdatachannel)
- [MdbSqlServer](#mdbsqlserver)
- [PgWireSession](#pgwiresession)
- [Custom Transport](#custom-transport)
- [Configuration](#configuration)

---

<a id="architecture"></a>
## Architecture

```mermaid
flowchart TD
    Client[PostgreSQL Client<br/>psql / JDBC / pgAdmin] -->|PG Wire v3 TCP| Transport
    subgraph Transport Layer
        BlockingTransport[BlockingTransport<br/>ServerSocketChannel + VirtualThreads]
        LegoFlowTransport[LegoFlowTransport<br/>lego-flow ServiceContext + VirtualThreads]
    end
    Transport -->|DataChannel| Session[PgWireSession<br/>PG Wire v3 Protocol Handler]
    Session -->|SQL text| Engine[DialectEngineFactory]
    Engine --> MDB[(MDB Column Store)]
```

```mermaid
flowchart LR
    MdbSqlServer -->|owns| NetworkTransport
    NetworkTransport -->|"start(ConnectionHandler)"| AcceptLoop
    AcceptLoop -->|"onConnection(DataChannel)"| PgWireSession
    PgWireSession -->|"SocketDataChannel.channel()"| NIO_Streams[java.nio.channels.Channels]
    NIO_Streams --> DataInputStream
    NIO_Streams --> DataOutputStream
```

---

<a id="networktransport-abstraction"></a>
## NetworkTransport Abstraction

`NetworkTransport` is the central extension point for the server's networking layer.

```java
public interface NetworkTransport extends AutoCloseable {
    /** Start accepting connections; call handler for each new TCP connection. */
    void start(ConnectionHandler handler) throws IOException;
    /** Stop accepting and release resources. */
    void stop();
    /** Actual bound port (useful when port=0 was configured). */
    int port();
    /** Whether the transport is currently accepting connections. */
    boolean isRunning();
    /** Delegates to stop(). */
    @Override default void close() { stop(); }
}
```

### Lifecycle

1. Construct the transport (does **not** bind yet).
2. Call `start(handler)` — binds the server socket, starts the accept loop.
3. Call `stop()` or `close()` — stops accepting, closes bound socket.

---

<a id="implementations"></a>
## Implementations

<a id="blockingtransport"></a>
### BlockingTransport (default)

`BlockingTransport` is the default implementation used when no transport is specified.

- Uses `ServerSocketChannel.configureBlocking(true)`
- Uses `Executors.newVirtualThreadPerTaskExecutor()` — one virtual thread per connection
- Wraps each accepted `SocketChannel` in a `SocketDataChannel`
- Tracks total connection count via `connectionCount()`

**Usage:**
```java
// MdbSqlServer.start(config) uses BlockingTransport automatically
try (MdbSqlServer server = MdbSqlServer.start(config)) {
    // ...
}

// Explicit:
NetworkTransport transport = new BlockingTransport("localhost", 5432);
try (MdbSqlServer server = MdbSqlServer.start(config, transport)) {
    // ...
}
```

<a id="legoflowtransport"></a>
### LegoFlowTransport

`LegoFlowTransport` integrates with lego-flow's service lifecycle via `ServiceContext`.
It uses the same NIO + virtual threads pattern as lego-flow's `PassThroughConnection`.

- Uses `ServerSocketChannel.configureBlocking(true)` (lego-flow pattern)
- Uses `Executors.newVirtualThreadPerTaskExecutor()` (lego-flow pattern)
- Holds a `ServiceContext` whose lifecycle mirrors the transport's start/stop
- Records connection events in lego-flow `ProcessorStatistics`
- Tracks `totalConnectionCount()` and `activeConnectionCount()`

**Usage:**
```java
// Default anonymous ServiceContext:
NetworkTransport transport = new LegoFlowTransport("localhost", 5432);

// With a custom lego-flow ServiceContext:
ServiceContext ctx = new DefaultServiceContext(ServiceUser.shared("mdb-sql"));
NetworkTransport transport = new LegoFlowTransport("localhost", 5432, ctx);

try (MdbSqlServer server = MdbSqlServer.start(config, transport)) {
    // ...
}
```

**Statistics:**
```java
LegoFlowTransport lft = (LegoFlowTransport) server.transport();
System.out.println("Total connections: " + lft.totalConnectionCount());
System.out.println("Active connections: " + lft.activeConnectionCount());
```

---

<a id="connectionhandler"></a>
## ConnectionHandler

`ConnectionHandler` is a `@FunctionalInterface` called once per accepted connection.

```java
@FunctionalInterface
public interface ConnectionHandler {
    void onConnection(DataChannel channel) throws IOException;
}
```

`MdbSqlServer` uses it internally:
```java
transport.start(channel -> new PgWireSession(channel, config).run());
```

---

<a id="socketdatachannel"></a>
## SocketDataChannel

`SocketDataChannel` wraps a blocking `SocketChannel` as a lego-flow `DataChannel`.

```java
public class SocketDataChannel implements DataChannel {
    public SocketDataChannel(SocketChannel channel) { ... }
    @Override public int read(ByteBuffer buffer) throws IOException { ... }
    @Override public int write(ByteBuffer buffer) throws IOException { ... }
    @Override public boolean isOpen() { ... }
    @Override public SelectionKey getSelectionKey() { return null; } // blocking mode
    @Override public void close() throws IOException { ... }
    public SocketChannel channel() { ... } // for Channels.newInputStream/newOutputStream
}
```

`getSelectionKey()` always returns `null` because blocking channels are not registered
with a `Selector`. The transport uses virtual threads for I/O multiplexing instead.

---

<a id="mdbsqlserver"></a>
## MdbSqlServer

`MdbSqlServer` owns the transport and wires it to `PgWireSession` creation.

```java
// Default (BlockingTransport):
MdbSqlServer server = MdbSqlServer.start(config);

// With lego-flow:
MdbSqlServer server = MdbSqlServer.start(config, new LegoFlowTransport("localhost", 0));

// Port discovery (ephemeral port):
int actualPort = server.port();

// Access transport:
NetworkTransport transport = server.transport();

// Stop:
server.stop();   // or server.close() for try-with-resources
```

---

<a id="pgwiresession"></a>
## PgWireSession

`PgWireSession` implements PG wire protocol v3 for a single connection.
It accepts a `DataChannel` instead of a `Socket`.

- If the channel is `SocketDataChannel`, uses `Channels.newInputStream/newOutputStream` (fast path).
- Otherwise, uses internal `DataChannelInputStream`/`DataChannelOutputStream` ByteBuffer adapters.
- Handles: startup, SSL denial, trust auth, simple query, extended query, transactions.

---

<a id="custom-transport"></a>
## Custom Transport

To provide a completely custom transport (e.g. TLS, QUIC, Unix domain sockets):

```java
public class MyTransport implements NetworkTransport {
    @Override
    public void start(ConnectionHandler handler) throws IOException {
        // bind, start accept loop, call handler.onConnection(channel) per connection
    }
    @Override public void stop() { ... }
    @Override public int port() { ... }
    @Override public boolean isRunning() { ... }
}

MdbSqlServer server = MdbSqlServer.start(config, new MyTransport());
```

If the channel wraps a `SocketChannel`, extend `SocketDataChannel`. Otherwise,
implement `DataChannel` directly.

---

<a id="configuration"></a>
## Configuration

`MdbSqlServerConfig` is a record with a builder:

```java
MdbSqlServerConfig config = MdbSqlServerConfig.builder()
        .host("localhost")
        .port(5432)                // 0 = ephemeral
        .fragmentStore(fs)
        .descriptorStore(ds)
        .txManager(txMgr)
        .basePath(Path.of("/data"))
        .defaultNamespace("public")
        .defaultDialect(DialectDatabase.DialectType.POSTGRESQL)
        .build();
```

| Field | Default | Description |
|-------|---------|-------------|
| `host` | `"localhost"` | Bind host |
| `port` | `5432` | Bind port (0 = ephemeral) |
| `defaultDialect` | `POSTGRESQL` | SQL dialect |
| `olapEnabled` | `false` | Enable OLAP engine |
| `streamingEnabled` | `false` | Enable streaming engine |
| `defaultNamespace` | `"public"` | MDB namespace |
| `fragmentStore` | required | MDB column storage |
| `descriptorStore` | required | Table schema storage |
| `txManager` | optional | Transaction manager |
| `basePath` | required | Schema file base path |
