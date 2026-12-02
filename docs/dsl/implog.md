# ImpLog Specification (`.implog`)

**ImpLog (`.implog`)** is the declarative **Datalog & Logic DSL** for **Impulse Graph Engine**, designed for fine-grained Relationship-Based Access Control (ReBAC / Zanzibar), transitive reachability, security policy verification, and recursive graph analytics.

Unlike traditional query languages that struggle with unbounded recursion or duplicate path explosions, ImpLog evaluates Horn clauses (`Head :- Body`) using **set-theoretic semi-naïve fixed-point iteration** over off-heap bitsets, compiling directly to [`ImpScheme` IR](impscm.md) and `impOps` bytecode.

---

## 1. Syntax & Rule Primitives

ImpLog programs consist of **Relation Declarations (`.decl`)** and **Horn Rules (`Head :- Body.`)**:

```prolog
// 1. Typed Relation Declarations (mapped to .imps domains & relations)
.decl direct_member(user: User, group: Group)
.decl group_parent(child: Group, parent: Group)
.decl doc_owner(doc: Document, user: User)
.decl doc_editor(doc: Document, group: Group)
.decl doc_viewer(doc: Document, group: Group)
.decl account_locked(user: User)

// 2. Recursive Transitive Group Membership (Base + Inductive Step)
member(U, G)      :- direct_member(U, G).
member(U, Parent) :- member(U, Child), group_parent(Child, Parent).

// 3. Permission Derivation & Stratified Negation (!)
can_edit(U, D) :- doc_owner(D, U), !account_locked(U).
can_edit(U, D) :- member(U, G), doc_editor(D, G), !account_locked(U).
can_view(U, D) :- can_edit(U, D).
can_view(U, D) :- member(U, G), doc_viewer(D, G), !account_locked(U).
```

| ImpLog Construct | Syntax | Compiled `ImpulseVM` v0.11 Execution |
| :--- | :--- | :--- |
| **Conjunction (Join)** | `H(X, Z) :- R1(X, Y), R2(Y, Z).` | Sequential layout-agnostic walk (`OP_WALK`, `0x30`). |
| **Disjunction (Union)**| `H(X, Y) :- R1(X, Y) ; R2(X, Y).`| Frontier set union (`OP_SET_OP.union`, `0x22`). |
| **Stratified Negation**| `H(X) :- R(X), !Banned(X).` | Frontier set difference (`OP_SET_OP.diff`, `0x22`). |
| **Bound Query Goal** | `?- can_view("usr_alice", Doc).` | **Magic Sets** rewrite pushing the seed binding to the root walk. |
| **Lattice Aggregation (Roadmap)** | `Dist(X, Y, min(C)) :- ...` | Monoidal in-flight reduction ($\bigoplus$) at target nodes (expressed via Fluent API `.outWithState`). |

---

## 2. Key Compiler Optimizations

1. **Semi-Naïve Fixed-Point Evaluation ($\Delta \mathcal{S}_{t+1} = \tau(\Delta \mathcal{S}_t) \setminus \mathcal{S}_{\text{visited}}$)**:
    * Recursive rules never re-traverse edges from already-visited nodes. Each iteration expands only the newly discovered delta frontier $\Delta \mathcal{S}_t$ and excludes $\mathcal{S}_{\text{visited}}$ via `OP_WALK` `.mask` exclusion or `OP_SET_OP.diff` (`0x22`) until $\Delta \mathcal{S}_{t+1} = \emptyset$.
2. **Magic Sets Goal-Directed Rewriting**:
    * When a query binds a specific entity (e.g., `?- can_view("usr_alice", Doc)`), the compiler rewrites the recursive rules so `ImpulseVM` expands **only the subgraph reachable from `"usr_alice"`** rather than materializing group memberships for every user in the snapshot.
3. **Lattice Datalog ($\text{Datalog}^\mathcal{L}$ — Planned Roadmap)**:
    * Formal semiring aggregations (`min`, `max`, `sum`) inside recursive rule heads are scheduled for `v1.0.0`. Today, monotonic reductions are evaluated with zero heap allocations using the Fluent Traversal API (`.outWithState(...)`) and `OP_SPMV` (`0x34`) / `OP_WALK_MORSEL` + `OP_MORSEL_COMMIT` (`0x35`–`0x37`).

---

## 3. Compiling & Running `.implog` Programs via CLI

```bash
# 1. Compile .implog rules into human-readable ImpAsm (.impas)
impulse compile authz.implog -o authz.impas

# 2. Inspect intermediate ImpScheme S-Expression IR (.impscm)
impulse compile authz.implog --emit-ir

# 3. Assemble into binary impOps bytecode (.impb) and run against a snapshot
impulse assemble -i authz.impas -o authz.impb
impulse run --snapshot production.imps --bytecode authz.impb --input-val 1042
```

---

## 4. Executing `.implog` Rules from Host SDKs

You can compile and execute `.implog` programs directly inside your application using the in-kernel compiler C-ABI (`IMPULSE_LANG_IMPLOG`), the C++20 `DatalogParser`, or by loading pre-assembled `.impb` bytecode in Java and polyglot SDKs:

=== "C / C++20 (`impulse_vm_v11.h`)"
    ```c
    #include "impulse_vm_v11.h"

    // Compile .implog -> .impb, plan static workspace bounds, and execute with caller buffers:
    impulse_vm_memory_plan_t plan = {0};
    impulse_vm_plan_memory(impb_bytes, impb_len, snap, /*max_dop=*/ 1, &plan);

    impulse_vm_workspace_v11_t* ws = NULL;
    impulse_workspace_init(aligned_scratch_buf, plan.guaranteed_scratch_bytes, &ws);

    size_t result_bytes = 0;
    impulse_vm_status_v11_t status = impulse_vm_execute_v11(
        impb_bytes, impb_len, snap, &params,
        ws, aligned_result_buf, plan.max_result_bytes, &result_bytes
    );
    ```

=== "Java 25 / Polyglot (Pre-Compiled `.impb` Bytecode)"
    ```java
    // Pre-compile via CLI:
    //   impulse compile authz.implog -o authz.impas && impulse assemble -i authz.impas -o authz.impb
    byte[] bytecodeBytes = Files.readAllBytes(Path.of("authz.impb"));

    try (Arena arena = Arena.ofConfined()) {
        MemorySegment prog = arena.allocateFrom(ValueLayout.JAVA_BYTE, bytecodeBytes);
        int instructionCount = (int) (bytecodeBytes.length / VmStateLayout.INSTRUCTION_SIZE_BYTES);

        // Compile to fused MethodHandle chain or execute directly in ImpulseVmInterpreter
        MethodHandle mh = ImpulseMethodHandleCompiler.compile(prog, instructionCount);
        ImpulseBitSet permittedDocs = (ImpulseBitSet) mh.invoke(graph, 1042, arena);
    }
    ```

!!! note
    **In-Process Java Execution & Annotations**: In-process compilation of `.implog` rule strings is supported directly in Java via `ImpLogCompiler.compileToExecutable(rules, snap, arena)`. Compile-time Java source annotations (`@ImpLogRule`) are scheduled for the `v1.0.0` release.
