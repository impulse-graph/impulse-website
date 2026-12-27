# ImpLog Specification (`.implog`)

**ImpLog (`.implog`)** is the declarative **Monadic / Bound-Seed Graph-Datalog DSL** for **Impulse Graph Engine**, designed for Relationship-Based Access Control (ReBAC / Zanzibar), transitive reachability, mutually recursive path policies, and stratified negation.

ImpLog compiles directly to [`ImpScheme` v0.11 SSA IR](impscm.md) and `impOps` bytecode in both C++ (`impulse_compile_implog`) and Java (`ImpLogCompiler`), executing over off-heap frontiers with zero heap allocations.

---

## 1. Supported Datalog Fragment & Honest Boundary

ImpLog v1 implements the **Monadic / Bound-Seed Graph-Datalog** fragment:

- **Supported**:
    - Unary and binary predicates (`p(X)`, `p(X, Y)`) anchored from a bound seed (`.seed(...)`, `?- pred($seed, Y).`, or domain-all).
    - Multi-line Horn clauses (`Head :- Body.`) and `.decl` relation declarations validated against the snapshot catalog.
    - Sequential edge joins (with automatic `:fwd` / `:rev` direction inference from variable binding order), converging intersections (`set-intersect`), disjunction (`set-union`), and node attribute comparisons (`U.active == true`, `D.score >= 10`).
    - Self-recursive transitive closure (lowered to `walk :transitive*`) and **mutually recursive predicate SCCs** (discovered via Tarjan's SCC algorithm and lowered to `(fixpoint-multi ...)`).
    - Rule-scoped stratified negation (`!denied(X)` lowered to `set-diff`, validated for negative-cycle freedom).
- **Explicitly Rejected (`UNSUPPORTED_DATALOG_FRAGMENT`)**:
    - Arbitrary $k$-ary ($k \ge 3$) relational heads, unstratifiable negation cycles, and general non-monadic multi-way relational joins fail at compile time with `UNSUPPORTED_DATALOG_FRAGMENT` rather than silently miscompiling.

---

## 2. Syntax & Examples

### ReBAC Authorization with Transitive Closure & Negation

```prolog
.decl direct_member(U: User, G: Group)
.decl group_parent(G1: Group, G2: Group)
.decl doc_viewer(G: Group, D: Document)

// Direct & transitive group membership
member(U, G)  :- direct_member(U, G).
member(U, G2) :- member(U, G1), group_parent(G1, G2).

// Document viewer derivation
can_view(U, D) :-
    member(U, G),
    doc_viewer(G, D).

// Goal query binding $user parameter
?- can_view($user, D).
```

### Mutually Recursive Predicates (Tarjan SCC -> `fixpoint-multi`)

```prolog
.decl NEXT(X: Node, Y: Node)
.seed(0)

odd(X, Y)  :- NEXT(X, Y).
odd(X, Z)  :- even(X, Y), NEXT(Y, Z).
even(X, Z) :- odd(X, Y), NEXT(Y, Z).

?- even(0, Y).
```

---

## 3. Construct-to-IR Mapping

| ImpLog Construct | Syntax | Lowered `ImpScheme` v0.11 |
| :--- | :--- | :--- |
| **Relation Declaration** | `.decl EDGE(X: Node, Y: Node)` | Schema-validated against `.imps` catalog |
| **Conjunction (Join)** | `H(X, Z) :- R1(X, Y), R2(Y, Z).` | Sequential `(walk :fwd/:rev ...)` |
| **Disjunction (Union)** | Multiple rules for `H` | `(set-union ...)` |
| **Self-Recursion** | `reach(X, Z) :- reach(X, Y), E(Y, Z).` | `(walk :fwd "E" ... :transitive*)` |
| **Mutual Recursion** | SCC `{odd, even}` | `(fixpoint-multi ((odd ...) (even ...)) (step ...) even)` |
| **Stratified Negation** | `H(X, Y) :- R(X, Y), !denied(Y).` | `(set-diff ...)` |
| **Bound Query Goal** | `?- can_view($user, D).` | `(param $user (id "User"))` + `(seed "User" $user)` |

---

## 4. Cross-DSL Composition

ImpLog programs can be embedded inline inside both `ImpScheme` (`(implog "...")`) and `ImpK` (`s = implog("...")`) to feed logical frontiers directly into graph kernels such as `bfs_levels` or `ppr_acl`:

```impk
eligible = implog(".seed(0)\nreach(X, Y) :- NEXT(X, Y).")
levels   = bfs_levels(NEXT, eligible)
collect levels :vec
```

---

## 5. Executing `.implog` Programs from Host SDKs

=== "C / C++20 (`impulse_vm.h`)"
    ```c
    #include "impulse_vm.h"

    uint8_t* impb = NULL;
    size_t impb_len = 0;
    char err[256] = {0};
    impulse_compile_implog(rules, snap, /*opt_flags=*/ 1,
                           &impb, &impb_len, err, sizeof(err));

    impulse_vm_memory_plan_t plan = {0};
    impulse_vm_plan_memory(impb, impb_len, snap, /*max_dop=*/ 1, &plan);
    // Initialize caller-owned scratch/result buffers and call impulse_vm_execute(...)
    impulse_vm_free_bytes(impb);
    ```

=== "Java (`ImpLogCompiler`)"
    ```java
    String ir = ImpLogCompiler.lowerToImpScheme(rules, snapshot);
    ImpScmCompiler.CompileResult compiled = ImpScmCompiler.compile(ir, snapshot);
    ```
