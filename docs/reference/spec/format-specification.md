# Formal Specification: Impulse-Graph C-ABI Binary Snapshot Format

* **Specification Version**: `0.11.0` (`0x000B`, backward-compatible reader for `v0.9.0` / `0x0009` and `v0.10.0` / `0x000A`)
* **Document Status**: Standard Reference Specification
* **Byte Order**: Little-Endian (`LE`, IEEE 754 & x86-64 / ARM64 Native)
* **Memory Alignment**: 128-Byte SIMD / GPU Boundary (`(len + 127) & ~127`) & 4KB OS Page Boundary (`(offset + 4095) & ~4095`)
* **Integrity Validation**: SHA-256 Checksum (32 Bytes, calculated over payload) & Ed25519 Cryptographic Signature Block

---

## 1. Specification Overview & Modular Design Principles

This document defines the formal binary protocol specification for the **Impulse-Graph C-ABI Binary Snapshot Format (Version 0.11.0)**.

The format is organized into **4KB OS page-aligned physical blocks**, structured to support **single-pass S3/cloud streaming uploads**, **$O(1)$ zero-copy `mmap` range loading**, and **AVX-512 / GPU SIMD vectorization**.

### Physical File Layout Overview

```text
┌───────────────────────────────────────────────────────────────────────────────────┐
│ SECTION 1: Snapshot Header (4KB Page 0, Offset 0x0000)                            │
│   ├── Magic ("IMPS"), Version (0x000B), DataOffset (4096)                         │
│   └── GlobalRequiredFeatures, SnapshotUUID, HeaderChecksum, IndexCount            │
├───────────────────────────────────────────────────────────────────────────────────┤
│ SECTION 2: Catalog & Directory Table (4KB Page 1, Offset 0x1000)                  │
│   ├── 1. String Table (Shared Null-Terminated UTF-8 String Pool Blob)             │
│   ├── 2. Domain Catalog Table (Fixed 32B Entries + 44B Node Attr Descriptors)     │
│   ├── 3. Sorted Relation Directory Table (Fixed 192B Entries in v0.11 + 44B Attr) │
│   └── 4. Secondary Index Directory Table (Fixed 64B Index Descriptors)            │
├───────────────────────────────────────────────────────────────────────────────────┤
│ NODE DOMAIN BLOCKS [OPTIONAL, 4KB Aligned]                                        │
│   ├── Node Validity Bitmaps (128B Aligned, Nullable Domain Attributes)            │
│   ├── Node Fixed-width SoA Attribute Arrays (128B Aligned, K = NodeCount)         │
│   └── Node Var-length Attribute Offsets & Data Blobs (128B Aligned)               │
├───────────────────────────────────────────────────────────────────────────────────┤
│ RELATION BLOCKS [4KB Aligned]                                                     │
│   ├── csrRowOffsets / csrColumnIndices (Optional Forward CSR, 128B Aligned)       │
│   ├── cscRowOffsets / cscColumnIndices (Optional Reverse CSC, 128B Aligned)       │
│   ├── cooSrc / cooTgt / cooEdgeId (Optional Dedicated COO in v0.11, 128B Aligned) │
│   ├── Edge Fixed-width SoA Attribute Arrays (128B Aligned, K = EdgeCount)         │
│   └── Edge Var-length Attribute Offsets & Data Blobs (128B Aligned)               │
├───────────────────────────────────────────────────────────────────────────────────┤
│ SECTION 4: SECONDARY INDEX & KEY CATALOG BLOCKS [OPTIONAL, 128B Aligned]          │
│   ├── Minimal Perfect Hash (MPHF), Permutation, Zone Map, Inverted, Trigram       │
│   └── Embedded Vamana ANN Index (IMP_INDEX_VAMANA_ANN = 0x08)                     │
├───────────────────────────────────────────────────────────────────────────────────┤
│ FOOTER BLOCK [EOF, 4KB Aligned]                                                   │
│   ├── Unified UTF-8 Key/Value Custom Metadata Stream (Unlimited multi-map)        │
│   ├── Final Catalog & Relation Directory Table Copy (S3 Cloud Range Reader Copy)  │
│   ├── SHA-256 Payload Checksum & Ed25519 Cryptographic Signature Block            │
│   └── 16-Byte Footer Trailer (footer_length [u64] + version [u32] + "IMPS" [u32]) │
└───────────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Section 1: Snapshot Header Layout (Fixed 4KB Page 0 Baseline)

The snapshot header occupies byte offset `0x00000000` (Page 0). It contains a **66-byte active baseline** inside a fixed 4096-byte page (`DataOffset = 4096`).

### Header Byte Offset Table

| Byte Offset | Field Name | C-ABI Type | Size | Default / Constant | Description |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `0x0000` – `0x0003` | `Magic` | `uint32_t` | 4 Bytes | `0x494D5053` (`"IMPS"`) | Magic constant identifying an Impulse-Graph binary snapshot file. |
| `0x0004` – `0x0005` | `Version` | `uint16_t` | 2 Bytes | `0x000B` (`11`) | Protocol specification version (`0x000B` = v0.11.0; readers also support `0x000A` and `0x0009`). |
| `0x0006` – `0x0009` | `DataOffset` | `uint32_t` | 4 Bytes | `4096` (`0x00001000`) | Fixed constant (`4096`). Section 2 always starts at byte 4096 (Page 1). |
| `0x000A` – `0x000B` | `DomainCount` | `uint16_t` | 2 Bytes | Variable | Total number of node domains in the catalog (up to 65,536). |
| `0x000C` – `0x000D` | `RelationCount` | `uint16_t` | 2 Bytes | Variable | Total number of relations in the matrix (up to 65,536). |
| `0x000E` – `0x0015` | `TimestampMs` | `uint64_t` | 8 Bytes | Epoch Milliseconds | Unix epoch timestamp (milliseconds) when snapshot was created. |
| `0x0016` – `0x001D` | `GlobalRequiredFeatures` | `uint64_t` | 8 Bytes | Bitmask | **Global Feature-in-Use Bitmask** (64-bit feature flags). |
| `0x001E` – `0x0025` | `FooterDirectoryOffset` | `uint64_t` | 8 Bytes | Absolute File Offset | File offset to Footer Directory Table (`0` if Page 1 directory is used). |
| `0x0026` – `0x002D` | `FooterDirectoryBytes` | `uint64_t` | 8 Bytes | Byte Size | Byte size of Footer Directory Table (`0` if omitted). |
| `0x002E` – `0x003D` | `SnapshotUUID` | `uint8_t[16]` | 16 Bytes | Random Binary UUID | Unique 128-bit Binary UUID for this snapshot build artifact. |
| `0x003E` – `0x003F` | `HeaderChecksum` | `uint16_t` | 2 Bytes | CRC-16-CCITT | Fast CRC-16 checksum calculated over bytes `0x0000..0x003D`. |
| `0x0040` – `0x0041` | `IndexCount` | `uint16_t` | 2 Bytes | Variable | Total number of secondary indices in Section 2.6 (up to 65,536). |
| `0x0042` – `0x0FFF` | `ReservedPadding` | `uint8_t[4030]` | 4030 Bytes | `0x00 ...` | **Reserved Header Expansion Padding** (Aligns Header to 4KB boundary). |

---

## 3. Section 2: Catalog, String Table & Directory Table Layout

Begins at byte offset `DataOffset` (byte 4096). Contains the **Shared String Table**, node domain definitions (with inline node attribute descriptors), the **Relation Directory Table** (with inline edge attribute descriptors), and the **Secondary Index Directory Table**.

### 3.1 Shared String Table (String Pool Heap)

Begins at byte offset `DataOffset` (4096):

* `StringTableBytes` (`uint32_t`, 4B): Total byte size of string pool blob.
* `StringPool` (`byte[StringTableBytes]`): Contiguous null-terminated UTF-8 byte stream starting with `\0` at offset `0`.
    * String offset `0` corresponds to empty string `""`.
    * All domain names, relation names, and attribute names store a 32-bit `name_offset` pointing directly to their null-terminated UTF-8 byte stream in this pool.

### 3.2 Domain Catalog Table (Fixed 32 Bytes per Domain + Inline Attribute Descriptors)

Begins immediately after String Table, aligned to a 128-byte boundary. Contains `DomainCount` domain entries. Each **32-byte** `DomainCatalogEntry` is followed immediately by `AttrCount` fixed **44-byte** `AttributeDescriptor` entries (defined in §3.4) describing the Structure-of-Arrays (SoA) node attributes belonging to that domain:

| Byte Offset | Field Name | C-ABI Type | Size | Description |
| :--- | :--- | :--- | :--- | :--- |
| `0x0000` – `0x0001` | `DomainID` | `uint16_t` | 2 Bytes | Zero-indexed domain identifier (`0`..`DomainCount - 1`). |
| `0x0002` | `KeyType` | `uint8_t` | 1 Byte | Domain key primitive type enum (`0x01` = INT8..`0x0C` = UUID128). |
| `0x0003` | `DenseIdWidth` | `uint8_t` | 1 Byte | **v0.11**: Per-domain dense ID width $\in \{2, 4, 8\}$ (`0` falls back to `RelationDirectoryEntry.NodeIDWidth` for v0.10 compatibility). |
| `0x0004` – `0x0007` | `NameOffset` | `uint32_t` | 4 Bytes | 0-indexed byte offset into String Table (points to null-terminated string, e.g., `"User\0"`). |
| `0x0008` – `0x000F` | `NodeCount` | `uint64_t` | 8 Bytes | Total number of nodes $N$ in this domain. |
| `0x0010` – `0x0011` | `AttrCount` | `uint16_t` | 2 Bytes | Number of node attributes defined for this domain (`0`..`65,535`). Followed inline by `AttrCount × 44B` `AttributeDescriptor` records. |
| `0x0012` – `0x0013` | `KeyAttrIndex` | `uint16_t` | 2 Bytes | 0-indexed domain attribute index holding the primary key column (`0`..`AttrCount - 1`), or `0xFFFF` if no external key attribute column is stored. |
| `0x0014` – `0x001F` | `Reserved2` | `uint8_t[12]` | 12 Bytes | `0x00` reserved expansion padding (pads `DomainCatalogEntry` to 32 bytes). |

#### 3.2.1 Legacy `v0.9.0` (`0x0009`) Domain Catalog Backwards Compatibility

When opening a legacy `v0.9.0` snapshot (`Header.Version == 0x0009`), each entry in Section 2.2 consists only of the first **16 bytes** (`DomainID` through `NodeCount`, with byte `0x0003` reserved as `0x00`) and zero inline `AttributeDescriptor` records. Compliant multi-version readers synthesize `AttrCount = 0` and `KeyAttrIndex = 0xFFFF` when parsing `0x0009` domain catalog entries.

### 3.3 Relation Directory Table (192 Bytes in v0.11 / 128 Bytes in v0.9–v0.10 + Inline Attribute Descriptors)

Begins immediately after the Domain Catalog Table (and all inline domain `AttributeDescriptor` records), aligned to a 128-byte boundary. Contains `RelationCount` relation descriptors, **sorted primary by `SrcDomainID` and secondary by `TgtDomainID`**:

| Byte Offset | Field Name | C-ABI Type | Size | Description |
| :--- | :--- | :--- | :--- | :--- |
| `0x0000` – `0x0001` | `RelationID` | `uint16_t` | 2 Bytes | Zero-indexed relation identifier (`0`..`RelationCount - 1`). |
| `0x0002` – `0x0003` | `SrcDomainID` | `uint16_t` | 2 Bytes | Domain ID of source nodes. |
| `0x0004` – `0x0005` | `TgtDomainID` | `uint16_t` | 2 Bytes | Domain ID of target nodes. |
| `0x0006` | `EncodingID` | `uint8_t` | 1 Byte | Topology encoding enum (`0x00` = `ENCODING_RAW`, `0x01` = `ZSTD`). |
| `0x0007` | `NodeIDWidth` | `uint8_t` | 1 Byte | Byte width of target node IDs (`0x02` = `uint16_t`, `0x04` = `uint32_t`, `0x08` = `uint64_t`). |
| `0x0008` | `EdgeIndexWidth` | `uint8_t` | 1 Byte | Byte width of CSR row offsets (`0x04` = `uint32_t`, `0x08` = `uint64_t`). |
| `0x0009` – `0x000B` | `Reserved1` | `uint8_t[3]` | 3 Bytes | `0x00` alignment padding. |
| `0x000C` – `0x000F` | `NameOffset` | `uint32_t` | 4 Bytes | 0-indexed byte offset into String Table (points to null-terminated string, e.g., `"FOLLOWS\0"`). |
| `0x0010` – `0x0017` | `NodeCount` | `uint64_t` | 8 Bytes | Number of source nodes ($N$) in relation matrix. |
| `0x0018` – `0x001F` | `EdgeCount` | `uint64_t` | 8 Bytes | Total number of directed edges ($E$) in relation matrix. |
| `0x0020` – `0x0027` | `SectionFeatures` | `uint64_t` | 8 Bytes | Per-relation feature bitmask (bit 0 = CSC, bit 1 = weighted, bit 2 = virtual, bits 3..4 = multiplicity, bit 8 = COO, bit 9 = COO edge IDs). |
| `0x0028` – `0x002F` | `CsrRowOffOffset` | `uint64_t` | 8 Bytes | Absolute file offset to `csrRowOffsets` array (128B aligned; `0` if omitted, Virtual, or `M:1`/`1:1`). |
| `0x0030` – `0x0037` | `CsrRowOffBytes` | `uint64_t` | 8 Bytes | Byte size of `csrRowOffsets` array ($= (N + 1) \times \text{EdgeIndexWidth}$; `0` if omitted, Virtual, or `M:1`/`1:1`). |
| `0x0038` – `0x003F` | `CsrColIdxOffset` | `uint64_t` | 8 Bytes | Absolute file offset to `csrColumnIndices` array (128B aligned; `0` if omitted or Virtual). |
| `0x0040` – `0x0047` | `CsrColIdxBytes` | `uint64_t` | 8 Bytes | Byte size of `csrColumnIndices` array ($= E \times \text{NodeIDWidth}$; `0` if omitted or Virtual). |
| `0x0048` – `0x004F` | `CscRowOffOffset` | `uint64_t` | 8 Bytes | Absolute file offset to optional `cscRowOffsets` array (`0` if omitted, Virtual, or `1:M`/`1:1`). |
| `0x0050` – `0x0057` | `CscRowOffBytes` | `uint64_t` | 8 Bytes | Byte size of `cscRowOffsets` array (`0` if omitted, Virtual, or `1:M`/`1:1`). |
| `0x0058` – `0x005F` | `CscColIdxOffset` | `uint64_t` | 8 Bytes | Absolute file offset to optional `cscColumnIndices` array (`0` if omitted or Virtual). |
| `0x0060` – `0x0067` | `CscColIdxBytes` | `uint64_t` | 8 Bytes | Byte size of `cscColumnIndices` array (`0` if omitted or Virtual). |
| `0x0068` – `0x0069` | `AttrCount` | `uint16_t` | 2 Bytes | Number of edge attributes defined for this relation (`0` if Virtual). |
| `0x006A` – `0x007F` | `Reserved2` | `uint8_t[22]` | 22 Bytes | Zero-filled (or inline virtual super-relation payload when `IMP_REL_FEATURE_VIRTUAL` is set). |

#### 3.3.1 Format v0.11 (`0x000B`) Extensions: Domain `DenseIdWidth` & 192-Byte Relation Directory Entry (COO)

In `.imps` **v0.11 (`header.version == 0x000B`)**:

1. **Per-Domain Dense ID Width (`DomainCatalogEntry` byte `0x03`, 32B unchanged)**:
    * Byte `0x03` (`Reserved1` in v0.10) is `uint8_t DenseIdWidth` $\in \{2, 4, 8\}$ (`0` falls back to `RelationDirectoryEntry.NodeIDWidth` for v0.10 compatibility).
    * Every topology array inherits its element width strictly from its domain: `csr_col_idx` and `coo_tgt` use `tgt_domain.DenseIdWidth`; `csc_col_idx` and `coo_src` use `src_domain.DenseIdWidth`.
2. **192-Byte `RelationDirectoryEntry` (`impulse_relation_directory_entry_v0_11_t`)**:
    * Bytes `0x00..0x7F` (128 bytes) are bitwise identical to v0.10.
    * Bytes `0x80..0xBF` (64 bytes) append the dedicated 128B-aligned COO descriptor block:

| Byte Offset | Field Name | C-ABI Type | Size | Description |
| :--- | :--- | :--- | :--- | :--- |
| `0x0080` – `0x0087` | `CooSrcOffset` | `uint64_t` | 8 Bytes | 128B-aligned absolute file offset to COO source node ID array (`0` if COO absent). |
| `0x0088` – `0x008F` | `CooSrcBytes` | `uint64_t` | 8 Bytes | Byte size (`EdgeCount * src_domain.DenseIdWidth`). |
| `0x0090` – `0x0097` | `CooTgtOffset` | `uint64_t` | 8 Bytes | 128B-aligned absolute file offset to COO target node ID array (`0` if COO absent). |
| `0x0098` – `0x009F` | `CooTgtBytes` | `uint64_t` | 8 Bytes | Byte size (`EdgeCount * tgt_domain.DenseIdWidth`). |
| `0x00A0` – `0x00A7` | `CooEdgeIdOffset` | `uint64_t` | 8 Bytes | Optional 128B-aligned offset to COO canonical edge IDs (`0` $\Rightarrow$ identity $e = i$). |
| `0x00A8` – `0x00AF` | `CooEdgeIdBytes` | `uint64_t` | 8 Bytes | Byte size (`0` when identity, else `EdgeCount * EdgeIndexWidth`). |
| `0x00B0` | `CooOrder` | `uint8_t` | 1 Byte | `0=UNSORTED`, `1=SRC`, `2=SRC_TGT`, `3=TGT`, `4=TGT_SRC`. |
| `0x00B1` – `0x00BF` | `Reserved3` | `uint8_t[15]` | 15 Bytes | Zero-filled (`0x00`). |

3. **Relaxed Topology Presence Rule**: A non-virtual v0.11 relation with `EdgeCount > 0` MUST include at least one physical layout (`has_csr || has_csc || has_coo`). CSR is no longer mandatory when COO or CSC is present.
4. **Backward Compatibility**: v0.11 writers emit `header.version = 0x000B` (192B relation entries). Readers MUST dispatch on `header.version` to read v0.9 (`0x0009`, 128B), v0.10 (`0x000A`, 128B), and v0.11 (`0x000B`, 192B) seamlessly.

#### 3.3.2 Virtual Super-Relation C-ABI Payload (`Reserved2` Overload & Overflow Rules)

When `IMP_REL_FEATURE_VIRTUAL` (`Bit 2`) is enabled in `SectionFeatures`:

* **Inline Fast Path ($1 \le \text{component\_count} \le 10$)**: Bytes `0x006A` – `0x007F` (22 bytes) in the `RelationDirectoryEntry` store the constituent relation payload directly inside the entry:

```c
struct ImpulseVirtualRelationPayload {
    uint16_t component_count;    // Number of constituent physical relation IDs (1 <= C <= 10)
    uint16_t component_ids[10];  // Inline array of constituent physical RelationIDs (padded with 0x0000)
};
```

* **Overflow Extended Path ($\text{component\_count} > 10$, up to 65,536)**:
    1. `component_ids[0]` is set to `0xFFFF` (Overflow Sentinel Flag).
    2. `CsrColIdxOffset` (`uint64_t`) stores a 128B-aligned absolute file offset to an off-heap array of `uint16_t component_ids[component_count]`.
    3. `CsrColIdxBytes` stores the byte size ($= \text{component\_count} \times 2$).
* **Maximum Theoretical Capacity**: Up to **65,536 physical relations** per virtual super-relation.

#### 3.3.3 Per-Relation Feature Bitmask (`SectionFeatures` 64-bit Layout)

```c
#define IMP_REL_FEATURE_CSC          (1ULL << 0) // Bit 0: CSC Transpose Index Present
#define IMP_REL_FEATURE_WEIGHTED     (1ULL << 1) // Bit 1: Edge Weights Present
#define IMP_REL_FEATURE_VIRTUAL      (1ULL << 2) // Bit 2: Virtual Super-Relation (No physical arrays on disk)
#define IMP_REL_FEATURE_HAS_COO      (1ULL << 8) // Bit 8: COO Edge-List Present (Spec v0.11.0+)
#define IMP_REL_FEATURE_COO_EDGE_IDS (1ULL << 9) // Bit 9: Explicit COO Canonical Edge ID Array Present (Spec v0.11.0+)

// Multiplicity Bitmask (Bits 3..4)
#define IMP_REL_CARDINALITY_MASK     (3ULL << 3) // Bitmask for relation multiplicity (Bits 3..4)
#define IMP_REL_CARDINALITY_M_N      (0ULL << 3) // Many-to-Many (Default full CSR/CSC layout)
#define IMP_REL_CARDINALITY_M_1      (1ULL << 3) // Many-to-One  (Flat target array, CsrRowOffBytes = 0)
#define IMP_REL_CARDINALITY_1_M      (2ULL << 3) // One-to-Many  (Forward CSR, reverse flat CSC array)
#define IMP_REL_CARDINALITY_1_1      (3ULL << 3) // One-to-One   (Flat bi-directional direct arrays)
```

---

### 3.4 Attribute Descriptor Structure (Fixed 44 Bytes)

Every node domain attribute (following a `DomainCatalogEntry` in §3.2) and edge relation attribute (following a `RelationDirectoryEntry` in §3.3) is defined by an identical fixed **44-byte** POD struct (`impulse_attribute_descriptor_v0_10_t`).

* **Node Domain Attributes**: Element cardinality is strictly $K = \text{DomainCatalogEntry.NodeCount}$.
* **Edge Relation Attributes**: Element cardinality is strictly $K = \text{RelationDirectoryEntry.EdgeCount}$.

| Byte Offset | Field Name | C-ABI Type | Size | Description |
| :--- | :--- | :--- | :--- | :--- |
| `0x0000` – `0x0003` | `NameOffset` | `uint32_t` | 4 Bytes | 0-indexed byte offset into String Table (points to null-terminated string, e.g., `"weight\0"`). |
| `0x0004` | `TypeCode` | `uint8_t` | 1 Byte | Base Primitive Type (`Bits 0..6`) + `0x80` Nullability Flag (`Bit 7`). |
| `0x0005` | `Reserved1` | `uint8_t` | 1 Byte | `0x00` alignment padding. |
| `0x0006` – `0x0007` | `Reserved2` | `uint16_t` | 2 Bytes | `0x00` alignment padding. |
| `0x0008` – `0x000B` | `Dimension` | `uint32_t` | 4 Bytes | Element dimension $D$ ($1$ for scalar, $D \ge 1$ for fixed vectors, $0$ for variable-length). |
| `0x000C` – `0x0013` | `DataOffset` | `uint64_t` | 8 Bytes | 128B-aligned absolute file offset to attribute data array / payload blob. |
| `0x0014` – `0x001B` | `DataBytes` | `uint64_t` | 8 Bytes | Total byte size of attribute data array / payload blob. |
| `0x001C` – `0x0023` | `OffsetsOffset` | `uint64_t` | 8 Bytes | 128B-aligned absolute file offset to `uint32_t offsets[]` array (`0` for fixed-width). |
| `0x0024` – `0x002B` | `OffsetsBytes` | `uint64_t` | 8 Bytes | Total byte size of `uint32_t offsets[]` array ($= (K + 1) \times 4$; `0` for fixed-width). |

---

### 3.5 Section 2.6: Secondary Index Directory Table (Fixed 64 Bytes per Index)

Begins immediately after Relation Directory Table, aligned to a 128-byte boundary. Contains `IndexCount` secondary index descriptors:

| Byte Offset | Field Name | C-ABI Type | Size | Description |
| :--- | :--- | :--- | :--- | :--- |
| `0x0000` – `0x0003` | `IndexID` | `uint32_t` | 4 Bytes | Zero-indexed secondary index identifier (`0`..`IndexCount - 1`). |
| `0x0004` – `0x0005` | `DomainID` | `uint16_t` | 2 Bytes | Target Node Domain ID. |
| `0x0006` – `0x0007` | `RelationID` | `uint16_t` | 2 Bytes | Target Relation ID (`0xFFFF` for Node Domain attributes). |
| `0x0008` – `0x0009` | `AttributeIndex` | `uint16_t` | 2 Bytes | 0-indexed Attribute index within target relation or node domain. |
| `0x000A` | `IndexType` | `uint8_t` | 1 Byte | Index Type enum (`0x01` = Permutation, `0x02` = ZoneMap, `0x03` = InvertedBitSet, `0x04` = MPHF, `0x05` = Trigram, `0x06` = DomainSplit, `0x07` = TemporalInterval, `0x08` = `IMP_INDEX_VAMANA_ANN`). |
| `0x000B` | `Reserved1` | `uint8_t` | 1 Byte | `0x00` alignment padding. |
| `0x000C` – `0x000F` | `NameOffset` | `uint32_t` | 4 Bytes | 0-indexed byte offset into String Table (e.g., `"idx_user_email\0"`). |
| `0x0010` – `0x0017` | `DataOffset` | `uint64_t` | 8 Bytes | Absolute 128B-aligned file offset to index data payload blob. |
| `0x0018` – `0x001F` | `DataBytes` | `uint64_t` | 8 Bytes | Total byte size of index data payload blob. |
| `0x0020` – `0x0027` | `PayloadFeatureMask` | `uint64_t` | 8 Bytes | Index Feature Bitmask (e.g., hash seed, metric/quantization flags for Vamana ANN). |
| `0x0028` – `0x003F` | `ReservedPadding` | `uint8_t[24]` | 24 Bytes | Reserved for future index engine parameters (`0x00`). |

---

## 4. Topology & Attribute Specification

### 4.1 Topology Mechanics & Multiplicity Optimizations

* **Many-to-Many (`IMP_REL_CARDINALITY_M_N`)**: Topology is standard CSR (`csrRowOffsets` + `csrColumnIndices`), optional CSC transpose, and/or optional v0.11 COO edge arrays.
* **Many-to-One (`IMP_REL_CARDINALITY_M_1`)**: Every source node has at most 1 target node. `csrRowOffsets` is omitted (`CsrRowOffBytes = 0`). `csrColumnIndices` becomes a flat direct array of length $N$ (`MAX_UINT` indicates no edge).
* **One-to-Many (`IMP_REL_CARDINALITY_1_M`)**: Forward CSR is standard (`csrRowOffsets` + `csrColumnIndices`). Reverse CSC transpose omits `cscRowOffsets` (`CscRowOffBytes = 0`), storing a flat direct source node ID array in `cscColumnIndices`.
* **One-to-One (`IMP_REL_CARDINALITY_1_1`)**: Both `csrRowOffsets` and `cscRowOffsets` are omitted. Forward and reverse traversals use flat direct arrays in $O(1)$ single-hop dereferences.
* **Virtual Super-Relations (`IMP_REL_FEATURE_VIRTUAL`)**: Contains no physical topology arrays. `ImpulseVM` expands traversals over `component_ids[0 .. component_count - 1]` and unions intermediate frontiers via `OP_SET_OP.union` (`0x22`).
* **Runtime Topology Inspection (`OP_HAS_TOPOLOGY`, `0x3A`)**: Because CSR, CSC, COO, and Key Catalogs are independently optional in `.imps` v0.11, `ImpulseVM` exposes `OP_HAS_TOPOLOGY` (`0x3A`) with subops to query presence of CSR, CSC, COO, key catalogs, and secondary indices without runtime traps.

### 4.2 Attribute Storage Architecture (Structure of Arrays)

Attributes are partitioned into fixed-length primitives, fixed-width vectors, and variable-length payloads stored in **Structure of Arrays (SoA)** layout.

#### Bitwise Nullability Flag & Base Type Mask

```c
#define IMPULSE_TYPE_MASK     0x7F  // Bits 0..6: Base Primitive Type (Up to 128 base types)
#define IMPULSE_NULLABLE_FLAG 0x80  // Bit 7: Nullability Flag (1 = Nullable with Validity Bitmap, 0 = Non-Null)

uint8_t base_type   = descriptor->type_code & IMPULSE_TYPE_MASK;
bool    is_nullable = (descriptor->type_code & IMPULSE_NULLABLE_FLAG) != 0;
```

* **Non-Nullable (`is_nullable == false`, Bit 7 = 0)**: Zero validity bitmap overhead. 100% of memory is allocated to contiguous data values.
* **Nullable (`is_nullable == true`, Bit 7 = 1)**: A 128-byte aligned **Validity Bitmap** (`uint64_t validity_bitmap[(K + 63) / 64]`) is placed at `DataOffset`, padded with `0x00` to the nearest 128-byte boundary so the data payload array begins strictly 128-byte aligned ($1\text{ bit per entity}$: `1` = valid, `0` = null).

#### Base Data Type Table (`0x01` .. `0x0E`)

| Base Code (`0x7F`) | Base Type Name | Non-Null Code | Nullable Code (`0x80`) | Dimension (`dim`) | Memory Layout |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `0x01` | `INT8` | `0x01` | `0x81` | $\ge 1$ | $1 \times \text{dim}$ Bytes (`int8_t` / `uint8_t`) |
| `0x02` | `INT16` | `0x02` | `0x82` | $\ge 1$ | $2 \times \text{dim}$ Bytes (`int16_t` / `uint16_t`) |
| `0x03` | `INT32` | `0x03` | `0x83` | $\ge 1$ | $4 \times \text{dim}$ Bytes (`int32_t` / `uint32_t`) |
| `0x04` | `INT64` | `0x04` | `0x84` | $\ge 1$ | $8 \times \text{dim}$ Bytes (`int64_t` / `uint64_t`) |
| `0x05` | `FLOAT16` | `0x05` | `0x85` | $\ge 1$ | $2 \times \text{dim}$ Bytes (bfloat16 / fp16) |
| `0x06` | `FLOAT32` | `0x06` | `0x86` | $\ge 1$ | $4 \times \text{dim}$ Bytes (IEEE 754 float, edge weights / embeddings) |
| `0x07` | `FLOAT64` | `0x07` | `0x87` | $\ge 1$ | $8 \times \text{dim}$ Bytes (IEEE 754 double) |
| `0x08` | `TIMESTAMP_MS` | `0x08` | `0x88` | $\ge 1$ | $8 \times \text{dim}$ Bytes (`uint64_t` epoch ms) |
| `0x09` | `TIMESTAMP_NS` | `0x09` | `0x89` | $\ge 1$ | $8 \times \text{dim}$ Bytes (`uint64_t` epoch ns) |
| `0x0A` | `FIXED_BYTES` | `0x0A` | `0x8A` | $\ge 1$ | $\text{dim}$ Bytes (`dim = 16` for UUID, `dim = 32` for SHA-256) |
| `0x0B` | `VAR_STRING` | `0x0B` | `0x8B` | Ignored (`0`) | Variable UTF-8 (`uint32_t offsets[]` + Data Blob) |
| `0x0C` | `VAR_BYTES` | `0x0C` | `0x8C` | Ignored (`0`) | Variable Binary (`uint32_t offsets[]` + Data Blob) |
| `0x0D` | `INTERVAL_SEC_32` | `0x0D` | `0x8D` | $\ge 1$ | 8 Bytes packed struct (`uint32_t start_sec`, `uint32_t duration_sec`) |
| `0x0E` | `INTERVAL_MS_64` | `0x0E` | `0x8E` | $\ge 1$ | 16 Bytes packed struct (`uint64_t start_ms`, `uint64_t duration_ms`) |

### 4.3 Detailed Physical Storage Rules for Attributes

1. **Fixed-Width Primitives & Vector Attributes ($D \ge 1$)**:
    * Edge attributes sit in the **Relation Block** immediately following topology arrays; Node attributes sit in **Node Domain Blocks**.
    * Data array begins at 128B-aligned `DataOffset`. Element $i$ ($0 \le i < K$) starts at byte offset $\text{DataOffset} + (i \times D \times \text{sizeof(BaseType)})$.
2. **Variable-Length String & Binary Attributes (`VAR_STRING` `0x0B`, `VAR_BYTES` `0x0C`)**:
    * `OffsetsOffset` (128B-aligned) holds `uint32_t offsets[K + 1]` with `offsets[0] = 0`.
    * `DataOffset` (128B-aligned) holds the concatenated UTF-8 or binary payload blob; element $i$ occupies `[offsets[i], offsets[i + 1])`.

---

## 5. Section 4: Key Catalogs & ID Mappings

Section 4 stores the off-heap index structures required to resolve external business keys (Strings, UUIDs, Integers) to internal dense `0 .. N_d - 1` Node IDs, and vice-versa, in $O(1)$ or $O(\log N)$ without heap allocations.

### 5.1 Dense ID to Key Resolution ($O(1)$ Array Lookup via `KeyAttrIndex`)

External keys are stored as a standard **Node Domain Attribute** referenced by `DomainCatalogEntry.KeyAttrIndex` (`0 .. AttrCount - 1`, or `0xFFFF` if dense ID is the identity key):

* Fixed-width keys (e.g., `INT64`): dense ID directly indexes `DomainAttributes[KeyAttrIndex].data_ptr`.
* Variable-length keys (e.g., `VAR_STRING`, `UUID128`): dense ID indexes `offsets_ptr` to slice into `data_ptr`.

### 5.2 Key to Dense ID Resolution ($O(1)$ / $O(\log N)$ Reverse Index)

Requires a **Secondary Index Directory Entry** targeting the Node Domain (`RelationID = 0xFFFF`, `AttributeIndex = DomainCatalogEntry.KeyAttrIndex`):

* **Variable-Length Strings & UUIDs (`VAR_STRING`, `UUID128`)**: `IMP_INDEX_MINIMAL_PERFECT_HASH` (`0x04`), $O(1)$ lookup with $\approx 2$–$3$ bits/key overhead.
* **Fixed-Width Integers (`INT32`, `INT64`)**: `IMP_INDEX_PERMUTATION` (`0x01`) or sorted array, $O(\log N)$ binary search.

---

## 6. Footer Block & S3 Streaming Upload Specification

For unseekable S3/GCS single-pass multi-part uploads, signatures, SHA-256 digests, and catalog directories are serialized into the **Footer Block at EOF**.

Every compliant `.imps` v0.11.0 snapshot MUST terminate with a 16-byte footer trailer at EOF:

```c
typedef struct impulse_footer_trailer {
    uint64_t footer_length;    // 8 Bytes: Byte size of Footer Block
    uint32_t spec_version;     // 4 Bytes: Protocol version (0x000B for v0.11.0)
    uint32_t footer_magic;     // 4 Bytes: "IMPS" (0x494D5053)
} impulse_footer_trailer_t;    // Exactly 16 Bytes at EOF
```

---

## 7. Hardware Alignment & C-ABI Macros

```c
// 128-Byte Alignment for AVX-512 SIMD & GPU Warp Coalescing
#define IMPULSE_ALIGN_128(offset) (((offset) + 127ULL) & ~127ULL)

// 4KB Page Alignment for OS Virtual Memory Area (VMA) Isolation
#define IMPULSE_ALIGN_4K(offset)  (((offset) + 4095ULL) & ~4095ULL)
```
