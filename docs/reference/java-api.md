# Java 25 SDK Reference (`impulse-graph-java`)

!!! tip "Looking for Enterprise JVM Guides, AOT Codegen, Maven Plugin, or Kubernetes Lifecycle?"
    Visit the **[Java & JVM Enterprise Hub](../ecosystems/java/index.md)** for full walkthroughs on `impulse-bom` & JDK 21/25 flags, **[Building Snapshots in Java](../ecosystems/java/building-snapshots.md)**, **[Schema-First AOT Code Generation](../ecosystems/java/aot-codegen.md)**, **[Maven Plugin (7 Mojos)](../ecosystems/java/maven-and-build-tooling.md)**, **[Pure-Java CLI (`impulse-j`)](../ecosystems/java/cli-impulse-j.md)**, **[Kubernetes & Hot-Swap Lifecycle](../ecosystems/java/kubernetes-and-lifecycle.md)**, and **[Kotlin, Scala 3 & Clojure](../ecosystems/java/jvm-languages.md)**.

The **Pure Java 21 LTS / 25+ Engine** (`impulse-graph-java`) is a standalone, zero-dependency implementation of the Impulse Graph Engine and `ImpulseVM`. It uses the Java Foreign Function & Memory (FFM) API (`MemorySegment`, `Arena`) to mount `.imps` binary snapshots directly off-heap, combined with the Vector API (`jdk.incubator.vector`) and `MethodHandle` C2 JIT combinators.

Because graph traversals over 128-byte-aligned CSR/CSC arrays are primarily **memory-bandwidth and cache-line bound**, `impulse-graph-java` executes within **`1.5x–2.0x` of the Native C++20 kernel** (specifically **`1.65x`** on 1.47B-edge `twitter-2010` BFS: `240.29 ms` Java vs. `145.00 ms` C++) with a **JFR-verified zero-allocation hot path** (`0.00 ms` GC pauses). In enterprise microservice benchmarks simulating multi-hop ReBAC authorization queries against a realistic directory corpus of 600,000 users, JFR profiling shows that Jackson JSON serialization of the query response (`1.91 µs – 2.56 µs`) consumes **`3.5x to 73x` more CPU time** than the Impulse Graph query itself (`0.026 µs – 0.552 µs`)—making Pure Java 25 wholly suitable for demanding enterprise workloads without JNI wrappers or inherited CVEs. See **[Benchmarks](../benchmarks.md)** for full details.

!!! info "Interactive Aggregated Javadocs"
    Browse the full multi-module HTML Javadoc site at [**`/javadoc/index.html`**](/javadoc/index.html).

| Javadoc Package | Module | Description |
| :--- | :--- | :--- |
| [**`org.impulsegraph.api`**](/javadoc/org/impulsegraph/api/package-summary.html) | `impulse-api` | `ImpulseGraphSnapshot`, `RelationSnapshot`, `ImpulseGraphQuery`, `IdMapper<K>` |
| [**`org.impulsegraph.api.schema`**](/javadoc/org/impulsegraph/api/schema/package-summary.html) · [**`lifecycle`**](/javadoc/org/impulsegraph/api/lifecycle/package-summary.html) | `impulse-api` | `GraphManifest`, `SchemaYamlCodec`, `SchemaValidator`, `SnapshotResolver`, `ConsumerSchemaContext`, `SwapResult` *(v0.11)* |
| [**`org.impulsegraph.api.traversal`**](/javadoc/org/impulsegraph/api/traversal/package-summary.html) | `impulse-api` | Kleisli frontier pipeline (`DomainView`, `Traversal<T>`, `Reducer`) |
| [**`org.impulsegraph.api.context`**](/javadoc/org/impulsegraph/api/context/package-summary.html) | `impulse-api` | Logical query catalog & execution (`GraphContext`, `GraphSession`, `QueryParams`, `QueryResult`, `FrontierHandle`, `QueryWorkspace`, `GraphContextConfig`) *(v0.11)* |
| [**`org.impulsegraph.api.statement`**](/javadoc/org/impulsegraph/api/statement/package-summary.html) | `impulse-api` | `RowReader` cursor (and deprecated `ImpulseStatement`) |
| [**`org.impulsegraph.api.bitset`**](/javadoc/org/impulsegraph/api/bitset/package-summary.html) | `impulse-api` | Zero-copy off-heap bitsets (`ImpulseBitSet`, `OffHeapBitSet`) |
| [**`org.impulsegraph.compiler.ast`**](/javadoc/org/impulsegraph/compiler/ast/package-summary.html) | `impulse-api` | AST node representations and lexical bindings |
| [**`org.impulsegraph.storage.csr`**](/javadoc/org/impulsegraph/storage/csr/package-summary.html) · [**`schema`**](/javadoc/org/impulsegraph/storage/schema/package-summary.html) | `impulse-storage` | `BinarySnapshotLoader`, `GraphSnapshot`, `SnapshotSwapManager`, `ImpulseHealthIndicator`, `SnapshotContractValidator`, `SnapshotSchemaExtractor` |
| [**`org.impulsegraph.vm`**](/javadoc/org/impulsegraph/vm/package-summary.html) · [**`lifecycle`**](/javadoc/org/impulsegraph/vm/lifecycle/package-summary.html) | `impulse-vm` | `ImpulseVmInterpreter`, `ImpulseVmValidator`, `ImpulseMethodHandleCompiler`, `CompiledQuery`, `VmQueryContext`, `VmLaneFrontier`, `SnapshotLifecycleManager` |
| [**`cypher`**](/javadoc/org/impulsegraph/compiler/cypher/package-summary.html) · [**`cel`**](/javadoc/org/impulsegraph/compiler/cel/package-summary.html) · [**`passes`**](/javadoc/org/impulsegraph/compiler/passes/package-summary.html) · [**`emitter`**](/javadoc/org/impulsegraph/compiler/emitter/package-summary.html) | `impulse-compiler` | Multi-pass `ImpScheme` / `openCypher` / `CEL` compiler, Stage 1 & Stage 2 passes, and bytecode emitter |
| [**`org.impulsegraph.builder.api`**](/javadoc/org/impulsegraph/builder/api/package-summary.html) | `impulse-builder` | Streaming `SnapshotBuilder`, `DomainDefinition`, `RelationDefinition` |
| [**`org.impulsegraph.spec.v0_9`**](/javadoc/org/impulsegraph/spec/v0_9/package-summary.html) | `impulse-spec` | Binary Snapshot Format FFM memory layouts and protocol constants |

---

## 1. Maven & Gradle Coordinates (`org.impulsegraph`)

!!! note "Maven Central (`0.10.1`)"
    `org.impulsegraph:*:0.10.1` is published on Maven Central (`impulse.version = 0.10.1`). For local snapshot builds from source, run `mvn clean install -DskipTests` in `impulse-graph-java`.

=== "Maven (`pom.xml`)"
    ```xml
    <dependencies>
        <dependency>
            <groupId>org.impulsegraph</groupId>
            <artifactId>impulse-api</artifactId>
            <version>${impulse.version}</version>
        </dependency>
        <dependency>
            <groupId>org.impulsegraph</groupId>
            <artifactId>impulse-storage</artifactId>
            <version>${impulse.version}</version>
        </dependency>
        <dependency>
            <groupId>org.impulsegraph</groupId>
            <artifactId>impulse-vm</artifactId>
            <version>${impulse.version}</version>
        </dependency>
        <dependency>
            <groupId>org.impulsegraph</groupId>
            <artifactId>impulse-compiler</artifactId>
            <version>${impulse.version}</version>
        </dependency>
    </dependencies>
    ```

=== "Gradle (`build.gradle.kts`)"
    ```kotlin
    dependencies {
        implementation("org.impulsegraph:impulse-api:$impulseVersion")
        implementation("org.impulsegraph:impulse-storage:$impulseVersion")
        implementation("org.impulsegraph:impulse-vm:$impulseVersion")
        implementation("org.impulsegraph:impulse-compiler:$impulseVersion")
    }
    ```

---

## 2. Snapshot Loading & Domain-Bound Traversals

### 2.1 `BinarySnapshotLoader` & `ImpulseGraphSnapshot`
Mounts an immutable `.imps` file directly off-heap inside a `java.lang.foreign.Arena`:

```java
import java.lang.foreign.Arena;
import java.nio.file.Path;
import org.impulsegraph.api.ImpulseGraphSnapshot;
import org.impulsegraph.storage.csr.BinarySnapshotLoader;

try (Arena arena = Arena.ofShared()) {
    ImpulseGraphSnapshot snap =
        BinarySnapshotLoader.loadSnapshot(Path.of("social.imps"), arena).getGraph();

    System.out.printf("Domains: %s, Relations: %d, Off-Heap Bytes: %d%n",
        snap.getDomainNames(), snap.getRelationCount(), snap.getOffHeapMemorySizeBytes());
}
```

### 2.2 `DomainView` & `Traversal<T>`
Every traversal anchors to an explicit domain (`snap.domain("User")`), establishing the 0-indexed dense ID space $0 \dots N_d-1$:

```java
DomainView users = snap.domain("User");

// 1. Seed from business key, walk edge, and filter with CEL
List<String> friendKeys = users.fromKey("usr_alice")
    .out("FOLLOWS")
    .filter("node.age >= 21 && node.active == true")
    .toKeyList();

// 2. Unbounded fixed-point reachability (transitive closure)
Set<Long> reachableGroups = users.from(42L)
    .out("MEMBER_OF")
    .repeatUntilStable("PARENT_GROUP")
    .toSet();

// 3. Monoidic state projection and reduction
ImpulseBitSet highSpendProducts = users.from(1L, 2L, 3L)
    .outWithState("PURCHASED", "state.total_spend:SUM = edge.amount")
    .project("state.spend_with_tax = state.total_spend * 1.08")
    .filter("state.spend_with_tax >= 100.0")
    .toBitSet();
```

See [State Projections, Reducers & Loops](../query-api/advanced-querying.md) for the full list of monoidic `:MIN`, `:MAX`, `:SUM`, `:AVG`, `:ARGMIN`, and `:ARGMAX` reducers.

| Interface | Core Methods |
| :--- | :--- |
| **`DomainView`** | `all()`, `from(long...)`, `from(ImpulseBitSet)`, `fromKey(String)`, `fromKeys(String...)`, `first(int)`, `fromRandom(int)`, `toDenseId(String)`, `toKey(long)` |
| **`Traversal<T>`** | `.filter(cel)`, `.project(cel)`, `.withParam(k, v)`, `.out(rel)`, `.out(rel, cel)`, `.out(rel, Reducer)`, `.outWithState(rel, stateExpr)`, `.in(rel)`, `.repeatUntilStable(rel)`, `.repeatUntilStable(rel, cel)`, `.repeat(n, rel)`, `.toBitSet()`, `.toList()`, `.toSet()`, `.toKeyList()`, `.toKeySet()`, `.count()`, `.toImpAsm()` |

---

## 3. Logical Query Context (`GraphContext`, `GraphSession` & `QueryResult`)

`GraphContext` separates the **logical query catalog** (thread-safe and virtual-thread-safe, with a lock-free bounded proc cache, `Semaphore`-guarded workspace pool, and `EAGER_STRICT` blue/green `swap(...)`) from the physical `.imps` file (`ImpulseGraphSnapshot`). Language selection is explicit (`impCypher`, `impK`, `impLog`, `impScheme`):

```java
GraphContextConfig cfg = GraphContextConfig.builder()
    .maxWorkspaces(16)
    .defaultGasLimit(100_000L)
    .build();

try (GraphContext ctx = GraphContext.open(Path.of("social.imps"), cfg)) {
    String q = "MATCH (u:User)-[:KNOWS*]->(f:User) WHERE u.id = $seed RETURN f";
    ctx.pin(QueryLanguage.IMP_CYPHER, q);

    // 1. Single-shot auto-cached execution (materialized QueryResult)
    QueryResult res = ctx.impCypher(q, QueryParams.builder().bindNode("seed", 42L).build());
    try (RowReader rows = res.rows()) {
        while (rows.next()) {
            long friendId = rows.getNodeId(0);
        }
    }

    // 2. Epoch-pinned multi-step session (prevents StaleEpochException across concurrent swaps)
    try (GraphSession session = ctx.openSession()) {
        FrontierHandle f1 = session.impCypher(q, QueryParams.builder().bindNode("seed", 42L).build()).toFrontier();
        QueryResult f2 = session.impCypher(q, QueryParams.builder().bindFrontier("seed", f1).build());
    }

    // 3. Blue/green atomic swap (recompiles pinned plans before cutover, drains old epoch)
    ctx.swap(Path.of("social_v2.imps"));
}
```

> `ImpulseGraphSnapshot.prepare(String)` and `ImpulseStatement` are deprecated as of `0.11.0`.

---

## 4. `ImpulseVM` v0.11 Execution, Workspaces & Multi-Lane (`org.impulsegraph.vm`)

`org.impulsegraph.vm` implements the **`impOps` v0.11 ISA** (80 active opcodes `0x00`–`0x6F` + `0xFF`, 493 active subops / 494 total, generated via `ImpulseIsaTables`) with zero hot-path heap allocations over caller-owned FFM `MemorySegment` workspaces.

### 4.1 Core v0.11 VM Classes (`org.impulsegraph.vm`)

| Class | Role |
| :--- | :--- |
| **`ImpulseMemoryPlanner`** | Computes static worst-case `minScratchBytes`, `guaranteedScratchBytes`, and `maxResultBytes` for a `.impb` program bound to a snapshot. |
| **`ImpulseWorkspace`** | Caller-owned off-heap scratch workspace (128B-aligned) hosting the 256-byte 3-bank hot frame (`R/F/V`), adaptive 3-tier frontiers (`ImpulseFrontier`), vectors (`ImpulseVector`), L1 morsel scratchpads, and $O(1)$ `frontier_epoch++` reset. |
| **`ImpulseInterpreter` & `ImpulseMethodHandleCompiler`** | Dispatches Pillars 1–5 (`ImpulsePillar1Ops`..`ImpulsePillar5Ops`) and compiles monomorphic `MethodHandle` combinator chains for HotSpot C2 inlining. |
| **`ImpulseValidator` & `ImpulseContextHash`** | Load-time bytecode verifier (MBZ, `0xFF` pairing, CFG & morsel race-freedom) and Dual `ICTX` v2 `XXH3-64` (64-bit) digest generator. |

### 4.2 `VmLaneFrontier` & Multi-Lane Pillar 5 (`0x60`–`0x6F`)

`VmLaneFrontier` backs bit-sliced multi-lane frontiers (`WIDTH_8(8)`, `WIDTH_16(16)`, `WIDTH_32(32)`, `WIDTH_64(64)`) in the `F0..F15` bank alongside optional per-relation counterfactual edge trip masks:

* **`VmLaneFrontier.selectLaneWidth(int k)`**: Selects the narrowest hardware tier capable of holding `k` active lanes.
* **`ImpulsePillar5Ops`**: Executes multi-lane seeding/walks/quorum/reductions (`0x60`–`0x67`), Vamana ANN & SIMD reranking (`0x69`–`0x6A`), lane-state slabs (`0x6B`–`0x6E`), and GNN vector pooling (`0x6F`) with 100% bitwise parity against C++20 and the OCaml oracle.

---

## 5. Streaming Snapshot Builder & Blue/Green Swaps

### 5.1 `SnapshotBuilder` (`org.impulsegraph:impulse-builder`)
Streams page-aligned, 128-byte-aligned `.imps` snapshots direct-to-disk in $O(\text{chunk})$ memory (see [Building Snapshots in Java](../ecosystems/java/building-snapshots.md)):

```java
SnapshotBuilder.create()
    .withStagingDirectory(Path.of("/tmp/staging"))
    .addDomain("User", DomainDefinition.builder(100_000L).idWidth(PrimitiveWidth.UINT32).build())
    .addRelation("KNOWS", RelationDefinition.builder("User", "User")
        .addTopology(Topology.CSR, CompressionScheme.RAW)
        .dataSource(edgeDataSource).build())
    .writeTo(Path.of("graph.imps"));
```

### 5.2 `SnapshotSwapManager<T>` (`org.impulsegraph:impulse-storage`)
Epoch-tracked atomic A/B pointer swap manager for rotating live `.imps` snapshots without blocking active reader threads:

```java
SnapshotSwapManager<GraphSnapshot> swapManager = new SnapshotSwapManager<>(initialGraph);

// Reader thread: zero-lock epoch acquisition
var holder = swapManager.acquireCurrent();
if (holder != null) {
    try {
        GraphSnapshot current = holder.getResource();
        // Execute lock-free traversal...
    } finally {
        holder.release();
    }
}

// Background updater thread: atomic pointer swap
swapManager.swap(newGraphSnapshot);
```

---

## 6. JVM Languages (Kotlin, Scala 3 & Clojure) & Build Plugins

Because `impulse-api` uses standard Java interfaces without checked exceptions or runtime lambdas, it is directly usable from **Kotlin** (`org.impulsegraph:impulse-kotlin`), **Scala 3** (`org.impulsegraph:impulse-scala_3`), and **Clojure** (`org.impulsegraph:impulse-clojure`). See **[Kotlin, Scala 3, Clojure & Java API](../ecosystems/java/jvm-languages.md)** for full language examples.

### Maven Schema Code Generation (`impulse-codegen` & `impulse-maven-plugin`)
To generate strongly-typed domain views, `<Domain>Id` records, CEL metamodels, and zero-allocation `RowView` cursors from a declarative [`.imps.schema.yaml`](spec/schema-specification.md) file during your build (see **[Schema-First AOT Codegen](../ecosystems/java/aot-codegen.md)** and **[Maven Plugin & Build-Time AOT Pipeline](../ecosystems/java/maven-and-build-tooling.md)** for all 7 `v0.11` Mojos):

```xml
<plugin>
    <groupId>org.impulsegraph</groupId>
    <artifactId>impulse-maven-plugin</artifactId>
    <version>${impulse.version}</version>
    <executions>
        <execution>
            <goals>
                <goal>generate</goal>
            </goals>
        </execution>
    </executions>
    <configuration>
        <schemaFile>${project.basedir}/src/main/resources/schema.yaml</schemaFile>
        <outputDirectory>${project.build.directory}/generated-sources/impulse</outputDirectory>
        <packageName>com.example.graph.generated</packageName>
    </configuration>
</plugin>
```
