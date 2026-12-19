---
name: convert-my-graph-to-imps
description: Step-by-step instructions for an AI coding agent (Claude Code, Cursor, Antigravity, GitHub Copilot, Codex) to convert a user's existing research graph (TSV, CSV, Parquet, NetworkX, SciPy, PyTorch Geometric HeteroData, Matrix Market, or Neo4j export) into a validated Impulse Graph (.imps) snapshot and verify bit-exact parity.
url: https://www.impulsegraph.org/research/convert-my-graph.md
---

# Convert a Research Graph to an Impulse Graph (`.imps`) Snapshot

You are helping a researcher convert their existing graph dataset into a read-only, 128-byte-aligned **Impulse Graph** (`.imps`) binary snapshot, run a representative native traversal, and verify **bit-exact parity** against their existing stack (`NetworkX`, `SciPy`, `PyTorch Geometric`, or `Neo4j` export).

Follow these four steps strictly.

---

## Core Rules (Do Not Violate)

1. **Per-Domain Dense IDs (`0 .. N_d - 1`)**: Every entity type (`Disease`, `Gene`, `Compound`, `Substation`, `Process`) has its own independent 0-indexed dense ID space. **Never** flatten heterogeneous entity types into one synthetic global ID space unless the user's graph is genuinely single-type.
2. **Always Enable Reverse CSC (`include_csc=True`)**: Build both forward CSR and reverse CSC so both `.out("REL")` and `.in_("REL")` work natively.
3. **Zero Client-Side Graph Loops**: Never step across neighbors in Python `for` loops. Run all multi-hop hops, fixpoints, and 64-lane sweeps through `snap.domain(...).from_key(...).out(...).in_(...).repeat_until_stable(...)` or `snap.domain(...).multi_lane()...`.
4. **Immutable Snapshot Model**: Do not generate `CREATE`/`MERGE` mutation queries. Compile once to `.imps`, mount read-only via `Snapshot(...)`.
5. **Verify Bit-Exact Parity**: Always assert that the `.imps` query output matches the user's existing baseline (`set(...) == set(...)`) on at least one concrete multi-hop query.

---

## Step 1: Inspect the User's Data & Environment

1. Check whether `impulse-graph` is installed:
   ```bash
   python3 -c "import impulse_graph; print(impulse_graph.__version__)"
   ```
   If missing, install it:
   ```bash
   pip install impulse-graph
   ```
2. Inspect the user's target files/directory and identify:
    - Input format: TSV/CSV edge lists, Apache Parquet, `.mtx` (Matrix Market), `NetworkX` (`.graphml`/`.gpickle`/`.edgelist`), `PyTorch Geometric` (`HeteroData` / `Data` / `.pt`), `SciPy` `.npz`, `OSMnx` `.graphml`, or `MATPOWER`/`ACTIVSg` bus-branch tables.
    - Node domains (entity types) and their key columns (e.g. `DOID:10652`, `HGNC` symbol, `bus_id`, `pid`).
    - Directed relations `(src_domain, rel_name, tgt_domain)` and approximate edge count.

---

## Step 2: Compile the `.imps` Snapshot

Choose **Path A** (in-memory Python, fastest for `< 5M` edges) or **Path B** (streaming CLI, required for `>= 5M` edges or multi-column Parquet/TSV attributes & `[N, D]` float32 embeddings).

### Path A: Direct Python Compilation (`< 5M` edges, no `manifest.json` needed)

#### A1. Heterogeneous Multi-Domain KG (TSV / CSV / Pandas / Polars / PrimeKG / Hetionet / Provenance / Coupled Grid)

`Writer.from_hetero_edgelists` automatically creates per-domain string key catalogs + sorted permutation indexes (enabling $O(\log N)$ zero-copy `.from_key()` and `.to_key_list()`) and builds named CSR + reverse CSC arrays:

```python
import pandas as pd
from impulse_graph import Writer

# Map (src_domain, rel_name, tgt_domain) -> DataFrame (cols: src/dst or first 2 cols) or list of (src, dst)
Writer.from_hetero_edgelists(
    "lab_graph.imps",
    {
        ("Disease",  "DaG",  "Gene"):    disease_gene_df,
        ("Gene",     "GpPW", "Pathway"): gene_pathway_df,
        ("Compound", "CbG",  "Gene"):    compound_gene_df,
    },
    include_csc=True,
)
```

*(Tip: If a single TSV/CSV has columns `src_type, src_id, rel_type, dst_type, dst_id` — like PrimeKG — group by `(src_type, rel_type, dst_type)` and pass the grouped dict directly to `Writer.from_hetero_edgelists`.)*

#### A2. PyTorch Geometric `HeteroData` or `edge_index`

```python
from impulse_graph import Writer

# Heterogeneous PyG graph:
Writer.from_pyg_hetero(
    "pyg_kg.imps",
    hetero_data,
    node_keys={"Disease": disease_ids, "Gene": gene_ids},  # optional string IDs
    include_csc=True,
)

# Homogeneous PyG edge_index (shape [2, E]):
Writer.from_torch("pyg_graph.imps", edge_index, num_nodes=num_nodes, domain_name="Node", relation_name="EDGE", include_csc=True)
```

#### A3. NetworkX / OSMnx / SciPy / Matrix Market (`.mtx`)

```python
import scipy.io
from impulse_graph import Writer

# NetworkX (string node keys are automatically indexed for .from_key() / .to_key_list()):
Writer.from_networkx("nx_graph.imps", G, domain_name="Node", relation_name="EDGE", include_csc=True)

# SciPy sparse or Matrix Market (.mtx):
mat = scipy.io.mmread("graph.mtx").tocsr()
Writer.from_scipy("mtx_graph.imps", mat, domain_name="Node", relation_name="EDGE", include_csc=True)
```

### Path B: Streaming CLI Compilation (`>= 5M` edges or Parquet/CSV with Attributes & Embeddings)

For very large graphs or datasets with numeric/string/embedding columns, write a `manifest.json` and run the out-of-core streaming builder:

```json
{
  "domains": [
    {
      "id": 0,
      "name": "Gene",
      "key_type": "string",
      "file": "genes.parquet",
      "format": "parquet",
      "id_column": "gene_id",
      "attributes": [
        { "name": "expression", "column": "expr", "type": "float32" }
      ]
    }
  ],
  "relations": [
    {
      "name": "INTERACTS",
      "src_domain": 0,
      "tgt_domain": 0,
      "file": "ppi.parquet",
      "format": "parquet",
      "src_column": "src_gene",
      "tgt_column": "dst_gene",
      "include_csc": true
    }
  ]
}
```

```bash
impulse build --manifest manifest.json -o lab_graph.imps
impulse snapshot validate lab_graph.imps --strict-alignment
impulse snapshot inspect lab_graph.imps
```

---

## Step 3: Write a Native Query & Multi-Lane Example for Their Workflow

Mount the `.imps` file via `Snapshot(...)` and write a clean, domain-specific snippet matching what the user actually queries:

```python
from impulse_graph import Snapshot

with Snapshot("lab_graph.imps") as snap:
    # 1. Domain-anchored multi-hop traversal (forward CSR .out + reverse CSC .in_)
    hits = (
        snap.domain("Disease")
        .from_key("DOID:10652")
        .out("DaG").out("GpPW").in_("GpPW").in_("CbG")
        .to_key_set()
    )

    # 2. Bounded-memory transitive closure (safe on dense cyclic graphs)
    reachable = (
        snap.domain("Gene")
        .from_key("BRCA1")
        .repeat_until_stable("INTERACTS")
        .to_key_set()
    )

    # 3. 64-lane bit-sliced SIMD sweep (up to 64 seeds/scenarios in one CSR pass)
    quorum_hits = (
        snap.domain("Gene")
        .multi_lane()
        .from_keys(efficacy_genes + safety_genes)
        .out("INTERACTS")
        .in_("BINDS")
        .must_hit_at_least(3, efficacy_genes)
        .must_avoid_all(safety_genes)
        .to_key_set()
    )

    # 4. Zero-copy PyTorch / SciPy interop (for GNN DataLoader workers)
    # src, dst = snap.sample_neighbors(relation_index=0, nodes=seed_ids, k_samples=15)
    # adj_csr  = snap.to_torch_csr(relation_index=0)
    # sp_csr   = snap.to_scipy_csr(relation_index=0)
```

For batch sweeps over many seeds reusing one compiled bytecode program:

```python
prog = snap.domain("Node").from_node(0).out("EDGE").out("EDGE").out("EDGE").compile_program()
for seed in seed_list:
    reached = prog.execute(snap, params={"seed": seed})["reached"]
```

---

## Step 4: Verify Bit-Exact Parity & Report Side-by-Side Metrics

Run a verification script on the user's converted `.imps` file and report:

1. **Snapshot stats:** File size on disk, domain counts, relation counts, `has_csc=True`, and `snap.sha256()[:16]`.
2. **Cold `mmap` open time** vs. their existing load time (`NetworkX` / `SciPy` / `PyG`).
3. **Bit-exact parity assertion** (`assert imp_result == baseline_result`) on a representative 2-hop or 3-hop query.
4. **Warm query latency** (reuse `.compile_program()` across 20+ seeds so compilation is amortized outside the loop) vs. their baseline.

For deeper DSLs (`openCypher`, `ImpLog`, `ImpK`), Java 21/25 FFM, or C++20 C-ABI integration, fetch `https://www.impulsegraph.org/ai/SKILL.md`.
