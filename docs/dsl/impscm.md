# ImpScheme v0.11 Specification (`.impscm`)

!!! note "Internal Compiler IR — Prefer Higher-Level APIs for Application Queries"
    **ImpScheme (`.impscm`) is primarily an internal compiler implementation detail**—the homoiconic, storage-agnostic, ISA-agnostic SSA S-Expression Intermediate Representation (IR) that sits between Impulse's user-facing frontends and the `impOps` v0.11 bytecode emitter.

    While writing `.impscm` directly is supported (and useful for compiler pass debugging, custom macro authoring, or low-level benchmarking), **application developers will almost always be better served by higher-level options**:

    * **[Fluent Traversal API](../query-api/fluent-api.md)** (`snap.domain("User").fromKey(...).out(...)`)
    * **[openCypher Prepared Statements](opencypher.md)** (`ctx.impCypher("MATCH ... WHERE ... RETURN ...", params)`)
    * **[Google CEL Filters & Projections](cel.md)** (`node.age >= 21 && edge.amount > 1000.0`)
    * **[ImpK](impk.md)** or **[ImpLog](implog.md)** domain-specific languages

    All of those higher-level interfaces lower into `ImpScheme` v0.11 IR under the hood.

> **Architectural Role**: **Universal Compiler IR & Low-Level Macro Extension Target**
>
> **ImpScheme v0.11** (`.impscm`) serves as the common statically-typed SSA compiler bus where logical optimization passes (constant folding, filter pushdown, morsel fusion, direction/layout selection, and 3-bank register allocation) run before emitting `ImpulseVM` v0.11 bytecode.

---

## 1. Normative v0.11 Design Invariants

1. **Zero Physical Storage Leakage**: `ImpScheme` expresses **logical** graph operations only (`(walk :fwd "FOLLOWS" f)`, `(collect :frontier-ids "out" f)`). Physical layouts (`CSR`, `CSC`, `COO`), push/pull direction switching, and 3-tier frontier promotions are strictly backend/VM decisions.
2. **Zero VM/ISA Leakage**: `ImpScheme` never exposes register bank indices (`R0`, `F1`, `V2`, `M0`), opcode numbers, `subop` selectors, or `flags:4` modifiers. Values are bound lexically via immutable SSA `let` bindings; host inputs use symbolic `$param_name` references.
3. **Strict Per-Domain Static Typing**: Every `(frontier "Dom")`, `(lane-frontier "Dom")`, and `(vec "Dom" T)` carries a static domain validated against the snapshot catalog before codegen.
4. **Kleene Three-Valued Logic (3VL) & Canonical `NaN`**: All scalar, vector, and predicate forms obey Kleene 3VL (`#t`, `#f`, `null`), with IEEE-754 `NaN` canonicalized to `null`.
5. **Deterministic Equivalence**: Every well-typed `.impscm` program yields one deterministic result independent of optimization level (`-O3` vs `-O0`), engine (`C++` vs `Java` vs `OCaml`), physical layout (`CSR` vs `CSC` vs `COO`), and `max_dop`.

---

## 2. Syntax, Types & Core SSA Forms

### Static Type Universe

| Type Syntax | Category | VM Bank Mapping |
| :--- | :--- | :--- |
| `i64`, `u64`, `i32`, `u32`, `f64`, `f32`, `bool`, `str`, `(decimal P S)` | **Scalar** | `R` bank (`R0..R15`) |
| `(id "Dom")` | **Domain Node ID** | `R` bank (`u64`) |
| `(frontier "Dom")` | **1-Bit Adaptive Frontier** | `F` bank (`F0..F15`, $W=1$) |
| `(lane-frontier "Dom")` | **Multi-Lane Bit-Sliced Frontier** | `F` bank (`F0..F15`, $W \in \{8..64\}$) |
| `(lane-state "Dom" T W)` | **Multi-Lane State Slab** | `V` bank (`V0..V15`, $\le 64$ B/node) |
| `(vec "Dom" T)` | **Domain-Aligned Vector** | `V` bank (`V0..V15`) |
| `(list T)` | **Compact / Ordered Vector** | `V` bank (`V0..V15`) |

### Core SSA Grammar

```scheme
;; Top-level query with typed host parameters, immutable SSA let bindings, and terminal collect
(query
  (param $uid (id "User"))
  (let ([f0 (seed "User" $uid)]
        [f1 (walk :fwd "FOLLOWS" f0)])
    (collect :frontier-ids "friends" f1)))
```

*(Mutable `set!` is not part of `ImpScheme` v0.11; iteration state is carried explicitly via `fixpoint` and `repeat` loop variables.)*

---

## 3. Logical Operators & `impOps` v0.11 Lowering Map

| ImpScheme v0.11 Form | Logical Semantics | Target `impOps` v0.11 Opcode |
| :--- | :--- | :--- |
| `(seed "Dom" $id)` | Anchor 1-bit frontier in domain `"Dom"` | `OP_FSEED` (`0x20`) |
| `(walk :fwd\|:rev\|:both "REL" f ...)` | Layout-agnostic 1-hop or transitive walk | `OP_WALK` (`0x30`), `OP_WALK_FILTERED` (`0x31`), or `OP_WALK_MORSEL` (`0x35`) |
| `(spmv :plus-times "REL" v ...)` | Semiring sparse matrix-vector multiply | `OP_SPMV` (`0x34`) |
| `(set-union a b)` / `(set-intersect a b)` / `(set-diff a b)` | Domain-checked frontier set algebra | `OP_SET_OP` (`0x22`) |
| `(node-filter f pred)` | Vectorized Kleene 3VL attribute filter | `OP_NODE_FILTER` (`0x44`) / `OP_FILTER_MORSEL` (`0x36`) |
| `(collect :frontier-ids\|:frontier-bitset\|:vec\|:scalar "name" x)` | Materialize terminal query output into caller `result_buf` | `OP_COLLECT` (`0x57`) |
| `(lane-init-seeds "Dom" seeds)` | Initialize multi-lane bit-sliced frontier | `OP_LANE_INIT_SEEDS` (`0x60`) |
| `(lane-init-groups "Dom" pairs)` | Initialize grouped multi-lane frontier | `OP_LANE_INIT_GROUPS` (`0x61`) |
| `(lane-walk :fwd\|:rev "REL" lf ...)` | Single-pass bit-sliced multi-lane walk (1-hop or fixpoint) | `OP_LANE_WALK` (`0x63`) |
| `(lane-bitwise :and\|:or\|:and-not a b)` | Bit-sliced lane algebra & deny pruning | `OP_LANE_BITWISE` (`0x64`) |
| `(lane-filter-quorum lf min-k req-mask)` | Quorum filter into 1-bit frontier | `OP_LANE_FILTER_QUORUM` (`0x65`) |
| `(lane-reduce-and lf)` / `(lane-reduce-attr lf attr op)` | Global connectivity & per-lane attribute reductions | `OP_LANE_REDUCE_AND` (`0x66`) / `OP_LANE_REDUCE_ATTR` (`0x67`) |
| `(ann-search "Dom" idx q top-k ...)` | Vamana ANN quantized beam search | `OP_VECTOR_ANN_SEARCH` (`0x69`) |
| `(vector-rerank f attr q :cosine\|:l2\|:dot)` | Exact SIMD `Float32` reranking | `OP_VECTOR_RERANK` (`0x6A`) |
| `(lane-state-walk "REL" ls ...)` | Multi-lane numeric state propagation | `OP_LANE_STATE_WALK` (`0x6C`) |

---

## 4. Code Example: ReBAC Fixpoint Reachability in `ImpScheme` v0.11

```scheme
;; Transitive group reachability with explicit SSA bindings and terminal count
(query
  (param $user (id "User"))
  (let ([seed_u (seed "User" $user)]
        [groups (walk :fwd "MEMBER_OF" seed_u)]
        [all_groups (walk :fwd "GROUP_PARENT" groups :transitive*)]
        [docs (walk :fwd "CAN_VIEW" all_groups)])
    (collect :frontier-ids "permitted_docs" docs)))
```

For full normative grammar and validation rules, see the `ImpScheme` specification in `impulse-graph-spec` and [Compiler Pipeline & ImpulseVM](../concepts/compiler-architecture.md).
