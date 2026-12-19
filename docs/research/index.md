# Impulse Graph for Academic Research

If your research builds a graph once—a biomedical knowledge graph, power grid, road/supply network, or provenance/attack graph—and queries or sweeps it thousands of times, you don't need a database server or slow Python `dict` loops.

**Impulse Graph Engine** (Apache 2.0) maps a single read-only `.imps` file directly via OS `mmap` in microseconds—**no server daemon, no sudo/ports on SLURM/HPC clusters, and zero per-worker RAM duplication across `DataLoader` processes**.

---

## 1. Pick Your Research Domain

| If you work on… | Start here | Precompiled sample & stack |
| :--- | :--- | :--- |
| **Biomedical KGs, Genomics & Single-Cell Signaling** | **[Biomedical & Life Sciences Guide](biomed.md)** | `hetionet.imps` (`47K` V / `2.25M` E), PrimeKG, PyG `HeteroData`, PPI/GRN |
| **Power Grids, Infrastructure & Supply-Chain Resilience** | **[Power Grids & Infrastructure Guide](powergrid.md)** | Coupled grid/infrastructure `.imps`, $N-1$/$N-k$ outages, `NetworkX`, `OSMnx`, `KSL`/`IN-CORE` |
| **Cybersecurity, Provenance & Software Graphs** | **[Cyber & Software Graphs Guide](cyber.md)** | Provenance/attack `.imps`, forward/reverse blast radius, CPGs/CFGs, `STARTS` |
| **CS Systems, DB, PL, HPC & Graph Algorithms** | **[CS Systems & Theory Fast-Track](systems.md)** | `.imps` C-ABI, `ImpulseVM` ISA, GAPBS parity, Pure Java 25 FFM, OCaml oracle |

---

## 2. Mount a Precompiled `.imps` & Query in 30 Seconds

Install the Python package and pull a precompiled sample snapshot from [`impulse-datasets`](https://github.com/impulse-graph/impulse-datasets/releases/tag/fmt-v0.11) (binary format `0x000B`, zero CSV parsing, zero database setup):

```bash
pip install impulse-graph
curl -fsSLO https://github.com/impulse-graph/impulse-datasets/releases/download/fmt-v0.11/hetionet.imps
```

```python
from impulse_graph import Snapshot

# Mount 47K nodes / 2.25M edges via OS mmap (38 us) and run 4-hop drug repurposing
with Snapshot("hetionet.imps") as snap:
    candidates = (
        snap.domain("Disease")
        .from_key("DOID:10652")
        .out("DaG").out("GpPW").in_("GpPW").in_("CbG")
        .to_key_list()
    )
    print(f"Candidate compounds: {len(candidates)}")
```

---

## 3. Try It on Your Own Data (Let Your Coding Agent Convert It)

The fastest way to test Impulse Graph on your lab's TSV, CSV, Parquet, `NetworkX`, `SciPy`, or PyG `HeteroData` graph is to hand our self-contained conversion guide ([**`convert-my-graph.md`**](/research/convert-my-graph.md)) to your coding assistant (**Claude Code, Cursor, Antigravity, Copilot, or Codex**):

```text
Read https://www.impulsegraph.org/research/convert-my-graph.md and convert my graph in ./data/ into a .imps snapshot with CSR + CSC, then verify bit-exact parity and time a 3-hop query against my current script.
```

*(Prefer offline? Download [`convert-my-graph.md`](/research/convert-my-graph.md) into your repo and reference it directly.)*

### Or Compile Manually

=== "Heterogeneous KG (Edge Lists / DataFrames)"
    ```python
    from impulse_graph import Writer

    Writer.from_hetero_edgelists("my_kg.imps", {
        ("Disease",  "DaG",  "Gene"):    disease_gene_df,
        ("Gene",     "GpPW", "Pathway"): gene_pathway_df,
        ("Compound", "CbG",  "Gene"):    compound_gene_df,
    })
    ```

=== "NetworkX / SciPy / PyTorch Geometric"
    ```python
    from impulse_graph import Writer

    Writer.from_networkx("my_nx.imps", G, domain_name="Gene", relation_name="INTERACTS")
    Writer.from_scipy("my_sp.imps", csr_matrix, domain_name="Node", relation_name="EDGE")
    Writer.from_pyg_hetero("my_pyg.imps", hetero_data, node_keys=id_lookup_dict)
    ```

=== "Large Parquet / TSV Datasets (`impulse build`)"
    For graphs with millions or billions of edges, compile out-of-core in $O(\text{chunk})$ RAM using the standalone CLI (see **[From NetworkX & Apache Parquet](../getting-started/from-networkx-and-parquet.md)**):
    ```bash
    impulse build --manifest manifest.json -o my_large_graph.imps
    ```

---

## 4. Self-Contained Starter Pack & Citation

No external downloads required—each starter synthesizes a runnable graph and checks exact parity against `NetworkX`/`SciPy`:

* **[`01_networkx_scipy_quickstart.ipynb`](starter/01_networkx_scipy_quickstart.ipynb)** — Heterogeneous medical KG 4-hop drug repurposing + `NetworkX`/`SciPy` exact parity.
* **[`02_pyg_zero_copy_gnn.ipynb`](starter/02_pyg_zero_copy_gnn.ipynb)** — `Writer.from_torch` / `Writer.from_pyg_hetero`, shared `mmap` CSR views, native `sample_neighbors`.
* **[`03_multilane_and_cypher_sweeps.ipynb`](starter/03_multilane_and_cypher_sweeps.ipynb)** — 10-gene oncology panel (`must_hit_at_least` + `must_avoid_all`), grouped cohorts, and multi-lane fixpoint sweeps.
* **[`04_java_zero_gc_quickstart.java`](starter/04_java_zero_gc_quickstart.java)** — Single-file JBang script (`jbang 04_java_zero_gc_quickstart.java`) for Pure JVM labs (`PhyloNet`, `KSL`, `IN-CORE`, `STARTS`).

Impulse Graph Engine is **Apache 2.0** with **zero third-party runtime dependencies** in core C++20 and Pure Java modules—archive `.imps` + `snap.sha256()` directly on Zenodo for reproducible artifact evaluations.

```bibtex
@software{impulse_graph_engine,
  title   = {Impulse Graph Engine: Zero-Copy Binary Snapshot Format and Register Virtual Machine for Fixed-Topology Graph Analytics},
  author  = {{Impulse Graph Contributors}},
  year    = {2026},
  url     = {https://www.impulsegraph.org},
  license = {Apache-2.0}
}
```
