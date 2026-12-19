# Impulse Graph for CS Systems, DB, PL & HPC Researchers

Impulse Graph Engine (Apache 2.0) is an embedded C-ABI binary snapshot format (`.imps`) paired with a 3-bank register bytecode VM (`ImpulseVM`) and dual native **C++20** and **Pure Java 21/25 (FFM + Vector API)** runtimes—verified for 0-ULP bitwise parity against a pure functional **OCaml normative oracle**.

This page indexes the core specifications, formal model, verification infrastructure, and empirical benchmarks directly.

---

## 1. Core Architectural & Research Contributions

1. **Zero-Parse 128-Byte-Aligned Snapshot Format (`.imps` v0.11):**
    * Immutable per-domain dense ID spaces ($0 \dots N_d - 1$, configurable `uint16`/`uint32`/`uint64` widths), 128B-aligned CSR/CSC/COO arrays + SoA attribute columns + embedded Vamana ANN proximity graphs.
    * **Cold open (`twitter-2010`, 6.04 GB, 41.65M V, 1.47B E):** `0.038 ms` (C++20 `mmap`) and `9.748 ms` (Java 25 `-XX:AOTCache` Leyden) vs. `3,326.05 ms` GAPBS `.sg` and `612.31 ms` Arrow IPC.
    * Spec: **[Binary Snapshot Spec (`.imps`)](../reference/spec/format-specification.md)**.

2. **Semiring-Weighted Kleisli Execution & Statically Bounded Memory:**
    * Queries execute in the semiring-weighted set monad $\mathcal{W}_R(X) = X \to R$ rather than the multiset bag monad $\mathcal{M}(X)$, enforcing $|\mathcal{S}| \le N_{\text{dst}}$ at every hop and deterministic 2-buffer `(scratch_buf, result_buf)` memory planning at bind time (zero dynamic heap allocation in the hot loop).
    * Formalization: **[Mathematical, Categorical & GraphBLAS Foundations](../academic.md)** and **[Research Literature & Design Lineage](../academic/literature-and-influences.md)**.

3. **Multi-Lane Bit-Sliced Register VM (`ImpulseVM` & `impOps` v0.11):**
    * 64-bit fixed-width instruction words, 3 register banks (`R0..R15` scalar, `F0..F15` 1-bit/multi-lane frontier, `V0..V15` SIMD vectors), 80 active opcodes, and single-pass 8/16/32/64-lane bit-sliced walks (`0x60`–`0x67`) + lane-state slabs (`0x6B`–`0x6E`).
    * Width-scaling (50K V, 500K E, 2-hop `OP_LANE_WALK`): `0.224 ms` (`L=1`) vs. `0.230 ms` (`L=64`, `3.60 µs/lane`, `138.98 GTEPS` effective lane-throughput).
    * Spec: **[ImpulseVM, `impOps` & `ImpAsm` Spec](../reference/spec/vm-specification.md)** and **[`ImpScheme` Universal IR](../dsl/impscm.md)**.

4. **Pure Java 25 (FFM + Vector API) vs. Native C++20 Parity:**
    * On full-graph 10-thread direction-optimizing BFS over `twitter-2010` (1.47B edges), Native C++20 executes in **`145.00 ms`** (vs. `149.00 ms` stock GAPBS OpenMP) and warmed Pure Java 25 executes in **`240.29 ms` (`1.65x` of C++20)** with zero inner-loop heap allocations. On `v0.11.0` Graph500 2-hop, Java 25 (`107.63 µs`) beats C++20 (`142.96 µs`).
    * Benchmarks: **[Full Benchmarks](../benchmarks.md)** and **[Java HotSpot vs. GraalVM](../benchmarks/java-hotspot-vs-graal.md)**.

5. **Four-Way Polyglot Verification & OCaml Normative Oracle:**
    * Pure functional OCaml reference implementation (`impulse-ocaml`) + contract-guided differential fuzzer verifying 0-ULP bitwise parity (Dual `ICTX` v2 logical + physical state hashes, Kleene 3VL, exact `DECIMAL64`) across C++20, Java 25, Rust, and OCaml with 100% opcode/subop test-vector coverage.
    * Details: **[Polyglot Validation & Fuzzing](../contributing/polyglot-validation.md)**.

---

## 2. Quick Verification Entrypoints

* **C++20 / Rust / Python:** [github.com/impulse-graph/impulse-graph-core](https://github.com/impulse-graph/impulse-graph-core) (`impulse-cpp` has zero 3rd-party runtime deps).
* **Pure Java 21/25:** [github.com/impulse-graph/impulse-graph-java](https://github.com/impulse-graph/impulse-graph-java) or `jbang` [`04_java_zero_gc_quickstart.java`](starter/04_java_zero_gc_quickstart.java).
* **Normative Spec & Test Vectors:** [github.com/impulse-graph/impulse-graph-spec](https://github.com/impulse-graph/impulse-graph-spec).
* **OCaml Oracle & Verification Suite:** [github.com/impulse-graph/impulse-ocaml](https://github.com/impulse-graph/impulse-ocaml) & [github.com/impulse-graph/impulse-verification](https://github.com/impulse-graph/impulse-verification).
* **Reproducible Benchmarks:** [github.com/impulse-graph/impulse-benchmarks](https://github.com/impulse-graph/impulse-benchmarks).

---

## 3. Citation

```bibtex
@software{impulse_graph_engine,
  title   = {Impulse Graph Engine: Zero-Copy Binary Snapshot Format and Register Virtual Machine for Fixed-Topology Graph Analytics},
  author  = {{Impulse Graph Contributors}},
  year    = {2026},
  url     = {https://www.impulsegraph.org},
  license = {Apache-2.0}
}
```
