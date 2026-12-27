# `nanoimps` — Zero-Dependency ISO C99 `.imps` Reader

**`nanoimps`** is a standalone, zero-dependency **ISO C99** reader for Impulse Binary Snapshot (`.imps`) **v0.11+** files. It is built for C, C++, HPC, SuiteSparse, GraphBLAS, and embedded codebases that need direct zero-copy `mmap` access to `.imps` CSR, CSC, COO, and columnar attribute arrays without pulling in C++20, Google Highway, OpenMP, or `ImpulseVM`.

> **Lightweight JVM reader**: On Java 21+, `org.impulsegraph:impulse-storage` (with `impulse-api`) already has zero third-party runtime dependencies and provides direct off-heap FFM access to `.imps` files without pulling in `impulse-vm` or `impulse-compiler`.

---

## Design Guarantees

- **Strict ISO C99**: Compiles cleanly with `-std=c99 -Wall -Wextra -Wpedantic -Wshadow -Wconversion` and MSVC `/W4 /WX`.
- **$O(\text{metadata})$ open by default**: `NANOIMPS_OPEN_DEFAULT` validates Page 0 header CRC-16-CCITT, Section 2 UTF-8 string pool, 128-byte alignment, widths, and byte bounds without faulting any topology or attribute payload pages. Pass `NANOIMPS_OPEN_VERIFY_DATA` for $O(|V| + |E|)$ element-level validation.
- **Zero-copy views**: Exposes raw pointers for CSR (`row_offsets`, `col_indices`), CSC (`col_offsets`, `row_indices`, `edge_ids`), COO (`src_indices`, `tgt_indices`, `edge_ids`, `coo_order`), `SIMPLE_UNDIRECTED` flags, virtual relations, nullable attributes, `DECIMAL64`, `BOOL_BITPACK`, 32/64-bit variable-length string/byte columns, secondary indexes, and footer metadata.
- **Buffer-only mode**: Compile with `-DNANOIMPS_NO_MMAP` to omit OS `mmap` calls and open caller-owned buffers via `nanoimps_open_buffer()`.

---

## Integration Options

1. **2-file drop-in**: Copy `nanoimps/nanoimps.h` and `nanoimps/nanoimps.c` from `impulse-graph-core` directly into your project.
2. **Single-header (`stb`-style)**: Generate `nanoimps_single.h` with `python3 nanoimps/tools/amalgamate.py -o nanoimps_single.h`, then `#define NANOIMPS_IMPLEMENTATION` in one C/C++ translation unit.
3. **CMake package**: Install via `cmake -S nanoimps -B build && cmake --install build` and link `nanoimps::nanoimps` via `find_package(nanoimps 0.12 REQUIRED)`.
4. **`pkg-config`**: Compile with `$(pkg-config --cflags --libs nanoimps)`.

---

## Minimal Example

```c
#include "nanoimps.h"
#include <stdio.h>

int main(void) {
    nanoimps_snapshot_t* snap = NULL;
    nanoimps_error_t err;

    if (nanoimps_open_file("graph.imps", NANOIMPS_OPEN_DEFAULT, &snap, &err) != NANOIMPS_OK) {
        fprintf(stderr, "open failed (%s): %s\n", nanoimps_status_string(err.code), err.message);
        return 1;
    }

    int32_t rel_id = nanoimps_find_relation(snap, "FOLLOWS");
    nanoimps_csr_view_t csr;
    if (rel_id >= 0 && nanoimps_relation_csr(snap, (uint16_t)rel_id, &csr) == NANOIMPS_OK) {
        uint64_t s = 0, e = 0;
        if (nanoimps_csr_row_range(&csr, 0, &s, &e)) {
            for (uint64_t idx = s; idx < e; ++idx) {
                uint64_t dst = nanoimps_read_id(csr.col_indices, csr.col_idx_width, idx);
                printf("0 -> %llu\n", (unsigned long long)dst);
            }
        }
    }

    nanoimps_close(snap);
    return 0;
}
```
