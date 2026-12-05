# Polyglot Validation & Testing

This page covers how Impulse Graph verifies correctness across its specification, VM engines, compilers, and language bindings (`impulse-graph-spec`, `impulse-graph-core`, `impulse-graph-java`, `impulse-ocaml`, and `impulse-verification`).

For workspace setup and building individual repositories, see the [Contributing Guide](index.md). For design rationale, see [Why Impulse Graph?](../concepts/why-impulse.md).

---

## 1. Verification Layers

| Layer | Location | What It Tests |
| :--- | :--- | :--- |
| **Binary Snapshot Vectors** | `impulse-graph-spec/test-vectors/tc01`–`tc38` | Positive layout, alignment, CSR/CSC/COO, key catalog, and attribute vectors; negative SHA-256 corruption, bad flag, out-of-bounds offset, and truncation traps. |
| **VM Assembly Suite** | `impulse-graph-spec/test-vectors/vm-impas/` | Self-contained `.impas` v0.11 scripts across Pillars 1–5 and geometry profiles `P0..P3`. `run_vm_asm_suite.py --check-coverage` enforces 100% coverage of all **80 active opcodes** + `0xFF` and all **493 active subops** (`494` total). |
| **Four-Way VM Parity** | `impulse-verification/tools/four_way_validation.py` | Runs every `.impas` vector across C++ (`-O3`), C++ (`-O0`), Java 25, and OCaml (`impulse-ocaml`), requiring identical 3-bank register state (`R/F/V`), PC, flags (`ZF`/`ST`/`NF`), status codes, and **Dual `ICTX` v2** (logical + physical) `XXH3-64` (64-bit) digests. |
| **Contract, Metamorphic & Mutation Fuzzing** | `fuzz_vm_contracts.py`, `metamorphic_vm_test.py` & `mutate_corpus_fuzzer.py` | Validates `2,000` metamorphic checks across 18 algebraic/structural laws × 4 engines, `20,000` random contract-guided fixtures, and `500,000` corpus-mutation iterations with `0` divergences. |
| **Cross-Compiler Parity** | `impulse-verification/tools/cross_compiler_parity.py` | Verifies consistent lowering and execution across frontends (ImpK, ImpLog, openCypher, ImpScheme v0.11). |
| **Engine vs. FFI Boundaries** | `impulse-graph-core` / `impulse-graph-java` | Engine kernels run the full ISA suite; FFI bindings (Python, Go, Node.js, .NET) run focused boundary tests covering `impulse_vm.h` C-ABI signatures, struct layout, 2-buffer workspace lifecycle, and error propagation. |

### Test-First ISA Rule
New `impOps` opcodes or ISA behavior changes must add positive and negative `.impas` test vectors in `impulse-graph-spec/test-vectors/vm-impas/` alongside the spec change. Each `.impas` file embeds its assertions in comment headers:

```impas
; {EXPECT: STATUS = IMPULSE_VM_OK}
; {EXPECT: R0 = 42}
; {EXPECT: R1 = 100}
; {EXPECT: FLAG = !ZF}

.code
  OP_LOAD_CONST.i64.ext R0, 42
  OP_LOAD_CONST.i64.ext R1, 100
  OP_MOV.r              R7, R0
  OP_HALT
```

For the Dual `ICTX` v2 hash wire format and `isa_v0_11.yaml` opcode definitions, see [VM Specification §4–§5](../reference/spec/vm-specification.md) and [C-ABI Reference](../reference/c-abi.md).

---

## 2. Engine Logic vs. FFI Binding Scope

| Concern | Targets | Scope |
| :--- | :--- | :--- |
| **Engine Logic** | `impulse-cpp`, `impulse-rust`, `impulse-graph-java`, `impulse-ocaml` | Opcode execution, bitsets, SIMD kernels, memory mapping, and compiler passes. |
| **FFI Boundaries** | `impulse-python`, `impulse-go`, `impulse-node`, `impulse-dotnet` | C-ABI signatures, struct padding, string/array marshaling, pointer lifecycle, and exception mapping. |

Running all 682 VM vectors through every FFI wrapper on every PR adds build time without finding engine bugs already caught by the native kernel and four-way suites. PRs run focused FFI contract suites, while release validation exercises the full matrix.

---

## 3. CI Gates

* **`impulse-graph-core` PR CI**: C++20 build & `ctest` matrix (Linux, macOS, Windows), Rust crate (`rustfmt`, `clippy`, `cargo test`), CLI matrix, Multi-Language FFI bindings (Python, Go, Node.js), ASan/UBSan, TSan, and libFuzzer smoke tests.
* **`impulse-graph-java` PR CI**: Dual-target JDK 21 LTS and JDK 22+/25 LTS builds, `spotless:check`, unit/integration suites, and Jazzer fuzzing.
* **Release Pipelines**: Artifact builds, signing, and provenance attestations are documented in [Packages & Distribution](../reference/packages.md).

---

## 4. Running Verification Suites Locally

First build the C++ kernels (`build_on` and `build_off`) and Java classes as described in the [Contributing Guide](index.md), then run:

```bash
# 1. Spec VM assembly suite & 100% opcode/subop coverage check across P0..P3
cd impulse-graph-spec
python3 tools/run_vm_asm_suite.py --check-coverage --profiles P0,P1,P2,P3

# 2. Four-way VM parity (C++ -O3, C++ -O0, Java 25, OCaml)
cd ../impulse-verification
python3 tools/four_way_validation.py

# 3. Contract-guided differential fuzzer
python3 tools/fuzz_vm_contracts.py --iterations 1000

# 4. Cross-compiler parity (ImpK / ImpLog / openCypher)
python3 tools/cross_compiler_parity.py
```
