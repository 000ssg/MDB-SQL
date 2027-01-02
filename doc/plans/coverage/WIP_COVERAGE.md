# Coverage Ledger — unify_0_2_0

Append-only record of coverage baselines, floor ratchets, and pin tests.
The live floors are in root `build.gradle.kts` → `coverageFloors`; this
ledger explains WHY each floor is where it is. Per-module coverage policy
entries live in each module's `doc/REQUIREMENTS.md`.

Policy (mirrors lego-flow / PEX / MDB): per-module LINE floor, 80 % default;
modules measured below 80 % in the baseline get a ratcheted floor at the next
lower 5 % step so they have room to climb. `mdb-sql-benchmarks` (performance
measurements, not correctness tests) and `mdb-sql-demos` (usage examples) are
OUT of the Java floor. Missing exec data hard-fails the gate. Test-only
modules (no production classes) and no-in-module-test modules are skipped
with a log line. A zero-headroom floor plus CI timing variance flips the
gate — the fix is pin tests, never lowering the floor.

## Measurement scope note

Per-module measurement counts each module's OWN in-module tests against its
OWN production classes. The two `*-integration` modules and
`mdb-sql-interop-tests` are test-only (no `src/main`): their tests exercise
the bridge/server code, which is measured in those modules' own in-module
runs instead. Consequences at baseline:

- `mdb-sql-server-impl` measures only `PgTypeMapperTest` — the wire/session
  state machine (`PgWireSession`, transports) is exercised by
  `mdb-sql-integration` (`PgWireProtocolTest`, `NetworkTransportTest`), so
  the module reads 6.3 %.
- `mdb-nosql-bridge` had no in-module tests at baseline (its feature suite
  lives in `mdb-nosql-integration`) — coverage climb #3 added the in-module
  serializer/tracking/factory suite, so the module is measured in-module now.

## Baseline (unify_0_2_0, JDK 25, JaCoCo 0.8.14)

Measured: `./gradlew clean test -PenableCoverage=true jacocoTestReport
jacocoCoverageGate` (fresh run, 2026-12-31).

| module | line % | floor | note |
|--------|--------|-------|------|
| mdb-sql-bridge | 45.11 | 45 | distributed classes + predicate translator unwired (see root ARCHITECTURE known limitations) |
| mdb-sql-server-impl | 6.27 | 5 | in-module: `PgTypeMapperTest` only; wire/session covered externally (see scope note) |
| mdb-sql-integration | — | — | test-only module; skipped |
| mdb-nosql-integration | — | — | test-only module; skipped |
| mdb-nosql-bridge | — | — | no in-module tests (suite in mdb-nosql-integration); skipped |
| mdb-sql-benchmarks | — | — | out of scope (performance) |
| mdb-sql-demos | — | — | out of scope (demo apps) |
| mdb-sql-interop-tests | — | — | test-only module (opt-in interop cells); skipped (added Phase 5) |
| **aggregate (2 in-scope modules)** | **30.2** | **30** | ratchet upward as module floors climb |

Re-baseline (Phase 5, 2026-12-31): the 14 interop execs moved from
`mdb-sql-bridge` to `mdb-sql-interop-tests` (test-only, skipped) shrank the
in-module measurement scope — one smoke test stayed in the bridge. New
measurements: bridge 44.3 % → floor 40; aggregate 29.7 % → floor 25
(next-lower 5 % steps). Structural re-calibration of a changed scope, not a
variance flake — the "never lower the floor" rule covers variance, not
scope changes.

Re-measurement (coverage climb #1, 2027-01-01): 21 in-module tests added to
`mdb-sql-server-impl` — `PgWireSession` cycles over a scripted `DataChannel`
(13), `BlockingTransport` lifecycle on port 0 (6), `MdbSqlServer` over a real
socket (2) — so the module now measures the wire/session state machine
itself, not just the type mapper (see the scope note above). New
measurements: server-impl 6.3 % → 73.9 % → floor 5 → 70; aggregate 29.7 % →
55.8 % → floor 25 → 55 (next-lower 5 % steps). Bridge unchanged (44.3 % /
floor 40). This is the planned climb (climb target #1), not a scope
change.

Re-measurement (coverage climb #2, 2027-01-01): 36 in-module tests added to
`mdb-sql-bridge` — `DistributedSqlNodeTest` (7; 1-master + 1-remote cluster
on ephemeral ports via `DialectEngineFactory.distributed`, incl.
remote→master delta propagation), `MdbPredicateTranslatorTest` (17; the
push-down translation contract, standalone — the translator has no
production callers yet), `MdbDdlBridgeTest` (12; schema-change relay +
after-DDL reconciliation). All nine previously zero-coverage classes are now
measured in-module (the distributed set, `MdbDdlBridge`,
`MdbPredicateTranslator`). New measurements: bridge 44.3 % → 70.1 % → floor
40 → 70; aggregate 55.8 % → 71.8 % → floor 55 → 70 (next-lower 5 % steps).
Note: the bridge floor carries thin headroom (0.1 pt) — if CI variance flips
the gate, the fix is pin tests for the timing-dependent lines, never
lowering the floor.

Re-measurement (coverage climb #3, 2027-01-01): 36 in-module tests added to
`mdb-nosql-bridge` — `SimpleJsonTest` (11; scalar/collection/escape
round-trips + malformed-input contract), `MdbCollectionSerializerTest`
(6; document ↔ raw-fragment byte layout incl. the exact-length walk and the
`_id`-is-not-in-the-JSON-slot contract), `TrackingNoSqlCollectionTest`
(14; modified-`_id` tracking over insert/update/replace/delete + the
partial-fragment analysis threshold), `NoSqlDialectFactoryTest` (5; engine
creation per dialect + persist → load over a shared `InMemoryFragmentStore`).
The module leaves the skip list and joins the in-scope set. New
measurements: nosql-bridge unmeasurable → 92.1 % → floor 90 (next-lower 5 %
step); aggregate over the now-3 in-scope modules 71.8 % → 75.7 % → floor
70 → 75 (next-lower 5 % step; server-impl re-measured at 74.4 %). Note:
the aggregate floor carries thin headroom (0.7 pt) — if CI variance flips
the gate, the fix is pin tests, never lowering the floor.

## Gate skip policy

| category | modules | behaviour |
|----------|---------|-----------|
| test-only | mdb-sql-integration, mdb-nosql-integration, mdb-sql-interop-tests | no production classes — the report is empty by design; gate logs `SKIPPED — test-only module (no production classes)` |
| no in-module tests | _(none — mdb-nosql-bridge left this category in climb #3)_ | if it reappears, the gate logs `SKIPPED — no in-module tests`; a missing report WITH test results hard-fails (exec wiring broken) |
| out of scope | mdb-sql-benchmarks, mdb-sql-demos | performance/demo modules; excluded from the floor |

## Pin tests

Audited 2026-12-31: no timing-flipping branches in the measured modules —
`mdb-sql-bridge` and `mdb-sql-server-impl` main code contain no
timeouts / backoffs / staleness windows / deadline logic (grep:
`currentTimeMillis|nanoTime|Instant.now|Duration|timeout|Thread.sleep|
deadline|stale` → 0 hits). Coverage is stable across runs; no pin tests
required at baseline.

## Floor history

- 2026-12-31 — baseline set (Phase 3): bridge 45, server-impl 5, aggregate 30.
  Uniform target 80 %; the ledger tracks the climb (test-work targets below).
- 2026-12-31 — re-baselined (Phase 5): bridge 45 → 40, aggregate 30 → 25.
  The 14 interop execs moved to `mdb-sql-interop-tests` shrank the bridge's
  in-module scope (45.11 % → 44.3 %); one smoke test stayed in the module.
- 2027-01-01 — climb #1: server-impl 5 → 70 (73.9 % measured; 21 in-module
  wire tests — scripted-channel session cycles, transport lifecycle,
  real-socket server), aggregate 25 → 55 (55.8 %). Bridge unchanged
  (44.3 % / floor 40).
- 2027-01-01 — climb #2: bridge 40 → 70 (70.1 % measured; 36 in-module tests:
  distributed cluster, predicate push-down, DDL bridge), aggregate 55 → 70
  (71.8 %).
- 2027-01-01 — climb #3: nosql-bridge unmeasurable → 90 (92.1 % measured;
  36 in-module tests: JSON serializer, fragment layout, tracking, dialect
  factory), aggregate 70 → 75 over the now-3 in-scope modules (75.7 %).

## Climb targets (for future sessions — coverage is the task list)

1. **mdb-sql-server-impl (6 %)** — DONE 2027-01-01 (climb #1; floor 5 → 70,
   73.9 % measured): in-module wire tests added — `PgWireSession`
   handshake/simple-query/extended-query cycles against a scripted
   `DataChannel` (no socket needed), `BlockingTransport` lifecycle tests
   (port 0), `MdbSqlServer` over a real socket. Writing the tests surfaced
   two production fixes (DmlResult row count in CommandComplete tags;
   startup/malformed-frame hardening) — see the module's doc/REQUIREMENTS.md.
2. **mdb-sql-bridge (40 %)** — DONE 2027-01-01 (climb #2; floor 40 → 70,
   70.1 % measured): in-module `DistributedSqlNodeTest` (1-master + 1-remote
   cluster via `DialectEngineFactory.distributed`), `MdbPredicateTranslatorTest`
   (standalone contract tests — still no production callers; wiring remains
   root ARCHITECTURE limitation #1), `MdbDdlBridgeTest` (also zero-coverage
   at baseline, unreferenced — pinned standalone). One production fix on the
   way: the translator validated the operator only AFTER encoding the
   literal (`LIKE 'a%'` on a numeric column threw `NumberFormatException`
   instead of returning empty) — see the module's doc/REQUIREMENTS.md.
   Remaining gap to 80 %: the partially-covered classes (TrackingTable,
   MdbSqlDatabase, the remote-store tx paths) — next climb candidate.
3. **mdb-nosql-bridge (unmeasurable in-module)** — DONE 2027-01-01
   (climb #3; unmeasurable → floor 90, 92.1 % measured): thin in-module
   suite added — `SimpleJsonTest`, `MdbCollectionSerializerTest`,
   `TrackingNoSqlCollectionTest`, `NoSqlDialectFactoryTest`. The full
   NoSQL feature matrix remains in `mdb-nosql-integration`. One doc fix on
   the way: the serializer javadoc claimed a little-endian layout, but the
   code uses the `ByteBuffer` default (big-endian) — the layout-contract
   test now pins the actual order.
