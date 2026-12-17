# Normative Specification: ImpulseVM v0.11.0, `impOps` ISA & `ImpAsm` (`.impas`)

* **Specification Version**: `0.11.0` (`impOps` v0.11, `.impb` container `0x000B`)
* **Document Status**: Normative Reference Specification (generated from `isa_v0_11.yaml` in `impulse-graph-spec`)
* **Target Architecture**: Little-Endian 64-bit Nibble-Encoded Register Virtual Machine (`3 × 16` Typed Register Banks, 256-Byte Hot Frame, Caller-Owned 2-Buffer Zero-Allocation Workspace)
* **Opcode Coverage**: **80 active opcodes** (`0x00`–`0x6F`) + `0xFF OP_EXTENSION_PAYLOAD`, **504 active subops** (**505 total**) across Pillars 1–5 and geometry profiles `P0..P4`

This document defines the normative specification for **`ImpulseVM` v0.11.0**, the **`impOps`** bytecode instruction set, the **`.impb` (`0x000B`)** container, **`ImpAsm` (`.impas`)** text assembly, and the **Dual `ICTX` v2** deterministic state digest.

---

## 1. Universal 64-Bit Nibble-Encoded Instruction Format

All `.impb` instruction words, immediates, and container headers are **little-endian**. Every `impOps` v0.11 instruction occupies one 8-byte aligned 64-bit word (`uint64_t`), except 64-bit literal loads (`OP_LOAD_CONST.i64.ext` / `.u64.ext` / `.f64.ext`) which set `FLAG_EXTENDED` (`0x8` in `flags:4`) and consume two consecutive 64-bit words (`16` bytes, with Word 2 Byte 0 pinned to `0xFF OP_EXTENSION_PAYLOAD`).

```text
 63                  48 47                  32 31    28 27    24 23    20 19    16 15    12 11     8 7            0
+----------------------+----------------------+--------+--------+--------+--------+--------+--------+--------------+
|       imm16_hi       |       imm16_lo       |   s2   |   s3   |  dst   |   s1   | flags  | subop  |    opcode    |
+----------------------+----------------------+--------+--------+--------+--------+--------+--------+--------------+
|<-------------- imm32 (32b) ---------------->|<-- Byte 3 (8b)->|<-- Byte 2 (8b)->|<-- Byte 1 (8b)->|<- Byte 0 (8b)|
```

### 1.1 Bit-Shift Extraction & Byte Layout

```c
static inline uint8_t  imp_opcode  (uint64_t w) { return (uint8_t)(w & 0xFFu); }
static inline uint8_t  imp_subop   (uint64_t w) { return (uint8_t)((w >>  8) & 0x0Fu); }
static inline uint8_t  imp_flags   (uint64_t w) { return (uint8_t)((w >> 12) & 0x0Fu); }
static inline uint8_t  imp_s1      (uint64_t w) { return (uint8_t)((w >> 16) & 0x0Fu); }
static inline uint8_t  imp_dst     (uint64_t w) { return (uint8_t)((w >> 20) & 0x0Fu); }
static inline uint8_t  imp_s3      (uint64_t w) { return (uint8_t)((w >> 24) & 0x0Fu); }
static inline uint8_t  imp_s2      (uint64_t w) { return (uint8_t)((w >> 28) & 0x0Fu); }
static inline uint32_t imp_imm32   (uint64_t w) { return (uint32_t)(w >> 32); }
static inline uint16_t imp_imm16_lo(uint64_t w) { return (uint16_t)((w >> 32) & 0xFFFFu); }
static inline uint16_t imp_imm16_hi(uint64_t w) { return (uint16_t)((w >> 48) & 0xFFFFu); }
```

| Byte Offset | Bits in `w` | High Nibble (`7..4`) | Low Nibble (`3..0`) | Role |
| :--- | :--- | :--- | :--- | :--- |
| **Byte `0`** | `w[7:0]` | `opcode[7:4]` | `opcode[3:0]` | Primary opcode (`0x00`..`0x6F`; `0xFF` = `OP_EXTENSION_PAYLOAD`). |
| **Byte `1`** | `w[15:8]` | `flags:4` | `subop:4` | Four global modifier flags + 4-bit sub-operation selector (`0..15`). |
| **Byte `2`** | `w[23:16]` | `dst:4` | `s1:4` | Destination register (`0..15`) + primary source register (`0..15`). |
| **Byte `3`** | `w[31:24]` | `s2:4` | `s3:4` | Secondary source (`0..15`) + tertiary source / mask register (`0..15`). |
| **Bytes `4..5`** | `w[47:32]` | — | — | `imm16_lo` (`rel_id`, `domain_id`, `param_id`, `k`, or low half of `imm32`). |
| **Bytes `6..7`** | `w[63:48]` | — | — | `imm16_hi` (`attr_id`, `morsel_end_off`, or high half of `imm32`). |

!!! important "Must-Be-Zero (MBZ) Unused Field Rule"
    Any register nibble (`dst`, `s1`, `s2`, `s3`) or immediate half (`imm16_lo`, `imm16_hi`, `imm32`) not consumed by an opcode + `(flags, subop)` combination **MUST be encoded as `0`**. The static load-time verifier (`impulse_vm_validate`) rejects non-zero unused fields with `IMPULSE_VM_ERR_INVALID_OPERAND` (`6`).

### 1.2 The Four Universal Modifier Flags (`flags:4`)

| Flag Nibble | Byte 1 Mask | `ImpAsm` Suffix | Name | Universal Semantics |
| :--- | :--- | :--- | :--- | :--- |
| `0x8` (Bit 3) | `0x80` | `.ext` | `FLAG_EXTENDED` | 128-bit instruction (`Word 2` Byte `0 == 0xFF`); `pc += 2`. Permitted only on 64-bit `OP_LOAD_CONST` loads. |
| `0x4` (Bit 2) | `0x40` | `.accum` | `FLAG_ACCUM` | **Monoid / Set Accumulate into `dst`**: merges output into pre-existing `dst` (`F[dst] \|= out` for frontiers; `V[dst] = V[dst] \oplus out` for `OP_SPMV` and `OP_MORSEL_COMMIT`). |
| `0x2` (Bit 1) | `0x20` | `.scalar` | `FLAG_SCALAR_RHS` | **Scalar RHS Broadcast**: switches source nibble `s2` from `V[s2]`/`F[s2]` to scalar `R[s2]` (broadcasting both value and Kleene validity bit). |
| `0x1` (Bit 0) | `0x10` | `.mask` | `FLAG_MASKED_S3` | **Frontier Mask / Exclude on `s3`**: activates `F[s3]` (or `MF[s3 & 7]` inside a morsel). Exclude mask on walks (`output \ F[s3]`); active selection mask on `SPMV`, gathers, vector ops, reductions, `TOP_K`, `COLLECT`, and ANN/rerank. |

### 1.3 Bytecode Container Header (`.impb` `0x000B` — 32 Bytes, Little-Endian)

| Offset | Type | Field | Description |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `magic` | `0x494D5042` (`'IMPB'`, little-endian). |
| `4..5` | `uint16_t` | `isa_version` | `0x000B` (`11` for v0.11.0). |
| `6` | `uint8_t` | `header_flags` | Bit `0`: `HAS_CONST_POOL`; Bits `1..7`: MBZ. |
| `7` | `uint8_t` | `max_call_depth` | Declared maximum `OP_CALL` nesting depth (`0..16`; used by `impulse_vm_plan_memory`). |
| `8..11` | `uint32_t` | `code_word_count` | Number of 64-bit words in the instruction stream. |
| `12..15` | `uint32_t` | `const_pool_bytes` | Byte length of the trailing 8-byte-aligned Constant Pool section. |
| `16..19` | `uint32_t` | `entry_pc` | Initial `pc` word offset (typically `0`). |
| `20..21` | `uint16_t` | `required_domains` | Minimum domain count expected in bound `.imps` snapshot (`0` = pure compute). |
| `22..23` | `uint16_t` | `reserved` | MBZ. |
| `24..31` | `uint64_t` | `program_xxh3_64` | XXH3-64 checksum over `bytecode` + `const_pool`. |

---

## 2. Split `3 × 16` Register Architecture & Lexical Morsel Aliasing

`ImpulseVM` v0.11 replaces the retired v0.10 untyped `R0..R63` register file with **three statically typed 16-register banks**:

| Bank | Architectural Names | Backing Representation | Semantics |
| :--- | :--- | :--- | :--- |
| **Scalar Bank (`R`)** | `R0` .. `R15` | `uint64_t r_regs[16]` + `uint16_t r_valid_mask` + `uint64_t r_type_word` | 64-bit scalars with 16-bit Kleene 3VL validity mask (`0 = NULL`) and packed 4-bit type tags (`0=NULL`, `1=I64`, `2=U64`, `3=F64`, `4=BOOL_3VL`, `5=STR_HANDLE`, `6=F32_RAW`). |
| **Frontier Bank (`F`)** | `F0` .. `F15` | `uint32_t f_handles[16]` $\to$ workspace descriptors | Domain-bound (`domain_id`), epoch-tagged adaptive Tier-0/1/2 frontiers (`lane_width` $\in \{1, 8, 16, 32, 64\}$) with lazy `cached_card`. |
| **Vector Bank (`V`)** | `V0` .. `V15` | `uint16_t v_handles[16]` $\to$ workspace descriptors | Typed off-heap columnar slices (`I64`, `U64`, `I32`, `U32`, `F64`, `F32`, `BOOL_3VL`, `STR_VIEW`) or cache-line-capped multi-lane state slabs (`OP_LANE_STATE_*`). |

### Lexical Morsel Aliasing (`MF0..MF7` & `M0..M7`)

Inside `OP_WALK_MORSEL` (`0x35`) or `OP_FILTER_MORSEL` (`0x36`) .. `OP_MORSEL_END` (`0x38`), each worker operates on a thread-private L1-resident morsel scratchpad (`MORSEL_MAX = 2048` lanes):

* **Nibbles `0..7`** (`F0..F7`, `V0..V7`): Outer domain registers — read-only inside the morsel body, commit-only via `OP_MORSEL_COMMIT` (`0x37`).
* **Nibbles `8..15`** (`MF0..MF7` = `F8..F15`, `M0..M7` = `V8..V15`): Read/write thread-private morsel masks and SIMD vectors (`MF0` = active mask, `M0` = `src_id`/`node_id`, `M1` = `tgt_id`, `M2` = `edge_idx`, `M3` = `lane_mask`).

---

## 3. 256-Byte Hot Frame & 2-Buffer Caller-Owned Workspace

### 3.1 Hot Execution State Frame (`impulse_vm_state_t` — Exact 256 Bytes, 4 Cache Lines)

```c
typedef struct IMPULSE_VM_ALIGN(64) impulse_vm_state {
    /* Cache Line 0 (Bytes 0..63): Control, Flags, Type Word & R0..R3 */
    uint32_t pc;                        /* [0..3]   Current instruction word index */
    uint16_t vm_flags;                  /* [4..5]   Bit 0: ZF, Bit 1: ST, Bit 2: NF */
    uint16_t r_valid_mask;              /* [6..7]   16-bit Kleene validity mask for R0..R15 */
    uint64_t r_type_word;               /* [8..15]  16 x 4-bit scalar type tags for R0..R15 */
    uint16_t call_depth;                /* [16..17] Active call stack depth (0..16) */
    uint16_t max_dop;                   /* [18..19] Active worker parallelism */
    uint32_t win_bases_packed;          /* [20..23] r_base:8 | f_base:8 | v_base:8 | spill_base:8 */
    impulse_vm_workspace_t* ws;         /* [24..31] Pointer to caller-owned workspace header */
    uint64_t r_regs[4];                 /* [32..63] R0..R3 */

    /* Cache Line 1 (Bytes 64..127): Scalar Bank R4..R11 */
    uint64_t r_regs_4_11[8];            /* [64..127] */

    /* Cache Line 2 (Bytes 128..191): R12..R15 + Frontier Handle Table F0..F7 */
    uint64_t r_regs_12_15[4];           /* [128..159] */
    uint32_t f_handles[8];              /* [160..191] */

    /* Cache Line 3 (Bytes 192..255): Frontier F8..F15 + Vector Handle Table V0..V15 */
    uint32_t f_handles_8_15[8];         /* [192..223] */
    uint16_t v_handles[16];             /* [224..255] */
} impulse_vm_state_t;
```

### 3.2 Deterministic 2-Buffer Caller-Owned Lifecycle

1. **Plan (`impulse_vm_plan_memory`)**: Computes exact `min_scratch_bytes`, `guaranteed_scratch_bytes` (worst-case peak via $O(\lvert P \rvert)$ CFG liveness), and `max_result_bytes` against the bound `.imps` snapshot.
2. **Initialize Workspace (`impulse_workspace_init`)**: Placement-initializes a 128B-aligned caller-owned `scratch_buf` once per worker thread. Between queries, `frontier_epoch++` resets the workspace in $O(1)$ (`0` bytes zeroed).
3. **Execute (`impulse_vm_execute`)**: Executes with zero `malloc`/`free` and zero syscalls, writing terminal `OP_COLLECT` outputs strictly into the caller's 64B-aligned `result_buf`.

### 3.3 Adaptive 3-Tier Frontier Representation (`VmFrontier`)

| Tier | Name | Trigger | Physical Storage in `scratch_ws` |
| :--- | :--- | :--- | :--- |
| `0` | **`EMPTY`** | $\lvert F \rvert = 0$ | Descriptor-only (`0 B`). |
| `1` | **`TIER0_INLINE`** | $1 \le \lvert F \rvert \le 64$ ($W=1$) or $\le 32$ multi-lane pairs | Sorted inline array inside 512B descriptor block. |
| `2` | **`TIER1_PAGED`** | $\lvert F \rvert > 64$ and `dirty_pages < min(256, 0.25 * total_pages)` | Fixed `4 KB` open-addressed page directory guarded by a 64B occupancy bitmask + 4K-node pages from workspace slab freelist. |
| `3` | **`TIER2_DENSE`** | `slab_bytes >= 0.25 * B_dense(d, W)` or `dirty_pages >= 256` or $N_d \le 4096$ | Contiguous 128B-aligned flat bitset/lane array + L1 summary bitset (1 bit per 4096 nodes). |
| `4` | **`ALL_SPAN`** | $\lvert F \rvert = N_d$ (`OP_INIT_DOMAIN_SPAN`) | Descriptor-only (`0 B`), materializes lazily only if mutated. |

---

## 4. Normative `impOps` v0.11 Master Opcode Catalog (80 Active + `0xFF`, 493 Active Subops / 494 Total)

### Pillar 1 — System, Constants, Scalar ALU & Windowed Control (`0x00`–`0x15`, 22 opcodes)

| Hex | Mnemonic | Subops | Summary |
| :--- | :--- | :---: | :--- |
| `0x00` | `OP_HALT` | 1 | Cleanly terminate execution (`IMPULSE_VM_OK`). |
| `0x01` | `OP_NOP` | 1 | No-op. |
| `0x02` | `OP_TRAP` | 1 | Unconditional trap (`IMPULSE_VM_ERR_TRAP`). |
| `0x03` | `OP_THROW` | 2 | User-defined error throw (`IMPULSE_VM_ERR_USER_THROW`). |
| `0x04` | `OP_ASSERT` | 8 | Runtime assertion on flags, scalar truthiness, or frontier emptiness (`ERR_ASSERTION_FAILED`). |
| `0x05` | `OP_LOAD_CONST` | 8 | Load immediate scalar (`i32`/`u32`/`f32`/`bool`/`null`, or 128-bit `.ext` `i64`/`u64`/`f64`). |
| `0x06` | `OP_LOAD_CONST_POOL` | 3 | Load scalar/string/vector literal from `.impb` Constant Pool. |
| `0x07` | `OP_LOAD_PARAM` | 3 | Load host-bound parameter into `R`, `F`, or `V` bank. |
| `0x08` | `OP_MOV` | 6 | Copy/cast between `R`, `F`, or `V` registers. |
| `0x09` | `OP_SWAP` | 3 | Swap two registers within `R`, `F`, or `V` bank. |
| `0x0A` | `OP_SPILL` | 3 | Spill `R`, `F`, or `V` register to frame-local spill slot (`0..15`). |
| `0x0B` | `OP_RELOAD` | 3 | Reload `R`, `F`, or `V` register from frame-local spill slot (`0..15`). |
| `0x0C` | `OP_SCALAR_INT_ALU` | 16 | 64-bit signed/unsigned integer arithmetic, bitwise, shifts, and comparisons. |
| `0x0D` | `OP_SCALAR_FP_ALU` | 16 | IEEE-754 `f64` arithmetic, math, conversions, and comparisons (`NaN -> NULL`). |
| `0x0E` | `OP_SCALAR_3VL` | 16 | Branchless Kleene 3-valued logic and scalar string predicates. |
| `0x0F` | `OP_JMP` | 1 | Unconditional PC-relative jump. |
| `0x10` | `OP_JCC` | 10 | Conditional jump on `ZF`/`ST`/`NF`, scalar truthiness, or empty/non-empty frontier/morsel mask. |
| `0x11` | `OP_LOOP_DECR` | 1 | Decrement loop counter `R[dst]` and jump if non-zero. |
| `0x12` | `OP_CALL` | 2 | Sliding-window subroutine call (`max_call_depth <= 16`). |
| `0x13` | `OP_RET` | 1 | Return from subroutine with deterministic RAII release of callee-local handles. |
| `0x14` | `OP_SET_MAX_DOP` | 2 | Configure active worker parallelism (`max_dop ∈ [1, 64]`) for deterministic intra-instruction parallel kernels (`OP_GRAPH_KERNEL` Afforest, DODG triangles, DOBFS pull, PageRank pull; `OP_WALK` DOBFS pull). |
| `0x15` | `OP_SCALAR_DECIMAL_ALU` | 16 | Exact `DECIMAL64` (`int64` fixed-scale) checked arithmetic, 128-bit `mul_div_round`, rescaling, bounds, and `f64` conversions (see [DECIMAL64 Specification](decimal64.md)). |

### Pillar 2 — Polymorphic Frontier & Set Algebra (`0x20`–`0x27`, 8 opcodes)

| Hex | Mnemonic | Subops | Summary |
| :--- | :--- | :---: | :--- |
| `0x20` | `OP_FSEED` | 5 | Seed a domain-bound frontier from scalar ID, empty set, ID vector, or range. |
| `0x21` | `OP_INIT_DOMAIN_SPAN` | 1 | Initialize an `ALL_SPAN` (`0 B`) frontier covering all $0 \dots N_d - 1$ nodes in a domain. |
| `0x22` | `OP_SET_OP` | 4 | Domain-checked set algebra: `union`, `intersect`, `diff`, `sym_diff`. |
| `0x23` | `OP_SET_COMPLEMENT` | 1 | Domain complement ($D \setminus F$). |
| `0x24` | `OP_SET_CARDINALITY` | 5 | Lazy/SIMD cardinality (`popcount`) into `R[dst]` (and emptiness/subset checks). |
| `0x25` | `OP_SET_CONTAINS` | 2 | Point membership test (`node_id in F`) or vector membership probe. |
| `0x26` | `OP_SET_CONVERT` | 4 | Convert between `BOOL_3VL` vector, dense ID vector, and frontier representations. |
| `0x27` | `OP_STABLE_CHECK` | 2 | Fixed-point convergence test (`ST = 1` when frontier or delta stabilizes). |

### Pillar 3 — Graph Topology, Semiring SpMV, Morsels & Kernels (`0x30`–`0x3B`, 11 opcodes)

| Hex | Mnemonic | Subops | Summary |
| :--- | :--- | :---: | :--- |
| `0x30` | `OP_WALK` | 10 | Layout-agnostic 1-hop & fixpoint graph walk (`csr`, `csc`, `coo_fwd`, `coo_rev`, `auto`, fixpoint variants; `.accum`, `.mask` exclude). |
| `0x31` | `OP_WALK_FILTERED` | 16 | Fused walk with inline edge/target attribute predicate pushdown. |
| `0x33` | `OP_DEGREE` | 6 | Out-degree / in-degree / total degree over a frontier or node vector. |
| `0x34` | `OP_SPMV` | 16 | Semiring sparse matrix-vector multiply (`plus_times`, `min_plus`, `max_plus`, `max_times`, `min_max`, `first_src`, `argmin_plus`; subops `9..15` add fused `min_plus`/`max_plus` fixpoint & DAG passes; `.accum`, `.mask`; `:weight-vec` virtual `attr_id ∈ [0xFFE0, 0xFFEF]` for `V0..V15`). |
| `0x35` | `OP_WALK_MORSEL` | 4 | Begin lexical morsel-driven edge-expansion loop (`csr`, `csc`, `coo_fwd`, `coo_rev`) populating `MF0`, `M0..M3`. |
| `0x36` | `OP_FILTER_MORSEL` | 1 | Begin lexical morsel-driven node-frontier loop populating `MF0`, `M0`. |
| `0x37` | `OP_MORSEL_COMMIT` | 10 | Commit surviving morsel lanes (`MF`/`M`) into outer `F0..F7` or monoid-reduced `V0..V7` (`yield_frontier`, `scatter_sum/min/max`, `scatter_add_chk`, `count_add`). |
| `0x38` | `OP_MORSEL_END` | 1 | Close lexical morsel block and advance to next morsel slice. |
| `0x39` | `OP_SAMPLE_NEIGHBORS` | 4 | Deterministic SplitMix64 + Floyd $O(k)$ uniform neighborhood sampling for GNNs. |
| `0x3A` | `OP_HAS_TOPOLOGY` | 10 | Non-trapping runtime check for CSR, CSC, COO, key catalog, and secondary index presence. |
| `0x3B` | `OP_GRAPH_KERNEL` | 16 | Fixed-$O(V)$ whole-graph kernels (`cc_afforest`, `kcore_nums`, `kcore_frontier`, `tri_count_total`, `tri_count_vec`, `bfs_levels`, `bfs_parent`, `sssp_delta`, `pagerank_pull`, `scc_fb_color`, `topo_sort`, `lpa`, `msf_boruvka`, `ppr_acl`, `link_pred_cn`, `link_pred_jaccard`) with zero-copy direct-CSR fast path (`IMPULSE_SECTION_FEAT_SIMPLE_UNDIRECTED`) and `OP_SET_MAX_DOP` parallelism. |

### Pillar 4 — Columnar Vectors, 5-Way Math, 3VL, Strings, DECIMAL64, Index & Collect (`0x40`–`0x58`, 25 opcodes)

| Hex | Mnemonic | Subops | Summary |
| :--- | :--- | :---: | :--- |
| `0x40` | `OP_LOAD_COLUMN` | 2 | Zero-copy borrow of a node or edge SoA attribute column from `.imps` into `V[dst]`. |
| `0x41` | `OP_GATHER_NODE_ATTR` | 3 | Gather node attribute values for a frontier or morsel ID vector. |
| `0x42` | `OP_GATHER_EDGE_ATTR` | 2 | Gather edge attribute values for a morsel `edge_idx` vector (`M2`). |
| `0x43` | `OP_GATHER_VEC` | 1 | Gather elements from an outer vector `V0..V7` by index vector. |
| `0x44` | `OP_NODE_FILTER` | 9 | Vectorized attribute filter (`eq`, `ne`, `lt`, `le`, `gt`, `ge`, `between`, `is_null`, `is_not_null`). |
| `0x45` | `OP_VEC_CMP` | 8 | Vector-to-vector / vector-to-scalar Kleene 3VL comparisons (including `in_set`). |
| `0x46` | `OP_VEC_3VL_OP` | 12 | Branchless dual-bitmask Kleene 3VL logic (`and`, `or`, `not`, `xor`, `is_true`, `is_false`, `is_null`). |
| `0x47` | `OP_VEC_STR_PRED` | 10 | Vector string predicates over 16B German-style `StringView` (`eq`, `starts_with`, `ends_with`, `contains`, `regex`, etc.). |
| `0x48` | `OP_VEC_MATH_ARITH` | 16 | Exact 0-ULP arithmetic (`add`, `sub`, `mul`, `div`, `mod`, `fma`, `abs`, `sqrt`, `min`, `max`, `clamp`, casts). |
| `0x49` | `OP_VEC_MATH_EXP_LOG` | 14 | SIMD exponential/logarithmic math (`exp`, `exp2`, `log`, `log2`, `log10`, `pow`, `cbrt`, `hypot`, `erf`, `lgamma`). |
| `0x4A` | `OP_VEC_MATH_TRIG_HYP` | 14 | SIMD trigonometric & hyperbolic functions (`sin`, `cos`, `tan`, `asin`, `acos`, `atan`, `atan2`, `sinh`, `cosh`, `tanh`). |
| `0x4B` | `OP_VEC_MATH_ACT` | 6 | ML activation functions (`relu`, `sigmoid`, `gelu`, `silu`, `softplus`, `leaky_relu`). |
| `0x4C` | `OP_VEC_INT_BITWISE` | 14 | Vector integer bitwise, shifts, `popcnt`, `clz`, `ctz`, and bit-field ops. |
| `0x4D` | `OP_VEC_TERNARY` | 10 | Masked 3-input fused operations (`fma`, `lerp`, `clamp`, `select`). |
| `0x4E` | `OP_VEC_BLEND` | 4 | Kleene-masked conditional vector blend (`cond ? a : b`). |
| `0x4F` | `OP_COALESCE` | 1 | Replace `NULL` lanes with fallback vector or scalar value. |
| `0x50` | `OP_VEC_INIT` | 14 | Allocate/fill typed vector in `scratch_ws` (`fill`, `iota`, `zeros`, `ones`, etc.). |
| `0x51` | `OP_VEC_POINT` | 4 | Point element read/write (`vec_get`, `vec_set`, `vec_len`). |
| `0x52` | `OP_VEC_REDUCE` | 12 | Deterministic pairwise tree-sum / `min` / `max` / `argmin` / `argmax` / `count` / `mean` / `l1_norm` / `l2_norm_sq` / `any_true` / `all_true` / subop `11` `sum_i64_chk` (128-bit checked `DECIMAL64` sum). |
| `0x53` | `OP_TOP_K` | 4 | Deterministic lowest-ID-tie-broken Top-$K$ / Bottom-$K$ selection. |
| `0x54` | `OP_INDEX_SCAN` | 7 | Section 2.6 secondary index lookup (Permutation, ZoneMap, InvertedBitSet, MPHF, Trigram, Temporal). |
| `0x55` | `OP_MAP_KEYS_TO_DENSE` | 5 | Resolve external business keys (`String`/`UUID`/`INT64`) to domain dense IDs. |
| `0x56` | `OP_MAP_DENSE_TO_KEYS` | 3 | Resolve domain dense IDs back to external keys. |
| `0x57` | `OP_COLLECT` | 5 | Materialize terminal query outputs (`frontier_ids`, `frontier_bitset`, `vec`, `scalar`, `table_col`) into caller `result_buf`. |
| `0x58` | `OP_VEC_DECIMAL_ALU` | 16 | Vectorized exact `DECIMAL64` checked arithmetic, 128-bit `mul_div_r`/`mul_div_v`, rescaling, bounds, and `f64` conversions (`.mask`, `.scalar`, morsel-body safe; see [DECIMAL64 Specification](decimal64.md)). |

### Pillar 5 — Multi-Lane Bit-Sliced, Lane-State Slabs & Vector AI (`0x60`–`0x6F`, 14 opcodes)

| Hex | Mnemonic | Subops | Summary |
| :--- | :--- | :---: | :--- |
| `0x60` | `OP_LANE_INIT_SEEDS` | 2 | Seed 8/16/32/64-lane bit-sliced frontier from distinct seed nodes. |
| `0x61` | `OP_LANE_INIT_GROUPS` | 1 | Seed multi-lane frontier from `(node_id, lane_idx)` group pairs. |
| `0x63` | `OP_LANE_WALK` | 10 | Single-pass bit-sliced CSR/CSC/COO walk (1-hop & fixpoint, optional counterfactual edge masks). |
| `0x64` | `OP_LANE_BITWISE` | 4 | Bit-sliced lane algebra (`and`, `or`, `xor`, `and_not` / deny pruning). |
| `0x65` | `OP_LANE_FILTER_QUORUM` | 3 | Filter nodes meeting `popcount(lanes[u] & req_mask) >= min_quorum` into 1-bit frontier. |
| `0x66` | `OP_LANE_REDUCE_AND` | 1 | Bitwise AND across all domain nodes (global reachability / island detection). |
| `0x67` | `OP_LANE_REDUCE_ATTR` | 4 | Per-lane attribute reduction (`sum`, `min`, `max`, `count`). |
| `0x69` | `OP_VECTOR_ANN_SEARCH` | 2 | Section 2.6 Vamana ANN quantized beam search (`BQ1`/`SQ8`/`FP16`) into ordered list or fused multi-lane frontier. |
| `0x6A` | `OP_VECTOR_RERANK` | 8 | Exact SIMD `Float32` similarity reranking (`L2`, `COSINE`, `DOT`) over active frontier. |
| `0x6B` | `OP_LANE_STATE_INIT` | 6 | Initialize cache-line-capped 2D AoS multi-lane numeric state slab (`f32`/`f64`, $\le 64$ B/node). |
| `0x6C` | `OP_LANE_STATE_WALK` | 10 | Multi-lane state-propagating graph walk (e.g., batched shortest paths / multi-source scores). |
| `0x6D` | `OP_LANE_STATE_OP` | 5 | Elementwise arithmetic and blending across lane-state slabs. |
| `0x6E` | `OP_LANE_STATE_REDUCE` | 7 | Reduce across lanes or across nodes of a lane-state slab (`sum`, `min`, `max`, `argmin`, `argmax`). |
| `0x6F` | `OP_VECTOR_POOL` | 4 | GNN neighbor feature pooling (`sum`, `mean`, `max`, `weighted_sum`) over `[N, D]` embedding columns. |

### Extension Guard (`0xFF`, 1 opcode)

| Hex | Mnemonic | Subops | Summary |
| :--- | :--- | :---: | :--- |
| `0xFF` | `OP_EXTENSION_PAYLOAD` | 1 | Mandatory Word-2 guard byte for `FLAG_EXTENDED` (`0x8`) 128-bit literal loads; branching to `0xFF` fails validation. |

---

## 5. `ImpAsm` v0.11 Text Assembly (`.impas`) & Dual `ICTX` v2 Verification

`ImpAsm` v0.11 enforces typed bank tokens (`R0..R15`, `F0..F15`, `V0..V15`, `MF0..MF7`, `M0..M7`), dot-qualified subop/modifier suffixes (`MNEMONIC[.subop][.accum][.scalar][.mask][.ext]`), and declarative `.data` fixture directives (zero mock opcodes in `.code`):

```impas
; {EXPECT: STATUS = IMPULSE_VM_OK}
; {EXPECT: R0 = 42}

.code
  LOAD_CONST.i64.ext R0, 42
  MOV.r              R1, R0
  HALT
```

### Dual `ICTX` v2 Canonical State Digest

Every compliant runtime (`impulse-cpp` `-O3`/`-O0`, `impulse-graph-java`, `impulse-ocaml`) computes `impulse_vm_ictx_v2_t` after execution:

* **`logical_hash` (`XXH3-64`, 64-bit)**: Hashes exit status, `pc`, `vm_flags`, `r_valid_mask`, `r_type_word`, canonicalized scalar registers `R0..R15`, sorted logical node sets of active frontiers `F0..F15` (independent of Tier-0/1/2 layout), canonical vector values `V0..V15`, and terminal `OP_COLLECT` outputs. Must be **100% bit-identical** across all 4 engines and geometry profiles `P0..P3`.
* **`physical_hash` (`XXH3-64`, 64-bit)**: Includes exact register window pointers, fuel (`gas_remaining`), and physical tier metadata to detect subtle cross-engine state drift under identical geometry profiles.

For the four-way verification harness and differential fuzzing suite, see **[Polyglot Validation & Testing](../../contributing/polyglot-validation.md)**.
