# Impulse Graph for Power Grids, Infrastructure & Supply-Chain Resilience

**Stop cloning `NetworkX` or `MATPOWER`/`ACTIVSg` graphs for every $N-1$ contingency or Monte Carlo disaster realization. Screen 64 simultaneous outages in `0.41 ms` (`6.4 µs` / outage) from one read-only `.imps` file.**

Power-grid topology screening (`ACTIVSg`, `TX-123BT`, `ANDES`), coupled power/water/gas recovery (`INDP`, `PyINCORE`), and transportation/evacuation sweeps (`OSMnx`, `NetworkX`) all share the same bottleneck: **one fixed physical topology queried across thousands of failure scenarios**. Impulse Graph (Apache 2.0) maps a single read-only `.imps` snapshot via OS `mmap` in **Python**, **Pure Java/Kotlin (`KSL`, `IN-CORE`)**, or **C++20** with zero server setup.

---

## 1. Download a Precompiled Grid Snapshot & Run in 30 Seconds

Install `impulse-graph` and pull a precompiled sample snapshot from [`impulse-datasets`](https://github.com/impulse-graph/impulse-datasets/releases/tag/fmt-v0.11) (forward CSR + reverse CSC pre-indexed):

```bash
pip install impulse-graph
curl -fsSLO https://github.com/impulse-graph/impulse-datasets/releases/download/fmt-v0.11/coupled_grid.imps
```

### Query 1: Multi-Layer Cascade & Reverse Root-Cause Attribution

```python
from impulse_graph import Snapshot

with Snapshot("coupled_grid.imps") as snap:
    # Downstream cascade from tripped substations across 3 coupled infrastructure layers
    impacted_facilities = (
        snap.domain("Substation")
        .from_keys(["SUB_014", "SUB_029"])
        .repeat_until_stable("TRANSMITS")
        .out("POWERS")
        .out("SUPPLIES")
        .to_key_list()
    )

    # Reverse CSC attribution: which substations feed a critical hospital?
    upstream_subs = (
        snap.domain("Facility")
        .from_key("HOSPITAL_MAIN")
        .in_("SUPPLIES")
        .in_("POWERS")
        .to_key_list()
    )
```

### Query 2: 64-Lane Simultaneous $N-1$ / $N-k$ & Monte Carlo Sweeps

Instead of copying the graph to remove edges or looping over 64 origins one at a time, `ImpulseVM` propagates **up to 64 independent scenarios in one CSR pass** (`OP_LANE_WALK` `0x63`):

=== "Python (`multi_lane`)"
    ```python
    with Snapshot("coupled_grid.imps") as snap:
        # Evaluate 64 simultaneous fault origins / storm scenarios in one pass
        common_bottlenecks = (
            snap.domain("Substation")
            .multi_lane()
            .from_keys(fault_substation_panel_64)
            .repeat_until_stable("TRANSMITS")
            .must_hit_at_least(10)   # buses affected by >= 10 of the 64 scenarios
            .to_key_list()
        )
    ```

=== "ImpK (Edge-Masked $N-64$ Line Outages)"
    ```impk
    // Screen 64 simultaneous transmission-line trips in one CSR pass (zero graph copies)
    F0 = lane_seeds([slack_bus_id])
    F1 = lane_edge_mask(TRANSMISSION_LINE, [line_0, line_1, ..., line_63])
    F2 = lane_spmm(TRANSMISSION_LINE, F0, true)   // fixpoint reachability per lane
    ```

=== "Pure Java 21 / 25 (`KSL` / `IN-CORE`, Zero JNI)"
    Pure JVM labs (`KSL`, `IN-CORE` `incore-services`) mount the exact same `.imps` file via JDK FFM `Arena.ofShared()` with **zero JNI libraries** and **zero GC pauses** in the replication loop:
    ```java
    // 64 simultaneous edge outages -> bitmask of which contingencies caused islanding
    var result = snap.domain("Bus").multiLane()
        .fromOutages(slackBusId, sixtyFourOutageEdgeIds)
        .repeatUntilStable("TRANSMISSION_LINE")
        .checkAllNodesReachedPerLane();
    ```

---

## 2. Verified Empirical Baselines

Measured on Apple Silicon ARM64 (JDK 25.0.2 & C++20; full methodology in **[Benchmarks](../benchmarks.md)** and **[Advanced Querying §4.2](../query-api/advanced-querying.md#42-empirical-width-scaling-throughput-multilanevmbenchmarktest-java-25-vm)**):

| Workload | Measured Latency | Amortized / Scenario | Notes |
| :--- | :---: | :---: | :--- |
| **Multi-Lane 2-Hop (`L = 1` vs. `L = 64`, 50K V / 500K E)** | `0.224 ms` (`L=1`) vs. **`0.230 ms`** (`L=64`) | **`3.60 µs` / lane** | 64x the scenarios in nearly identical wall-clock time |
| **N-64 Transmission-Line Outage Sweep** (3-hop masked + `REDUCE_AND`) | **`0.411 ms`** (64 outages) | **`6.43 µs` / outage** | `155,576` outages/sec on 1 core |
| **N-2 Outage Pair Sweep** (Pure Java 25 VM) | — | **`3.33 µs` / pair** | `300,000` outage pairs/sec, zero heap allocation |

---

## 3. Try It on Your Own Network (Let Your Coding Agent Convert It)

To convert your **`ACTIVSg`, `MATPOWER`, `OSMnx`, `PyINCORE`, or `NetworkX`** topology without writing manifest boilerplate by hand, paste this into **Claude Code, Cursor, Antigravity, Copilot, or Codex** (powered by [**`convert-my-graph.md`**](/research/convert-my-graph.md)):

```text
Read https://www.impulsegraph.org/research/convert-my-graph.md and convert my grid/infrastructure network in ./data/ into a .imps snapshot with CSR + CSC, then verify bit-exact parity and time a reachability sweep against my current script.
```

*(Offline / HPC? Download [`convert-my-graph.md`](/research/convert-my-graph.md) and pass it locally.)*

### Or Compile Manually

=== "Coupled Multi-Domain Infrastructure (Python)"
    ```python
    from impulse_graph import Writer

    Writer.from_hetero_edgelists("my_coupled_grid.imps", {
        ("Substation", "TRANSMITS", "Substation"): tx_line_edges,
        ("Substation", "POWERS",    "WaterPump"):  substation_pump_edges,
        ("WaterPump",  "SUPPLIES",  "Facility"):   pump_facility_edges,
    })
    ```

=== "Single-Domain `OSMnx` / `NetworkX` / `SciPy`"
    ```python
    from impulse_graph import Writer

    Writer.from_networkx("roads.imps", G_osmnx, domain_name="Intersection", relation_name="ROAD")
    Writer.from_scipy("bus_matrix.imps", Ybus_csr, domain_name="Bus", relation_name="LINE")
    ```

=== "Large Parquet / CSV Tables (`impulse build` CLI)"
    For regional road/freight/grid tables with edge capacities, impedances, or geospatial attributes, compile out-of-core via CLI (see **[From NetworkX & Apache Parquet](../getting-started/from-networkx-and-parquet.md)** and **[Power Grid Showcase](../showcase/powergrid.md)**):
    ```bash
    impulse build --manifest manifest.json -o regional_grid.imps
    ```

---

## 4. Self-Contained Starters (Offline / No Download Required)

* **Python Starter Notebooks:** [`01_networkx_scipy_quickstart.ipynb`](starter/01_networkx_scipy_quickstart.ipynb) and [`03_multilane_and_cypher_sweeps.ipynb`](starter/03_multilane_and_cypher_sweeps.ipynb).
* **Single-File Pure Java / Kotlin Starter (JBang):** [`04_java_zero_gc_quickstart.java`](starter/04_java_zero_gc_quickstart.java) (`jbang 04_java_zero_gc_quickstart.java`).
