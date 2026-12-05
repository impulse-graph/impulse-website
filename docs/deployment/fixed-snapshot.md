# Archetype 2: Fixed-Snapshot Analytical Process

The **Fixed-Snapshot Analytical Process** archetype is built for heavy offline compute workloads where the graph topology does not change during the execution run. This pattern is widely used in High-Performance Computing (HPC), machine learning pipelines, and complex systems simulations like the **Electrical Power Grid N-2 Contingency Simulation**.

This architecture typically leverages **C++20** or **Rust** to achieve maximum instruction throughput, utilizing compile-time query plans and stack-allocated scratch space.

## The Consistent World Assumption

In a fixed-snapshot environment, the engine memory-maps the base `.imps` file exactly once at startup. Because there is no concurrent writer mutating a delta layer, the engine enjoys a **consistent world assumption**:

- **No Locks**: No read-write locks or concurrency checks on the hot path.
- **No Tombstone Masking**: Traversals read directly from the contiguous Compressed Sparse Row (CSR) arrays.
- **Cache Friendly**: Hardware prefetchers can aggressively stream adjacency lists.

## Pre-Compiled `ImpulseVM` Bytecode Execution

When the schema is fixed for an analytical run, queries are compiled once into an immutable `.impb` container (`impulse_compile_impscm` in C/C++20 or `MethodHandle` in Java 25) and executed across thousands of simulation seeds with zero per-query compilation overhead:

=== "C / C++20 (`impulse_vm.h`)"
    ```cpp
    #include "impulse_graph.h"
    #include "impulse_vm.h"

    // Compile the island-detection ImpScheme pipeline once at startup into validated .impb bytecode
    uint8_t* impb_bytes = nullptr;
    size_t impb_len = 0;
    char err[256];
    int rc = impulse_compile_impscm(
        "(program (let ((s (param 0 :u64)) (f (seed :Bus s))) "
        "(collect (fixpoint (lambda (x) (walk-csr x :BUS_TO_BUS)) f))))",
        snap, /*opt_level=*/ 1, &impb_bytes, &impb_len, err, sizeof(err)
    );
    ```

## Reusable Thread-Local Execution Contexts

Because analytical processes often run parallel simulations (e.g., Monte Carlo or N-1/N-2 contingency sweeps across OpenMP threads), avoiding per-iteration heap allocation is critical. In C++ and Java, each worker thread placement-initializes one 128B-aligned caller workspace (`impulse_workspace_init` / `ImpulseWorkspace`) and reuses it across iterations with $O(1)$ `frontier_epoch++` reset:

=== "C++20"
    ```cpp
    // Planned & placement-initialized once per worker thread (256B hot frame + scratch slabs)
    impulse_vm_memory_plan_t plan{};
    impulse_vm_plan_memory(impb_bytes, impb_len, snap, /*max_dop=*/ 1, &plan);
    impulse_vm_workspace_t* ws = nullptr;
    impulse_workspace_init(scratch_buf_128b, plan.guaranteed_scratch_bytes, &ws);

    // Hot simulation loop: zero allocations, O(1) epoch reset per iteration
    for (uint64_t seedBusId : contingencySeeds) {
        size_t out_bytes = 0;
        impulse_vm_execute(impb_bytes, impb_len, snap, &params,
                           ws, result_buf_64b, plan.max_result_bytes, &out_bytes);
    }
    ```
