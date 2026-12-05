# Compiler Pipeline & ImpulseVM Execution

Every query in **Impulse Graph Engine**—whether written in the Fluent API, openCypher, Google CEL, ImpLog (Datalog), or ImpK (GraphBLAS)—compiles through a single multi-pass pipeline into **64-bit `impOps` bytecode** and executes on **`ImpulseVM`**.

```mermaid
flowchart LR
    FE["1. Query Frontends\nFluent API • openCypher\nCEL • ImpLog • ImpK"] --> IR["2. ImpScheme IR (.impscm)\nHomoiconic S-Expr AST"]
    IR --> S1["3. Stage 1 Optimizer\nSnapshot-Agnostic\nConstant Folding & Algebra"]
    S1 --> S2["4. Stage 2 Optimizer\nSnapshot-Bound\nZone Maps, Fusion, Push/Pull"]
    S2 --> VM["5. ImpulseVM (R/F/V Banks)\n64-Bit Nibble impOps (.impb)\nJava 25 JIT & C++20 SIMD"]
```

---

## 1. The Immutable Snapshot Optimization Thesis

In traditional relational and graph databases, query optimizers operate under **probabilistic uncertainty**: because the database is mutating concurrently, the planner relies on sampled histograms and must compile conservative execution plans.

> **Because an `.imps` snapshot is 100% immutable, every structural statistic—domain cardinalities ($N_d$), degree bounds, relation multiplicities ($1:1, 1:N, N:1$), null counts, and per-attribute `[min, max]` Zone Maps—is exact.**

Binding a query AST to an `.imps` snapshot turns heuristic query planning into **deterministic algebraic simplification**.

### Two-Stage Optimization Pipeline

To support sub-microsecond plan caching across Blue/Green snapshot swaps, optimization is split into two stages:

| Stage | When It Runs | Key Optimization Passes | Concrete Impact |
| :--- | :--- | :--- | :--- |
| **Stage 1: Snapshot-Agnostic** | Once when a query is registered or parsed | • **AstNormalizationPass & ParameterBindingPass**<br>• **PreBindValidator & CelPredicateFlatteningPass**<br>• **ConstantFoldingPass & MonotonicHomomorphismPass**<br>• **ZoneMapPruningPass & AlgebraicTypeInferencePass** | • Flattens and normalizes CEL ASTs into canonical forms.<br>• Folds constant math and inverts monotonic expressions ($\sqrt{x} < c \implies x < c^2$).<br>• Commutes monotonic functions across reductions ($\max(f(X)) \to f(\max(X))$).<br>• Evaluates constant predicates and zone-map bounds when snapshot statistics are supplied. |
| **Stage 2: Snapshot-Bound** | When binding a query to a specific `.imps` file (`< 2 µs`) | • **BindTimeValidator & DirectionSelectionPass**<br>• **FilterPushdownPass & InjectiveDeduplicationBypassPass**<br>• **MorselFusionPass (`OP_WALK_MORSEL` / `OP_FILTER_MORSEL`)**<br>• **VirtualRelationDecompositionPass**<br>• **PhysicalBindingPass & RegisterAllocationPass** | • Decomposes virtual relations and prunes non-matching partitions.<br>• Validates relation schema and chooses traversal layout/direction (CSR, CSC, or COO).<br>• Pushes atomic predicates into `OP_WALK_FILTERED` and multi-clause CEL into lexical morsels.<br>• Bypasses deduplication on $1:N$ injective relations (`isInjective()`).<br>• Assigns 256-byte 3-bank VM register frames (`R0..R15`, `F0..F15`, `V0..V15`). |

### Inspecting Bytecode Disassembly (`.impas`)

Any compiled query can be disassembled into canonical human-readable **ImpAsm v0.11 (`.impas`)** text assembly (via `ImpAsmDisassembler` in Java or `impulse disassemble` in the CLI):

```impas
; .impb (0x000B) — 3-bank typed register tokens (R/F/V)
.code
  OP_LOAD_PARAM.f          F0, param[0]          ; Seed frontier in F0
  OP_WALK.csc              F1, F0, rel[36]       ; Reverse 1-hop via CSC into F1
  OP_WALK.csr              F2, F1, rel[8]        ; Forward 1-hop via CSR into F2
  OP_COLLECT.frontier_ids  F2, out[0]            ; Materialize surviving IDs into result_buf
  OP_HALT
```

---

## 2. Inside `ImpulseVM`: Registers, JIT & Parallelism

Once emitted as fixed 8-byte little-endian nibble-encoded `impOps` v0.11 words (`[imm16_hi:16 | imm16_lo:16 | s2:4 | s3:4 | dst:4 | s1:4 | flags:4 | subop:4 | opcode:8]`), the program executes on **`ImpulseVM`**:

### 2.1 256-Byte Cache-Aligned Register Frame (`3 × 16` Banks: `R`, `F`, `V`)
Inspired by Lua 5+ and LuaJIT, `ImpulseVM` is a **register-based virtual machine** rather than a stack machine. v0.11 partitions registers into three statically typed 16-register banks — **`R0..R15`** (64-bit scalars + Kleene 3VL validity mask & packed 4-bit `r_type_word`), **`F0..F15`** (epoch-tagged adaptive Tier-0/1/2 & multi-lane frontiers), and **`V0..V15`** (typed columnar vectors & lane-state slabs) — keeping the entire VM execution state (`impulse_vm_state_t`) inside a single **256-byte frame (4 CPU cache lines)** resident in L1 cache.

### 2.2 Pure Java 25 `MethodHandle` JIT Combinators
In the Pure Java 25 engine (`impulse-graph-java`), queries do not sit inside a slow bytecode `switch` loop when evaluating per-edge or per-node filter/projection morsels (`OP_WALK_MORSEL`, `OP_FILTER_MORSEL`):

* `ImpulseMethodHandleCompiler` translates `(opcode, subop, flags)` tuples and lexical morsel bodies directly into monomorphic leaf `java.lang.invoke.MethodHandle` combinators (`MethodHandles.insertArguments`, `foldArguments`, `guardWithTest`).
* The JVM's **C2 JIT compiler** constant-folds the register offsets and inlines the entire chain of morsel operations into contiguous native machine code with **zero virtual method or interpreter dispatch overhead**.
* Two-stage AST optimization and `MethodHandle` JIT tree generation complete in microsecond latencies on modern server hardware with zero runtime bytecode switch interpretation.

### 2.3 Single-Threaded (High-QPS) vs. Multi-Threaded (Batch Analytics) Execution
`ImpulseVM` supports two complementary concurrency modes depending on your workload:

1. **Inter-Query Concurrency (Default for Microservices & APIs)**:
    * Each query executes single-threaded (`max_dop = 1`) in its own isolated 256-byte register frame and caller-owned 2-buffer workspace (`scratch_ws`, `result_buf`) over the shared `mmap` snapshot.
    * Because `max_dop == 1` is checked once outside the inner opcode loop, the VM executes non-atomic bitset writes (`w_dst |= mask`), avoiding hardware `LOCK` prefix overhead while allowing thousands of concurrent gRPC/HTTP requests to scale linearly across all CPU cores.
2. **Intra-Instruction Parallelism (For Massive Batch Analytics & GNNs)**:
    * For analytical workloads over multi-billion-edge graphs (PageRank, Connected Components, full-graph BFS), configuring `OP_SET_MAX_DOP` (`0x14`) or the `IMPULSE_MAX_DOP` environment variable parallelizes individual `impOps` kernels across cores using OpenMP (`#pragma omp parallel for`) in C++20 and parallel vector partitions in Java 25.

---

## Next Steps

* **[Mathematical, Categorical & GraphBLAS Foundations](../academic.md)**: Formal semiring algebra, Grothendieck fibrations, $1:1 / 1:N / N:1$ multiplicity proofs, and the CSR/CSC/COO analytical cost model.
* **[Research Literature & Design Lineage](../academic/literature-and-influences.md)**: Peer-reviewed papers behind register VMs, partial-evaluation JITs, direction-optimizing BFS, Afforest, and DiskANN/Vamana.
* **[ImpulseVM & `impOps` ISA Specification](../reference/spec/vm-specification.md)**: Normative v0.11 bytecode instruction set reference (80 active opcodes `0x00`–`0x6F` + `0xFF`, 493 active subops / 494 total).
