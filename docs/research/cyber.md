# Impulse Graph for Cybersecurity, Provenance & Software Graphs

**No `Neo4j` OOM crashes on 5-hop lateral-movement hunts. Sub-millisecond forward blast radius and reverse root-cause attribution over provenance graphs, attack graphs, and CPGs—with zero 3rd-party dependencies in core.**

OS audit provenance graphs (`ProvCreator`), vulnerability/attack graphs, and Code Property Graphs (`PatchGraph`, `STARTS`, CFGs/PDGs) fail in general-purpose graph databases because of **exponential path explosion on dense cycles** and **heavy daemon overhead on lab or HPC machines**. Impulse Graph (Apache 2.0) maps read-only `.imps` snapshots directly via OS `mmap` with statically bounded memory ($|\mathcal{S}| \le N_{\text{dst}}$ per hop) in Python, C++20, Rust, or Pure Java.

---

## 1. Download a Precompiled Provenance Snapshot & Run in 30 Seconds

Install `impulse-graph` and pull a precompiled sample snapshot from [`impulse-datasets`](https://github.com/impulse-graph/impulse-datasets/releases/tag/fmt-v0.11) (forward CSR + reverse CSC pre-indexed):

```bash
pip install impulse-graph
curl -fsSLO https://github.com/impulse-graph/impulse-datasets/releases/download/fmt-v0.11/provenance.imps
```

### Query 1: Bidirectional Blast Radius & Root-Cause Attribution

```python
from impulse_graph import Snapshot

with Snapshot("provenance.imps") as snap:
    # 1. Forward CSR blast radius (bounded-memory transitive closure — never OOMs on cycles)
    affected_files = (
        snap.domain("Process")
        .from_key("pid:4812")
        .repeat_until_stable("SPAWNED")
        .out("WROTE_FILE")
        .to_key_list()
    )

    # 2. Reverse CSC root-cause attribution from an exfiltrated artifact
    root_processes = (
        snap.domain("File")
        .from_key("/etc/shadow.bak")
        .in_("WROTE_FILE")
        .repeat_until_stable("SPAWNED", direction="rev")
        .to_key_list()
    )
```

### Query 2: Multi-Lane Indicator Correlation & Differential APT Masking

Pack up to **64 IOCs, alerts, or commit-change seeds** into one bit-sliced pass (`multi_lane()`) to locate chokepoints hit by $\ge k$ alerts while masking out known-benign baseline lanes:

```python
with Snapshot("provenance.imps") as snap:
    # Assets hit by >= 3 suspicious alert processes, excluding benign scanner processes
    suspicious_assets = (
        snap.domain("Process")
        .multi_lane()
        .from_keys(alert_pids + benign_scanner_pids)
        .repeat_until_stable("SPAWNED")
        .out("WROTE_FILE")
        .must_hit_at_least(3, alert_pids)
        .must_avoid_all(benign_scanner_pids)
        .to_key_list()
    )
```

---

## 2. Why Security & SE Labs Use `.imps` Over Mutable Graph DBs

| Requirement | Mutable Graph DB (`Neo4j`) / `NetworkX` | Impulse Graph (`.imps`) |
| :--- | :--- | :--- |
| **Cyclic Call Graphs / Lateral Movement** | Path-bag explosion $\to$ OOM on 4–6 hops | **Statically bounded BitSet frontier** per hop ($|\mathcal{S}| \le N_{\text{dst}}$) |
| **Supply-Chain & CVE Surface** | Large transitive dependency trees | **Zero 3rd-party runtime dependencies** in core C++20 & Pure Java modules |
| **Pure JVM SE Tools (`STARTS`, `Alloy`, `JPF`)** | Requires JNI or external server | **Pure Java 21/25 FFM + Vector API** (within `1.65x` of C++20, zero GC pauses) |
| **GraphRAG + Symbolic Traversal** | Separate vector DB + graph DB ID joins | Optional embedded **Vamana ANN** sharing exact $0 \dots N_d - 1$ dense IDs |

---

## 3. Try It on Your Own Data (Let Your Coding Agent Convert It)

To convert your **OS audit logs, attack graphs, or CPGs/CFGs/PDGs** without writing schema boilerplate by hand, paste this into **Claude Code, Cursor, Antigravity, Copilot, or Codex** (powered by [**`convert-my-graph.md`**](/research/convert-my-graph.md)):

```text
Read https://www.impulsegraph.org/research/convert-my-graph.md and convert my provenance/attack graph in ./data/ into a .imps snapshot with CSR + CSC, then verify bit-exact parity and time a forward/reverse traversal against my current script.
```

*(Offline / air-gapped lab? Download [`convert-my-graph.md`](/research/convert-my-graph.md) and pass it locally.)*

### Or Compile Manually

=== "Multi-Domain Provenance / Attack Graph (Python)"
    ```python
    from impulse_graph import Writer

    Writer.from_hetero_edgelists("my_provenance.imps", {
        ("Process", "SPAWNED",    "Process"): spawn_edges,
        ("Process", "WROTE_FILE", "File"):    file_write_edges,
        ("Process", "OPENED_NET", "Socket"):  net_edges,
    })
    ```

=== "Call Graphs / CFGs from `NetworkX`"
    ```python
    from impulse_graph import Writer

    Writer.from_networkx("callgraph.imps", G_cfg, domain_name="Function", relation_name="CALLS")
    ```

=== "Large Parquet / Audit Log Streams (`impulse build` CLI)"
    For multi-million-event provenance dumps or repository-scale CPGs, compile out-of-core via CLI (see **[From NetworkX & Apache Parquet](../getting-started/from-networkx-and-parquet.md)**):
    ```bash
    impulse build --manifest manifest.json -o audit_day1.imps
    ```

---

## 4. Self-Contained Starters (Offline / No Download Required)

* **Python Starters:** [`01_networkx_scipy_quickstart.ipynb`](starter/01_networkx_scipy_quickstart.ipynb) and [`03_multilane_and_cypher_sweeps.ipynb`](starter/03_multilane_and_cypher_sweeps.ipynb).
* **Pure JVM Starter (JBang):** [`04_java_zero_gc_quickstart.java`](starter/04_java_zero_gc_quickstart.java) (`jbang 04_java_zero_gc_quickstart.java`).
* **Declarative Datalog (`ImpLog`) & ReBAC Showcase:** See **[ImpLog (Datalog)](../dsl/implog.md)** and **[Authorization Showcase](../showcase/authz.md)**.
