# Project Status, Announcements & Roadmap

This page tracks the current development status, subsystem readiness, announcements, and the path to the **`v1.0`** release across the **Impulse Graph Engine** ecosystem. For version-by-version changelogs, see **[Release Notes](release-notes.md)**.

---

## Latest Announcements

!!! success "November 2026 — Impulse Graph `v0.11.0` ISA Refactor & `.imps` v0.11 COO Cutover"
    Completed the **`v0.11.0`** ISA refactor across `impulse-graph-spec`, `impulse-graph-core`, `impulse-graph-java`, `impulse-ocaml`, and `impulse-verification`:

    * **Compact 80-Opcode `impOps` v0.11 ISA (493 Active Subops / 494 Total)**: Replaced the retired v0.10 64-register / 166-opcode ISA with a 256-byte 4-cache-line hot frame (`R0..R15`, `F0..F15`, `V0..V15`), little-endian 64-bit nibble-encoded words (`.impb` `0x000B`), lexical morsels (`0x35`–`0x38`), and a deterministic 2-buffer caller-owned lifecycle (`impulse_vm_plan_memory`, `impulse_workspace_init`, `impulse_vm_execute`).
    * **`.imps` Binary Snapshot Format `v0.11.0` (`0x000B`)**: Extended relation descriptors to 192 bytes with dedicated 128B-aligned COO arrays (`coo_src`, `coo_tgt`, `coo_edge_id`, `coo_order`) and per-domain `DenseIdWidth` while retaining backward-compatible readers for `v0.9`/`v0.10`.
    * **4-Way Parity & Differential Fuzzing Gate**: `80/80` active opcodes + `0xFF`, `493/493` active subops (`494` total) across geometry profiles `P0..P3`, `2,000/2,000` metamorphic checks, and `500,000` corpus-mutation + `20,000` random 4-way fuzz iterations (`0` divergences, Dual `ICTX` v2). See **[Release Notes](release-notes.md#v0110-unified-impops-v011-isa-imps-v011-coo-layout-2-buffer-zero-allocation-lifecycle)**.

!!! info "November 2026 — Impulse Graph `v0.10.1` Registry Patch Live"
    `v0.10.1` is now live across **Maven Central (`org.impulsegraph:*:0.10.1`)**, **PyPI (`pip install impulse-graph==0.10.1`)**, **crates.io (`cargo add impulse-graph@0.10.1`)**, and **GitHub Releases (`v0.10.1`)** with **zero breaking changes** (100% compatible with `.imps` `v0.10.0` snapshots and `impOps` bytecode):

    * **Four-Way `ImpulseVM` Parity (`553` `.impas` Vectors)**: Hardened 38 opcodes for register aliasing, canonical operand ordering, logical vector lengths, `OP_CSR_DEGREE` node-vector inputs, and `ICTX` v1 state-hash parity across C++ (`-O3`/`-O0`), Java 25, and OCaml.
    * **Java & C-ABI Memory/Lifetime Fixes**: Eliminated Java `GLOBAL_POOL_ARENA` / `COMPILER_ARENA` and C-ABI `impulse_exec()` leaks, made repeated `impulse_stmt_execute()` calls strictly zero-allocation, and wrapped all `extern "C"` entrypoints with C++ exception barriers.
    * **Polyglot FFI & Index Hardening**: Added refcounted `SnapshotLease` lifetime pinning and GIL release (`py::gil_scoped_release`) in Python, concurrency/GC guards in Go and .NET, `NaN`-safe permutation sorting, checked Rust footer bounds, and Kotlin `2.1.10` patch ABI alignment. See **[Release Notes](release-notes.md#v0101-fast-follow-patch-vm-parity-arenac-abi-lifetimes-ffi-safety)**.

!!! tip "November 2026 — Impulse Graph `v0.10.0` & Public Registry Launch"
    Tagged `v0.10.0` across `impulse-graph-spec`, `impulse-graph-core`, `impulse-graph-java`, `impulse-ocaml`, and `impulse-verification`, with official packages published to Maven Central, PyPI, and crates.io:

    * **Binary Snapshot Format `v0.10.0` (`0x000A`)**: Inline node domain attributes, virtual/flat/COO relation layouts, nullable attribute bitmaps, `INT8`/`INT16` primary keys, and Section 2.6 `IMP_INDEX_VAMANA_ANN = 0x08`.
    * **Multi-Lane Bit-Sliced Frontiers (`TYPE_LANE_FRONTIER = 0x10`, `0xC0`..`0xC9`) & Embedded Vamana ANN (`0xCA`..`0xCB`)**: 8/16/32/64-bit bit-sliced multi-lane execution, counterfactual edge trip masks, delta-frontier fixpoint tracking, `BQ1`/`SQ8`/`FP16` quantized routing, and exact SIMD reranking across C++, Java, Rust, and OCaml.
    * **Kleene 3VL, 54-Function CEL & Compiler Parity**: Full Kleene 3-valued logic, `VmCelEvaluator` / `kleisli_json_runner`, NaN/signed-zero/nullability parity, and `ImpK` / `ImpLog` / `CypherCompiler` lowering for multi-lane and vector ANN queries.
    * **Unified `impulse-cli`, Security & Compatibility**: Consolidated `impulse-cli` inside `impulse-graph-core`, eliminated `thrift` (`CVE-2026-43868`) via Arrow/Parquet `60.1.0`, updated `jackson-*` to `2.18.11`, restored JDK 21 LTS FFM compatibility alongside JDK 22+/25 LTS, and hardened parsers/VM with ASan/UBSan/TSan, libFuzzer, and Jazzer.

!!! info "October 2026 — Unified Documentation Portal & API References"
    * **Documentation Website (`www.impulsegraph.org`)**: Overhauled the documentation portal (currently **85% complete**), integrating [Data-Oriented Design](concepts/data-oriented-design.md) guides, [Aggregated Java Javadocs](/javadoc/index.html), and the [C-ABI Kernel & VM Reference](reference/c-abi.md).
    * **Pure Read-Only Engine Architecture Finalized**: Core execution kernels (`impulse-graph-java` and `impulse-graph-core`) focus 100% on read-only, lock-free vector traversals over immutable `.imps` binary snapshots.
    * **Java `MethodHandle` Combinator JIT & Lua-Inspired VM**: Completed `ImpulseMethodHandleCompiler` and `ShaderCompiler` pipeline fusion in the Pure Java engine alongside four-way polyglot VM parity.

---

## Subsystem Readiness Matrix

| Subsystem / Repository | Status | Readiness | Notes |
| :--- | :--- | :--- | :--- |
| **[Binary Snapshot Format (`.imps`)](reference/spec/format-specification.md)** | Frozen (`v0.11.0`) | [=100% "100%"] | Format `v0.11.0` (`0x000B`, 192B COO relation entries, `tc01`–`tc38`, Section 2.6 `IMP_INDEX_VAMANA_ANN` `0x08`, backward-compatible with `v0.9`/`v0.10`) |
| **[Four-Way Polyglot VM Parity](contributing/polyglot-validation.md)** | Passing | [=100% "100%"] | Bitwise consensus across C++ (`-O3`/`-O0`), Java 25, and OCaml (`80/80` active opcodes + `0xFF`, `493/493` active subops / `494` total via Dual `ICTX` v2) |
| **[Pure Java Engine (`impulse-graph-java`)](reference/java-api.md)** | `v0.11.0` ISA / `0.10.1` Live | [=95% "95%"] | Dual-target JDK 21 LTS & JDK 22+/25 LTS, FFM off-heap engine, `ImpulseWorkspace` / `ImpulseMemoryPlanner`, `MethodHandle` JIT, Multi-Lane & Vamana ANN |
| **[Native C++20 / C-ABI Engine (`impulse-graph-core`)](reference/c-abi.md)** | `v0.11.0` ISA / `0.10.1` Live | [=95% "95%"] | C++20 & C-ABI kernel (`libimpulse_graph`, `impulse_vm.h`), Highway SIMD, OpenMP, 256B hot frame, morsels & Pillar 5 (`0x60`–`0x6F`) |
| **[Multi-Frontend Compiler (`ImpScheme` / `openCypher` / `CEL`)](concepts/compiler-architecture.md)** | `v0.11.0` ISA | [=90% "90%"] | Storage-agnostic `ImpScheme` v0.11 SSA IR, two-stage optimizer, morsel fusion & SQLite-style prepared statements |
| **[Documentation Portal (`impulse-website`)](index.md)** | Active | [=85% "85%"] | Core guides, v0.11 specifications, Javadocs & C-ABI references live; remaining tutorials in progress |
| **[Developer CLI Suite (`impulse-cli`)](reference/cli.md)** | `v0.11.0` ISA / `0.10.1` Live | [=90% "90%"] | Consolidated in `impulse-graph-core/impulse-cli`: `build`, `inspect`, `validate`, `compile`, `assemble`, `disassemble` (`.impb`), `run`, `index`, `sample`, `transmute`, `attach-embeddings`, `bench-vector`, `opt` |
| **[Polyglot Language SDKs](software-modules.md)** | Beta | [=85% "85%"] | Python (`pybind11` / NumPy / PyTorch), Rust (`impulse-rust`), Go (`CGo`), .NET/C# (`P/Invoke`), Node.js (`N-API`) migrated to `impulse_vm.h` |

---

## Target Package Registry Distribution Status

!!! note "Registry & Pre-v1.0 Distribution"
    **Maven Central**, **PyPI**, and **crates.io** are live at `0.10.1`. Pre-built CLI/SDK binaries (`.deb`, `.rpm`, `.pkg`, `.msi`, `.tar.gz`) are available on GitHub Releases (`v0.10.1`), while **NuGet** and **npm** registry publishing is staged for `v1.0`.

| Package Manager / Registry | Target Ecosystem | Package Coordinates / Artifacts | Status | Readiness | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **[Maven Central](reference/packages.md)** | Java 25 / Kotlin / Scala 3 / Clojure | `org.impulsegraph:impulse-api`, `impulse-storage`, `impulse-vm`, `impulse-compiler`, `impulse-builder`, `impulse-spec`, `impulse-kotlin`, `impulse-scala_3`, `impulse-clojure` | Live (`0.10.1`) | [=100% "100%"] | Signed & published on Maven Central with `-sources.jar` and `-javadoc.jar` |
| **[PyPI](reference/python-api.md)** | Python (`>= 3.9`) | `impulse-graph` (`manylinux`, `macosx_11_0_arm64`, `win_amd64` wheels & `sdist`) | Live (`0.10.1`) | [=100% "100%"] | Static C++20 `pybind11` wheels with zero-copy NumPy, SciPy CSR, and PyTorch `mmap` tensor views |
| **[Crates.io](reference/rust-api.md)** | Rust (`2021` Edition) | `impulse-graph` | Live (`0.10.1`) | [=100% "100%"] | Self-contained Rust crate (`cargo add impulse-graph@0.10.1`) with bundled C++20/Highway sources |
| **[NuGet.org](reference/polyglot-sdks.md)** | .NET 8+ / C# / F# | `ImpulseGraph`, `ImpulseGraph.Native`, `ImpulseGraph.FSharp` | Beta | [=80% "80%"] | Managed P/Invoke SDK + cross-platform native runtime packs (staged for `v1.0`) |
| **[npm](reference/polyglot-sdks.md)** | Node.js / TypeScript / Bun | `impulse-graph` | Beta | [=80% "80%"] | N-API native addon + TypeScript `.d.ts` definitions (staged for `v1.0`) |
| **[Go Modules](reference/polyglot-sdks.md)** | Go (`1.22+` CGo) | `github.com/impulse-graph/impulse-graph/go` | Beta | [=80% "80%"] | CGo bindings linked against `libimpulse_graph_static.a` |
| **[Vcpkg / Conan / Homebrew](reference/c-abi.md)** | C / C++20 & macOS/Linux CLI | `impulse-graph` (`libimpulse_graph_static.a`, `.dylib`, `.so`, `.dll`, `.deb`, `.rpm`, `.pkg`, `.msi`) | In Progress | [=75% "75%"] | CMake install targets & static packaging ready; registry port manifests staged for `v1.0` |
| **[GHCR / Docker](reference/packages.md)** | Containers / Kubernetes | `ghcr.io/impulse-graph/impulse-tools`, `impulse-platform-server` | In Progress | [=75% "75%"] | Static `musl-libc` Alpine/scratch CLI & platform server images |

---

## Goals Before `v1.0` Release

- [x] Finalize `.imps` Binary Snapshot Format (`v0.11.0`, `0x000B` COO layout)
- [x] Achieve four-way VM parity across C++, Java 25, and OCaml ([Polyglot Validation](contributing/polyglot-validation.md))
- [x] Complete `v0.11.0` ISA refactor (80 active opcodes + `0xFF` / 493 active subops, 256B 3-bank hot frame, 2-buffer lifecycle, morsels, Dual `ICTX` v2) and Java 25 `MethodHandle` JIT compilation
- [x] Focus core kernels on lock-free, read-only `.imps` traversal
- [x] Launch documentation site (`www.impulsegraph.org`) with Javadocs and C-ABI references
- [x] Publish packages to Maven Central, PyPI, and crates.io (`0.10.0` / `0.10.1`; `0.11.0` release staged)
- [ ] Complete remaining documentation (cookbooks, operational runbooks, and showcase deep dives)
- [ ] Publish NuGet and npm packages and finalize `v1.0` release pipelines
- [ ] Publish complete reproducible empirical benchmark suite (`impulse-benchmarks`) across hardware targets

---

## Post-`v1.0` Roadmap

### 1. Multi-Snapshot Federated Traversals (C-ABI & Cross-Snapshot VM Opcodes)
* Note: Composite multi-file `manifest.yaml` loading into a unified `GraphSnapshot` is supported today in the Pure Java 25 engine via `BinarySnapshotLoader.loadFromManifest(manifestPath, arena)`.
* Post-`v1.0` extends this to cross-snapshot relation namespacing (`SnapshotA::RelationName`) in C-ABI and `ImpulseVM` bytecode, allowing a single VM pipeline to traverse across independently versioned `.imps` files via zero-copy dense ID translation vectors (`OP_REMAP_ID_SPACE`).

### 2. GPU & Accelerator Offload (`cuFile` GPUDirect Storage)
* Direct DMA transfers of 128-byte-aligned `.imps` CSR and SoA sections into NVIDIA GPU HBM via `cuFile` (GPUDirect Storage), bypassing host CPU page cache for multi-terabyte graph analytics and GNN neighborhood sampling.

### 3. Cost-Based Optimizer (CBO) & Adaptive Runtime Execution
* Expanded histogram and characteristic-set cardinality estimation in Section 2 catalog headers for multi-join `openCypher` and `ImpLog` Datalog rule ordering.
