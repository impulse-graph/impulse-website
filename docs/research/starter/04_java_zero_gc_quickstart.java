///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 21+
//DEPS org.impulsegraph:impulse-api:0.10.1
//DEPS org.impulsegraph:impulse-storage:0.10.1
//DEPS org.impulsegraph:impulse-vm:0.10.1
//DEPS org.impulsegraph:impulse-builder:0.10.1
//RUNTIME_OPTIONS --enable-native-access=ALL-UNNAMED

import org.impulsegraph.api.ImpulseGraphSnapshot;
import org.impulsegraph.builder.api.*;
import org.impulsegraph.storage.csr.BinarySnapshotLoader;

import java.lang.foreign.Arena;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Impulse Graph Engine — Single-File Pure Java 21/25 Research Quickstart (JBang)
 *
 * Run directly with zero Maven/Gradle boilerplate and zero JNI native binaries:
 *   jbang 04_java_zero_gc_quickstart.java
 *
 * Demonstrates:
 *   1. Streaming a synthetic directed graph into a 128-byte-aligned .imps snapshot
 *   2. Memory-mapping the snapshot off-heap via JDK Foreign Function & Memory (Arena.ofShared())
 *   3. Executing a multi-hop traversal with zero heap allocation in the hot loop
 */
public class java_zero_gc_quickstart {

    public static void main(String[] args) throws Exception {
        final int numNodes = 10_000;
        final int edgesPerNode = 10;
        Path impsPath = Files.createTempFile("impulse_research_demo_", ".imps");
        impsPath.toFile().deleteOnExit();

        // 1. Build a 128-byte-aligned .imps snapshot (CSR + reverse CSC)
        long tBuild0 = System.nanoTime();
        DomainDefinition nodeDomain = DomainDefinition.builder(numNodes)
                .idWidth(PrimitiveWidth.UINT32)
                .build();

        RelationDataSource edgeStream = () -> new Iterator<EdgeRecord>() {
            final Random rng = new Random(42L);
            int src = 0;
            int k = 0;

            @Override
            public boolean hasNext() {
                return src < numNodes;
            }

            @Override
            public EdgeRecord next() {
                int tgt = rng.nextInt(numNodes);
                EdgeRecord rec = new EdgeRecord(src, tgt);
                if (++k >= edgesPerNode) {
                    k = 0;
                    src++;
                }
                return rec;
            }
        };

        RelationDefinition edgeRel = RelationDefinition.builder("Node", "Node")
                .addTopology(Topology.CSR, CompressionScheme.RAW)
                .addTopology(Topology.CSC, CompressionScheme.RAW)
                .dataSource(edgeStream)
                .build();

        SnapshotBuilder.create()
                .addDomain("Node", nodeDomain)
                .addRelation("EDGE", edgeRel)
                .writeTo(impsPath);
        double buildMs = (System.nanoTime() - tBuild0) / 1e6;

        System.out.printf("Built %s (%,d nodes, %,d edges, %,d bytes) in %.2f ms%n",
                impsPath.getFileName(), numNodes, numNodes * edgesPerNode,
                Files.size(impsPath), buildMs);

        // 2. Mount via off-heap mmap (zero JNI, zero JVM heap copy)
        try (Arena arena = Arena.ofShared()) {
            long tOpen0 = System.nanoTime();
            var loaded = BinarySnapshotLoader.loadSnapshot(impsPath, arena);
            ImpulseGraphSnapshot snap = loaded.getGraph();
            double openMs = (System.nanoTime() - tOpen0) / 1e6;
            System.out.printf("Off-heap mmap open: %.3f ms%n", openMs);

            // 3. Warmup + timed 3-hop set-reduced traversal from dense node 0
            long[] reached = null;
            for (int i = 0; i < 50; i++) {
                reached = snap.domain("Node").fromNode(0)
                        .out("EDGE").out("EDGE").out("EDGE")
                        .toArray();
            }

            long tQuery0 = System.nanoTime();
            int iters = 200;
            for (int i = 0; i < iters; i++) {
                reached = snap.domain("Node").fromNode(0)
                        .out("EDGE").out("EDGE").out("EDGE")
                        .toArray();
            }
            double avgUs = ((System.nanoTime() - tQuery0) / 1e3) / iters;
            System.out.printf("3-hop reachable nodes: %,d | Mean warmed latency: %.2f us%n",
                    reached.length, avgUs);
        }
    }
}
