# C-ABI & C++20 Reference (`impulse-cpp`)

The **Impulse Graph Engine C-ABI Kernel** (`impulse-graph-core/impulse-cpp/include/`) provides the zero-dependency native foundation for C, C++20, Python (`pybind11`), Rust (`ffi`), Go (`CGo`), .NET (`P/Invoke`), and Node.js (`N-API`).

!!! info "Generated Doxygen Reference"
    For header-level symbol documentation, open the [**Generated Doxygen HTML Reference (`/doxygen/index.html`)**](/doxygen/index.html).

---

## 1. Header Map & Linkage

| Header File | Scope |
| :--- | :--- |
| **`impulse_format_v0_11.h`** *(active `0x000B` baseline; backward-compatible readers for `v0_9.h` / `v0_10.h`)* | Packed 1-byte-aligned C-ABI POD structures (`#pragma pack(push, 1)`), feature flags, and 192B v0.11 COO relation directory entries for the [Binary Snapshot Format (`.imps`)](spec/format-specification.md). |
| **`impulse_graph.h`** | Snapshot `mmap` loader, domain/relation catalog inspection, direct CSR/CSC/COO/SoA attribute buffer pointers, key catalog resolution, streaming snapshot writer, and SIMD neighbor sampling. |
| **`impulse_vm.h`** | **Unified v0.11.0 VM & Statement C-ABI**: 64-bit nibble ISA, 256-byte 4-cache-line hot frame (`impulse_vm_state_t`), caller-owned 2-buffer workspace (`impulse_workspace_init`, `impulse_vm_plan_memory`, `impulse_vm_execute`), static verifier (`impulse_vm_validate`), Dual `ICTX` v2 digest (`impulse_vm_compute_ictx_v2`), terminal output views (`impulse_vm_get_output`), ImpScheme compiler (`impulse_compile_impscm`, `impulse_compile_impscm_flags`, `impulse_compile_to_impas`), and SQLite-style prepared statements (`impulse_stmt_t`, `impulse_exec`). |
| **`impulse_index.h`** | Secondary index construction and lookup functions (`0x01` Permutation, `0x02` 2-Tier Zone Map, `0x03` Inverted Bitset, `0x04` Minimal Perfect Hash, `0x05` Trigram, `0x06` Domain-Split Bitset, `0x07` Temporal Interval, and `0x08` Vamana ANN). |
| **`impulse_simd.h`** | Dynamic SIMD target dispatch (`AVX-512`, `AVX2`, `ARM-NEON`, `WASM-SIMD128`) for float32 vector operations and sorted `uint32_t` array intersections. |

---

## 2. Snapshot Lifecycle & Zero-Copy Buffer Accessors (`impulse_graph.h`)

```c
/* 1. Open and memory-map (.imps) file */
IMPULSE_API impulse_snapshot_t* impulse_snapshot_open(
    const char* file_path,
    impulse_status_t* out_status
);
IMPULSE_API void impulse_snapshot_close(impulse_snapshot_t* snapshot);

/* 2. Catalog inspection */
IMPULSE_API uint16_t impulse_snapshot_domain_count(const impulse_snapshot_t* snapshot);
IMPULSE_API uint16_t impulse_snapshot_relation_count(const impulse_snapshot_t* snapshot);

/* 3. Direct zero-copy CSR & CSC buffer pointers (128-byte aligned) */
IMPULSE_API impulse_status_t impulse_snapshot_get_relation_buffers(
    const impulse_snapshot_t* snapshot,
    uint16_t relation_index,
    const uint32_t** out_offsets,
    const uint32_t** out_targets,
    uint64_t* out_node_count,
    uint64_t* out_edge_count
);

IMPULSE_API impulse_status_t impulse_snapshot_get_relation_csc_buffers(
    const impulse_snapshot_t* snapshot,
    uint16_t relation_index,
    const uint32_t** out_csc_offsets,
    const uint32_t** out_csc_targets,
    uint64_t* out_csc_row_count,
    uint64_t* out_csc_edge_count
);

/* 4. Direct zero-copy SoA attribute column pointers (128-byte aligned) */
IMPULSE_API impulse_status_t impulse_snapshot_get_attribute_buffers(
    const impulse_snapshot_t* snapshot,
    uint16_t relation_index,
    uint16_t attribute_index,
    const void** out_data,
    uint64_t* out_data_bytes,
    const void** out_offsets,
    uint64_t* out_offsets_bytes,
    uint8_t* out_type_code,
    uint32_t* out_dimension
);

/* 5. Bi-directional Key Catalog resolution & SIMD neighbor sampling */
IMPULSE_API impulse_status_t impulse_snapshot_resolve_key(
    const impulse_snapshot_t* snapshot,
    uint16_t domain_id,
    const void* key_bytes,
    size_t key_len,
    uint32_t* out_node_id
);

IMPULSE_API impulse_status_t impulse_snapshot_resolve_dense_id(
    const impulse_snapshot_t* snapshot,
    uint16_t domain_id,
    uint32_t node_id,
    const void** out_key_bytes,
    size_t* out_key_len
);

IMPULSE_API bool impulse_snapshot_is_reachable(
    const impulse_snapshot_t* snapshot,
    uint16_t relation_index,
    uint64_t src_id,
    uint64_t tgt_id
);

IMPULSE_API impulse_status_t impulse_snapshot_sample_neighbors(
    const impulse_snapshot_t* snapshot,
    uint16_t relation_index,
    const uint64_t* src_nodes,
    size_t num_nodes,
    int k_samples,
    uint64_t seed,
    uint64_t* out_src,
    uint64_t* out_tgt,
    size_t out_capacity,
    size_t* out_count
);
```

---

## 3. Prepared Statements & Caller-Provided Buffer C-ABI (`impulse_vm.h`)

Compiles any supported query dialect (`openCypher`, `ImpScheme`, `ImpLog`, `ImpK`, `CEL`) once and executes it inside a **Caller-Provided Memory Buffer** (`impulse_stmt_buffer_size`) with zero internal `malloc` calls:

```c
typedef struct impulse_stmt impulse_stmt_t;

/* 1. Prepare & Exact Buffer Sizing */
IMPULSE_API impulse_status_t impulse_stmt_prepare(
    const impulse_snapshot_t* snapshot,
    const char* query_text,
    impulse_stmt_t** out_stmt
);
IMPULSE_API size_t impulse_stmt_buffer_size(const impulse_stmt_t* stmt);
IMPULSE_API void impulse_stmt_finalize(impulse_stmt_t* stmt);

/* 2. Parameter Bindings */
IMPULSE_API impulse_status_t impulse_stmt_bind_node(impulse_stmt_t* stmt, const char* param, uint64_t node_id);
IMPULSE_API impulse_status_t impulse_stmt_bind_nodes(impulse_stmt_t* stmt, const char* param, const uint64_t* node_ids, size_t count);
IMPULSE_API impulse_status_t impulse_stmt_bind_bitset(impulse_stmt_t* stmt, const char* param, const uint64_t* words, size_t word_count);
IMPULSE_API impulse_status_t impulse_stmt_bind_roaring(impulse_stmt_t* stmt, const char* param, const uint8_t* bytes, size_t len);
IMPULSE_API impulse_status_t impulse_stmt_bind_int(impulse_stmt_t* stmt, const char* param, int64_t val);
IMPULSE_API impulse_status_t impulse_stmt_bind_uint(impulse_stmt_t* stmt, const char* param, uint64_t val);
IMPULSE_API impulse_status_t impulse_stmt_bind_float(impulse_stmt_t* stmt, const char* param, double val);
IMPULSE_API impulse_status_t impulse_stmt_bind_str(impulse_stmt_t* stmt, const char* param, const char* str);
IMPULSE_API impulse_status_t impulse_stmt_bind_uuid(impulse_stmt_t* stmt, const char* param, const uint8_t uuid_bytes[16]);
IMPULSE_API impulse_status_t impulse_stmt_bind_vector(impulse_stmt_t* stmt, const char* param, const float* data, size_t dim);

/* 3. Execute in Caller-Provided Buffer & Read Contiguous Arrow-Aligned Columns */
IMPULSE_API impulse_status_t impulse_stmt_execute(impulse_stmt_t* stmt, void* buffer, size_t buffer_size);
IMPULSE_API size_t impulse_stmt_row_count(const impulse_stmt_t* stmt);
IMPULSE_API uint32_t impulse_stmt_column_count(const impulse_stmt_t* stmt);
IMPULSE_API const void* impulse_stmt_column_data(const impulse_stmt_t* stmt, uint32_t col_idx);
IMPULSE_API bool impulse_stmt_column_is_null(const impulse_stmt_t* stmt, uint32_t col_idx, size_t row_idx);
```

---

## 4. Single-Pass Streaming Snapshot Writer (`impulse_writer_t`)

Writes `.imps` files directly to local disk or unseekable cloud streams (`impulse_write_fn` callback for S3/GCS multipart uploads) in $O(\text{chunk})$ RAM:

```c
IMPULSE_API impulse_writer_t* impulse_writer_create(const char* output_file_path, uint64_t global_features);
IMPULSE_API impulse_writer_t* impulse_writer_create_stream(impulse_write_fn write_cb, void* user_data, uint64_t global_features);
IMPULSE_API impulse_status_t impulse_writer_add_domain(impulse_writer_t* writer, uint16_t domain_id, uint8_t key_type, const char* name);
IMPULSE_API impulse_status_t impulse_writer_add_relation(
    impulse_writer_t* writer,
    uint16_t src_domain_id, uint16_t tgt_domain_id,
    uint8_t encoding_id, uint64_t node_count, uint64_t edge_count, uint64_t section_features,
    const void* row_offsets_data, uint64_t row_offsets_bytes,
    const void* col_indices_data, uint64_t col_indices_bytes
);
IMPULSE_API impulse_status_t impulse_writer_add_attribute(
    impulse_writer_t* writer, uint16_t relation_index, const char* name,
    uint8_t type_code, uint32_t dimension,
    const void* data, uint64_t data_bytes, const void* offsets, uint64_t offsets_bytes
);
IMPULSE_API impulse_status_t impulse_writer_finalize(impulse_writer_t* writer);
IMPULSE_API void impulse_writer_destroy(impulse_writer_t* writer);
```

---

## 5. End-to-End C/C++20 Execution & Terminal Output Views (`impulse_vm.h`)

`impulse_vm.h` exposes two zero-allocation execution paths over an open `impulse_snapshot_t*`:

1. **Prepared Statements (`impulse_stmt_prepare` / `impulse_stmt_execute`)** for `openCypher`, `ImpScheme`, `ImpLog`, `ImpK`, and `CEL` queries.
2. **Direct 2-Buffer VM Execution (`impulse_compile_impscm` / `impulse_vm_execute` / `impulse_vm_get_output`)** for pre-compiled `.impb` bytecode, including **Multi-Lane Bit-Sliced Execution (`0x60`–`0x67`)**, **Lane-State Slabs (`0x6B`–`0x6E`)**, and **Hybrid Vamana ANN Search & SIMD Reranking (`0x69`–`0x6A`)**.

```cpp
#include "impulse_graph.h"
#include "impulse_vm.h"
#include <iostream>
#include <vector>

int main() {
    impulse_status_t status = IMPULSE_OK;
    impulse_snapshot_t* snap = impulse_snapshot_open("rbac.imps", &status);
    if (status != IMPULSE_OK || !snap) return 1;

    // Prepared statement with caller-allocated workspace buffer
    impulse_stmt_t* stmt = nullptr;
    impulse_stmt_prepare(
        snap,
        "MATCH (u:User)-[:PURCHASED]->(p:Product) WHERE u.id = $userId RETURN p",
        &stmt
    );

    std::vector<uint8_t> workspace(impulse_stmt_buffer_size(stmt));
    impulse_stmt_bind_node(stmt, "$userId", 42);
    impulse_stmt_execute(stmt, workspace.data(), workspace.size());

    const auto* bitset_words = static_cast<const uint64_t*>(impulse_stmt_column_data(stmt, 0));
    std::cout << "Result rows: " << impulse_stmt_row_count(stmt) << "\n";

    impulse_stmt_finalize(stmt);
    impulse_snapshot_close(snap);
    return 0;
}
```

### 5.1 Inspecting Terminal `OP_COLLECT` & Multi-Lane Outputs (`impulse_vm_get_output`)

After `impulse_vm_execute`, callers inspect terminal `OP_COLLECT` outputs (including scalar, vector, frontier, string, and multi-lane `LANE_STATE` slots) directly inside the workspace with zero copies:

```c
uint32_t n_outputs = impulse_vm_get_output_count(ws);
for (uint32_t i = 0; i < n_outputs; ++i) {
    impulse_vm_output_view_t view = {0};
    if (impulse_vm_get_output(ws, i, &view) == 1) {
        /* view.elem_tag: 0=I64, 1=U64, 4=F64, 6=BOOL_3VL, 7=STR, 8=EMB, 9=LANE_STATE */
        /* Read contiguous view.i64_data / view.f64_data / view.bool_data_bits (length = view.length) */
    }
}
```

For caller-owned result buffers (`result_buf`), `impulse_vm_serialize_outputs_aligned` writes a directory header followed by 64-byte aligned output payloads, readable in-place via `impulse_vm_result_buf_get_output`.

### 5.2 Vector Sidecars, Sub-Slabs & Composite Overlays (`impulse_sidecar.h`)

`impulse_sidecar.h` augments immutable `.imps` snapshots with external typed arrays without mutating or copying base topology:

- **Sub-Slab & Slice Views**: `impulse_sidecar_open_raw_range` maps a byte sub-range of a packed slab file; `impulse_sidecar_from_slice` wraps a caller-owned `impulse_slice_view_t` with zero copies.
- **VM Vector Parameters**: Bind up to `kMaxParams` (`256`) vector parameters with `IMPULSE_VM_PARAM_FLAG_DOMAIN_BOUND`, `IMPULSE_VM_PARAM_FLAG_RELATION_BOUND` (`0x10`), and `IMPULSE_VM_PARAM_FLAG_STRICT_ALIGN_64` (`0x20`, rejecting misaligned pointers with `IMPULSE_VM_ERR_ALIGNMENT = -16`). `OP_SPMV` `:weight-vec` accepts any vector register (`V0..V15`) via virtual sentinel `attr_id ∈ [0xFFE0, 0xFFEF]`.
- **Composite Snapshots (`impulse_composite_builder_t`)**: Overlay domain/relation attributes (P2) or mount virtual CSR/CSC relations (P3) onto a base `impulse_snapshot_t`. Base mmap backing and attached sidecars are atomically reference-counted so closing base or sidecar handles while a composite view is live is UAF-safe.
- **Relation `section_features` Structural Bits**: `IMPULSE_SECTION_FEAT_CSR_SORTED` (`0x0800`), `NO_SELF_LOOPS` (`0x1000`), `SYMMETRIC` (`0x2000`), and `SIMPLE_UNDIRECTED` (`0x3800`) enable zero-copy direct-CSR execution in `OP_GRAPH_KERNEL`. `SnapshotWriter` auto-sets `CSR_SORTED` and `NO_SELF_LOOPS` when satisfied.

---

## 6. In-Kernel Compiler & Secondary Index Builder (`impulse_vm.h` & `impulse_index.h`)

### In-Kernel Compiler Entrypoints (`impulse_vm.h`)
Compiles `ImpScheme` SSA (`.impscm`) directly to validated `.impb` containers with fine-grained 64-bit optimization flags (`IMPULSE_OPT_*`), or compiles `ImpScheme` (`IMPULSE_LANG_IMPSCM = 0`), `ImpK` (`IMPULSE_LANG_IMPK = 1`), `ImpLog` (`IMPULSE_LANG_IMPLOG = 2`), `openCypher` (`IMPULSE_LANG_CYPHER = 3`), or `CEL` (`IMPULSE_LANG_CEL = 4`) strings into `.impas` assembly text:

```c
typedef enum {
    IMPULSE_LANG_IMPSCM = 0,
    IMPULSE_LANG_IMPK   = 1,
    IMPULSE_LANG_IMPLOG = 2,
    IMPULSE_LANG_CYPHER = 3,
    IMPULSE_LANG_CEL    = 4
} impulse_language_t;

IMPULSE_API int impulse_compile_impscm(
    const char* impscm_src,
    const impulse_snapshot_t* snapshot,
    int opt_level,
    uint8_t** out_impb,
    size_t* out_len,
    char* err_buf,
    size_t err_cap
);

IMPULSE_API int impulse_compile_impscm_flags(
    const char* impscm_src,
    const impulse_snapshot_t* snapshot,
    uint64_t opt_flags,
    uint8_t** out_impb,
    size_t* out_len,
    char* err_buf,
    size_t err_cap
);

IMPULSE_API void impulse_vm_free_bytes(uint8_t* ptr);

IMPULSE_API impulse_status_t impulse_compile_to_impas(
    const impulse_snapshot_t* snapshot,
    const char* script,
    impulse_language_t lang,
    char* out_impas_buffer,
    size_t out_capacity,
    size_t* out_bytes_written
);
```

### Secondary Index Construction & Attachment (`impulse_index.h` & `impulse_graph.h`)
Builds secondary index blobs (`0x01` Permutation, `0x02` ZoneMap, `0x03` InvertedBitset, `0x04` MinimalPerfectHash, `0x05` Trigram, `0x06` DomainSplitBitset, `0x07` TemporalInterval) and embeds them into `.imps` Section 2.6:

```c
/* Build secondary index payload in memory (impulse_index.h) */
IMPULSE_API impulse_status_t impulse_index_build_permutation(
    const void* attr_data, size_t element_count, uint8_t type_code,
    void** out_bytes, size_t* out_size
);
IMPULSE_API impulse_status_t impulse_index_build_zone_map(
    const void* attr_data, size_t element_count, uint8_t type_code,
    void** out_bytes, size_t* out_size
);
IMPULSE_API impulse_status_t impulse_index_build_minimal_perfect_hash(
    const char** keys, size_t count,
    void** out_bytes, size_t* out_size
);
IMPULSE_API void impulse_index_free(void* ptr);

/* Attach built index blob to SnapshotWriter (impulse_graph.h) */
IMPULSE_API impulse_status_t impulse_writer_add_index(
    impulse_writer_t* writer,
    uint16_t domain_id,
    uint16_t relation_id,
    uint16_t attribute_index,
    uint8_t index_type,
    const char* index_name,
    const void* index_data,
    uint64_t index_bytes,
    uint64_t payload_feature_mask
);
```

---

## 7. `ImpulseVM` v0.11 Caller-Owned 2-Buffer Lifecycle & Dual `ICTX` v2 (`impulse_vm.h`)

### 7.1 Zero-Allocation 2-Buffer Execution Lifecycle

`impulse_vm.h` separates static load-time validation, memory planning, per-worker workspace initialization, and hot-path execution:

```c
#include "impulse_vm.h"

/* 1. Static load-time verification (MBZ, 0xFF extension pairing, CFG & morsel safety) */
impulse_vm_validation_t val = impulse_vm_validate(impb_bytes, impb_len);

/* 2. Static AOT worst-case scratch & result bounds */
impulse_vm_memory_plan_t plan = {0};
impulse_vm_plan_memory(impb_bytes, impb_len, snapshot, /*max_dop=*/ 1, &plan);

/* 3. Placement-initialize 128B-aligned caller scratch buffer ONCE per worker thread */
impulse_vm_workspace_t* ws = NULL;
impulse_workspace_init(scratch_buf_128b_aligned, plan.guaranteed_scratch_bytes, &ws);

/* 4. Execute with zero internal malloc/free; terminal OP_COLLECT writes to result_buf */
size_t out_bytes = 0;
impulse_vm_status_t status = impulse_vm_execute(
    impb_bytes, impb_len, snapshot, &params,
    ws, result_buf_64b_aligned, plan.max_result_bytes, &out_bytes
);

/* 5. Inspect 256-byte hot frame and terminal outputs */
const impulse_vm_state_t* st = impulse_vm_get_state(ws);
uint32_t n_outputs = impulse_vm_get_output_count(ws);
```

### 7.2 Dual `ICTX` v2 Deterministic State Digest

To verify bitwise consensus across C++ (`-O3`), C++ (`-O0`), Pure Java 25, Rust, and the OCaml reference oracle across all **80 active opcodes** (`493` active subops, `494` total, generated from `isa_v0_11.yaml` into `impulse_vm_isa.hpp`) and geometry profiles `P0..P3`, `impulse_vm.h` exposes Dual `ICTX` v2 hashing:

```c
/* Computes both logical_hash (tier-independent) and physical_hash XXH3-64 (64-bit) digests */
impulse_vm_ictx_v2_t digest = impulse_vm_compute_ictx_v2(ws);
```

