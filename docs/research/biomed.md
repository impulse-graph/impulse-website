# Impulse Graph for Biomedical Knowledge Graphs & Genomics

**No Neo4j daemon on SLURM. No per-worker PyG topology duplication across `DataLoader` processes. `38 µs` cold open and `24 µs` 4-hop drug repurposing on Hetionet.**

If you work with heterogeneous biomedical graphs—**Hetionet, PrimeKG, Reactome, STRING/HumanNet PPIs, or single-cell GRNs**—your graph topology is fixed during training, inference, or perturbation sweeps. Impulse Graph (Apache 2.0) maps a single read-only `.imps` binary snapshot directly via OS `mmap` in Python with zero server setup.

---

## 1. Download a Precompiled Biomedical KG & Run in 30 Seconds

Skip data wrangling for your first test—install `impulse-graph` and download the precompiled **Hetionet** snapshot (`47K` nodes across 11 biomedical domains, `2.25M` edges across 24 typed relations, both forward CSR and reverse CSC pre-indexed):

```bash
pip install impulse-graph
curl -fsSLO https://github.com/impulse-graph/impulse-datasets/releases/download/fmt-v0.11/hetionet.imps
```

### Query 1: 4-Hop Drug Repurposing (`Disease` $\to$ `Gene` $\to$ `Pathway` $\leftarrow$ `Gene` $\leftarrow$ `Compound`)

```python
import time
from impulse_graph import Snapshot

t0 = time.perf_counter()
with Snapshot("hetionet.imps") as snap:
    print(f"Cold mmap open: {(time.perf_counter() - t0)*1e6:.1f} us")

    # 4-hop repurposing from Alzheimer's disease (DOID:10652)
    candidates = (
        snap.domain("Disease")
        .from_key("DOID:10652")
        .out("DaG").out("GpPW").in_("GpPW").in_("CbG")
        .to_key_list()
    )
    print(f"Candidate compounds: {len(candidates)} (e.g. {candidates[:5]})")
```

### Query 2: 10-Gene Oncology Panel + Safety Contraindication Masking in One Pass

Instead of looping over 10–64 target genes in Python and intersecting dicts, `multi_lane()` packs up to **64 genes (or 64 cell cohorts via `from_key_groups`)** into a single 64-bit hardware word per node and traverses the graph once—filtering by hardware `popcount` quorum (`must_hit_at_least`) and excluding cardiac/off-target safety hits (`must_avoid_all`):

```python
drivers = ["BRCA1", "BRCA2", "EGFR", "MYC", "KRAS", "PIK3CA", "BRAF", "ERBB2"]
safety  = ["KCNH2", "SCN5A"]  # cardiac hERG / Nav1.5 safety channels

with Snapshot("hetionet.imps") as snap:
    safe_multi_target_drugs = (
        snap.domain("Gene")
        .multi_lane()
        .from_keys(drivers + safety)
        .out("GiG")
        .in_("CbG")
        .must_hit_at_least(5, drivers)   # hit >= 5 tumor drivers
        .must_avoid_all(safety)          # hit 0 cardiac safety genes
        .to_key_set()
    )
```

### Query 3: Shared-`mmap` PyTorch / PyG Neighborhood Sampling (Zero Worker Copies)

Inside `torch.utils.data.DataLoader(num_workers=N)`, each worker opens the same `.imps` file via `Snapshot(...)`—sharing one read-only OS page-cache mapping instead of cloning topology tensors per worker:

```python
with Snapshot("hetionet.imps") as snap:
    src, dst = snap.sample_neighbors(relation_index=0, nodes=batch_seed_ids, k_samples=15)
    adj_csr = snap.to_torch_csr(relation_index=0)  # Zero-copy PyTorch CSR view
```

---

## 2. Hetionet Empirical Comparison (47K Nodes, 2.25M Edges)

Measured on Apple Silicon ARM64 for the 4-hop drug-repurposing traversal (`Disease::DOID:10652 -> [:DaG] -> [:GpPW] <- [:GpPW] <- [:CbG]`, returning `1,317` compounds; [full benchmarks](../benchmarks.md#22-multi-language-ffi-binding-overhead-hetionet-biomedical-graph-47k-nodes-225m-edges)):

| Metric | Python `NetworkX` | `PyTorch Geometric` (In-RAM CSR) | `Neo4j` | Impulse Graph (`.imps` `mmap`) |
| :--- | :---: | :---: | :---: | :---: |
| **Cold Load Time** | `1,850 ms` | `450 ms` | Server startup + import | **`0.038 ms`** (`38 µs` `mmap`) |
| **4-Hop Query Latency** | `42.1 ms` (`42,100 µs`) | `0.85 ms` (`850 µs`) | Network round-trip | **`0.024 ms`** (`24.2 µs` Python / `18.4 µs` C++) |
| **Multi-Worker `DataLoader` RAM** | Duplicated per process | Copied on `spawn` workers | Separate JVM heap | **1 shared OS page-cache mapping** |
| **SLURM / HPC Cluster Setup** | In-process | In-process | Requires daemon & ports | **Zero daemon, zero sudo, reads off Lustre/GPFS/NVMe** |
| **5-Hop Path-Explosion OOMs** | Common on hubs | Manual deduplication | Common on dense paths | **Bounded by construction** ($|\mathcal{S}| \le N_{\text{dst}}$ per hop) |

And on multi-lane bit-sliced sweeps (`50K` nodes, `500K` edges, 2-hop `OP_LANE_WALK`), running **64 concurrent lanes takes virtually the same wall-clock time as 1 lane**: `0.224 ms` (`L = 1`) vs. **`0.230 ms`** (`L = 64`, **`3.60 µs` / lane**; [benchmark details](../query-api/advanced-querying.md#42-empirical-width-scaling-throughput-multilanevmbenchmarktest-java-25-vm)).

---

## 3. Try It on Your Own Lab's KG (Let Your Coding Agent Convert It)

Don't spend an afternoon writing schema boilerplate for **PrimeKG, STRING, Reactome, or single-cell GRNs**. Paste this into **Claude Code, Cursor, Antigravity, Copilot, or Codex** inside your lab repo—it uses our hosted conversion guide ([**`convert-my-graph.md`**](/research/convert-my-graph.md)) to build your `.imps` snapshot with CSR + CSC, verify bit-exact parity against your current script, and report timings:

```text
Read https://www.impulsegraph.org/research/convert-my-graph.md and convert my biomedical KG in ./data/ into a .imps snapshot with CSR + CSC, then verify bit-exact parity and time a multi-hop query against my current NetworkX/PyG script.
```

*(Working on an air-gapped HPC node? Download [`convert-my-graph.md`](/research/convert-my-graph.md) once and attach it to your prompt.)*

### Or Compile Manually

=== "From Edge Lists / Pandas DataFrames (No Manifest Needed)"
    `Writer.from_hetero_edgelists` automatically indexes string CURIEs (`MONDO:`, `DOID:`, `HGNC:`, `DB...`) and builds both forward CSR and reverse CSC arrays:
    ```python
    from impulse_graph import Writer

    Writer.from_hetero_edgelists("primekg_slice.imps", {
        ("Disease",  "DaG",  "Gene"):    disease_gene_df,   # DataFrame or list of (src, dst)
        ("Gene",     "GpPW", "Pathway"): gene_pathway_df,
        ("Gene",     "GiG",  "Gene"):    ppi_df,
        ("Compound", "CbG",  "Gene"):    compound_gene_df,
    })
    ```

=== "From PyTorch Geometric `HeteroData`"
    ```python
    from impulse_graph import Writer

    Writer.from_pyg_hetero(
        "my_hetero_kg.imps",
        hetero_data,
        node_keys={"Disease": disease_curies, "Gene": gene_symbols, "Compound": drug_ids},
    )
    ```

=== "From NetworkX / SciPy"
    ```python
    from impulse_graph import Writer

    Writer.from_networkx("ppi.imps", G_ppi, domain_name="Gene", relation_name="GiG")
    Writer.from_scipy("grn.imps", grn_csr, domain_name="Gene", relation_name="REGULATES")
    ```

=== "Large Parquet / TSV Tables (`impulse build` CLI)"
    For multi-million-edge TSV/Parquet tables with node/edge attributes and `[N, D]` float32 embeddings, compile out-of-core in $O(\text{chunk})$ RAM using the standalone CLI (see **[From NetworkX & Apache Parquet](../getting-started/from-networkx-and-parquet.md)**):
    ```bash
    impulse build --manifest manifest.json -o primekg.imps
    impulse snapshot validate primekg.imps --strict-alignment
    ```

---

## 4. Self-Contained Starter Notebooks (Offline / No Download Required)

* **Biomedical KG + NetworkX/SciPy Parity:** [`01_networkx_scipy_quickstart.ipynb`](starter/01_networkx_scipy_quickstart.ipynb)
* **10-Gene Oncology Panel & Cohort Sweeps:** [`03_multilane_and_cypher_sweeps.ipynb`](starter/03_multilane_and_cypher_sweeps.ipynb)
* **PyTorch / PyG Shared-`mmap` GNN Sampling:** [`02_pyg_zero_copy_gnn.ipynb`](starter/02_pyg_zero_copy_gnn.ipynb)
* **Pure Java Bio Labs (`PhyloNet`, `PHGv2`):** [`04_java_zero_gc_quickstart.java`](starter/04_java_zero_gc_quickstart.java) (`jbang 04_java_zero_gc_quickstart.java`)
