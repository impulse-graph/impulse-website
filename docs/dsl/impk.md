# ImpK Specification (`.impk`)

> **Architectural Role**: **Primary User Frontend DSL (GraphBLAS, Graph Kernels & Vector Math)**
>
> **ImpK** (`.impk`) is the high-level array, vector, and graph-kernel domain-specific language for the **Impulse Graph Engine**. It lowers directly to [`ImpScheme` v0.11 SSA IR](impscm.md) and compiles to `ImpulseVM` bytecode (`impOps`) in both C++ (`impulse_compile_impk`) and Java (`ImpKCompiler`).

---

## 1. Syntax & Core Primitives

ImpK programs consist of optional parameter declarations (`param`), sequential SSA assignments, structured loops (`repeat` / `fixpoint`), and an optional explicit output directive (`collect`).

### Declarations, Loops & Output

| ImpK Statement | Semantics | Lowered `ImpScheme` v0.11 |
| :--- | :--- | :--- |
| `param $x : f64` | Typed parameter (`f64`, `i64`, `u64`, `bool`, `id("Dom")`, `frontier("Dom")`, `lane_frontier("Dom")`, `vec(f64, "Dom")`) | `(param $x ...)` |
| `v0 = vec_fill("Dom", f64, 1.0)` | Dense constant vector initialization | `(vec-fill "Dom" f64 1.0)` |
| `y = spmv(REL, x, dir=fwd, semiring=plus_times)` | Semiring SpMV (`dir`, `semiring`, `edge_attr`/`weight`, `mask`, `accum`, `dag`) | `(spmv :fwd :plus-times "REL" ...)` |
| `r = repeat(N, v, init, body)` | Bounded fixed-iteration loop with arena compaction | `(repeat N (v init) body)` |
| `r = fixpoint(v, init, body, max_iters=100, eps=1e-6)` | Convergence loop (`OP_STABLE_CHECK` L1 / frontier equality) | `(fixpoint (v init) :max-iters 100 :eps 1e-6 body)` |
| `collect r :vec` | Explicit output materialization (`:vec`, `:frontier-bitset`, `:frontier-ids`, `:scalar`) | `(collect :vec "r" r)` |

### Built-In Graph Kernels (`OP_GRAPH_KERNEL` `0x3B`, subops `0..15`)

| ImpK Statement | Subop | Output Kind |
| :--- | :--- | :--- |
| `c = cc(REL)` / `afforest(REL)` | `0` (`:cc`) | Vector (`i64`) |
| `k = kcore(REL)` | `1` (`:kcore`) | Vector (`i64`) |
| `f = kcore_frontier(REL, k)` | `2` (`:kcore-frontier`) | Frontier |
| `t = triangles(REL)` | `3` (`:triangles`) | Scalar (`i64`) |
| `tv = triangles_vec(REL)` | `4` (`:triangles-vec`) | Vector (`i64`) |
| `d = bfs_levels(REL, seed [, max_depth])` | `5` (`:bfs-levels`) | Vector (`i64`) |
| `p = bfs_parent(REL, seed [, max_depth])` | `6` (`:bfs-parent`) | Vector (`i64`) |
| `d = sssp_delta(REL, seed [, "weight"])` | `7` (`:sssp-delta`) | Vector (`f64`) |
| `pr = pagerank_pull(REL, damping, iters)` | `8` (`:pagerank-pull`) | Vector (`f64`) |
| `s = scc(REL)` | `9` (`:scc`) | Vector (`i64`) |
| `o = topo_sort(REL)` | `10` (`:topo-sort`) | Vector (`i64`) |
| `c = lpa(REL, iters)` | `11` (`:lpa`) | Vector (`i64`) |
| `w = msf_boruvka(REL [, "weight"])` | `12` (`:msf-boruvka`) | Scalar (`f64`) |
| `p = ppr_acl(REL, seed, alpha, eps_exp)` | `13` (`:ppr-acl`) | Vector (`f64`) |
| `cn = common_neighbors(REL, src_id)` | `14` (`:link-pred-cn`) | Vector (`i64`) |
| `j = jaccard(REL, src_id)` | `15` (`:link-pred-jaccard`) | Vector (`f64`) |

Additional vector primitives include `degree(REL)`, `topk(v, K)`, `load("Dom", "attr")` (including `DECIMAL(P, S)`), `sum(v)` / `min(v)` / `max(v)`, and element-wise vector arithmetic.

---

## 2. Cross-DSL Composition (`implog` & `impscm`)

ImpK programs can splice declarative [`ImpLog`](implog.md) frontiers or raw [`ImpScheme`](impscm.md) S-expressions directly into a single compiled VM bytecode program:

```impk
// Derive a seed frontier via ImpLog, then run BFS levels over it
s = implog(".seed(0)\nstart(X, Y) :- NEXT(X, Y).")
d = bfs_levels(NEXT, s)
collect d :vec
```

---

## 3. Multi-Lane Bit-Sliced SpMM & Vector Operations

ImpK provides first-class operations for 64-lane bit-sliced contingency screening (`0x60`–`0x67`) and hybrid vector search (`0x69`–`0x6A`):

```impk
F0 = lane_seeds([0, 1])
F1 = lane_edge_mask(A, [12, 45])
F2 = lane_spmm(A, F0, true)
F3 = lane_spmm_csc(A, F2, false)
B  = lane_quorum(F3, 2)

cands  = ann_search([0.15, -0.42, 0.88], 10, 0, false)
scores = rerank_dot(cands, [0.15, -0.42, 0.88], 0, cosine)
```

---

## 4. Custom Iterative Algorithm Example

```impk
// Fixed-point SpMV propagation on relation NEXT
r0 = vec_fill("Node", f64, 1.0)
r  = fixpoint(v, r0, spmv(NEXT, v, dir=fwd, semiring=plus_times), max_iters=20, eps=1e-9)
collect r :vec
```

---

## 5. Executing `.impk` Programs from Host SDKs

In-process compilation and execution of `.impk` scripts is supported directly through the C-ABI (`impulse_compile_impk`), C++20 `impulse::impk::ImpKCompiler`, and Java `ImpKCompiler` / `GraphContext.impK`:

=== "Java (`GraphContext.impK`)"
    ```java
    try (GraphContext ctx = GraphContext.open(Path.of("graph.imps"))) {
        QueryResult pr = ctx.impK("""
            pr = pagerank_pull(EDGE, 0.85, 20)
            top10 = topk(pr, 10)
            collect top10 :vec
            """);
    }
    ```

=== "C / C++20 (`impulse_vm.h`)"
    ```c
    #include "impulse_vm.h"

    uint8_t* impb = NULL;
    size_t impb_len = 0;
    char err[256] = {0};
    impulse_compile_impk("t = triangles(EDGE)", snap, /*opt_flags=*/ 1,
                         &impb, &impb_len, err, sizeof(err));

    impulse_vm_memory_plan_t plan = {0};
    impulse_vm_plan_memory(impb, impb_len, snap, /*max_dop=*/ 1, &plan);
    // Initialize caller-owned scratch/result buffers and call impulse_vm_execute(...)
    impulse_vm_free_bytes(impb);
    ```
