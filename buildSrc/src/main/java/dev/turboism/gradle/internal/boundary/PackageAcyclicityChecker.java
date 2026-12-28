package dev.turboism.gradle.internal.boundary;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic package-level acyclicity checker backed by Tarjan's strongly connected components
 * algorithm.
 *
 * <p>Pure: source files or adjacency graphs in, cycle lists or formatted violation messages out.
 * Nodes and edges are traversed in lexicographical order so strongly connected components and
 * violation reports are stable across filesystems and JVM runs.
 */
public final class PackageAcyclicityChecker {

    private static final Pattern PACKAGE_DECLARATION = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;");

    private PackageAcyclicityChecker() {}

    /**
     * Checks all production sources of a plugin for package-level dependency cycles.
     *
     * <p>Each file's declared package is extracted from its first {@code package ...;} line.
     * References discovered by {@link JavaSourceScan#runtimePackageReferences} are matched against
     * the plugin's declared packages by longest dotted prefix. Every strongly connected component
     * with more than one package is reported in descending component size order, then
     * lexicographically.
     *
     * @param pluginPath Gradle project path of the plugin (e.g. {@code :plugins:mcp})
     * @param sources production Java source files belonging to the plugin
     * @return formatted violation messages, or an empty list when the package graph is acyclic
     */
    public static List<String> checkPluginSources(String pluginPath, List<JavaSourceScan.SourceFile> sources) {
        Map<String, List<JavaSourceScan.SourceFile>> filesByPackage = new LinkedHashMap<>();
        for (JavaSourceScan.SourceFile source : sources) {
            String declaredPackage = extractDeclaredPackage(source.lines());
            if (declaredPackage != null) {
                filesByPackage
                        .computeIfAbsent(declaredPackage, ignored -> new ArrayList<>())
                        .add(source);
            }
        }
        if (filesByPackage.size() <= 1) {
            return List.of();
        }
        Set<String> declaredPackages = filesByPackage.keySet();
        Map<String, Set<String>> adjacency = new TreeMap<>();
        for (String pkg : declaredPackages) {
            adjacency.put(pkg, new LinkedHashSet<>());
        }
        for (Map.Entry<String, List<JavaSourceScan.SourceFile>> entry : filesByPackage.entrySet()) {
            String sourcePackage = entry.getKey();
            Set<String> targets = adjacency.get(sourcePackage);
            for (JavaSourceScan.SourceFile source : entry.getValue()) {
                for (JavaSourceScan.QualifiedReference ref : JavaSourceScan.runtimePackageReferences(source)) {
                    String targetPackage = resolveDeclaredPackage(ref.target(), declaredPackages);
                    if (targetPackage != null && !targetPackage.equals(sourcePackage)) {
                        targets.add(targetPackage);
                    }
                }
            }
        }
        List<List<String>> cycles = findCycles(adjacency);
        List<String> violations = new ArrayList<>(cycles.size());
        for (List<String> cycle : cycles) {
            violations.add("Plugin package cycle detected in "
                    + pluginPath
                    + ": "
                    + String.join(" <-> ", cycle)
                    + " (all multi-package plugins must maintain an acyclic package graph)");
        }
        return violations;
    }

    /**
     * Finds all strongly connected components containing at least two nodes in a directed graph.
     *
     * <p>Every node appearing as a key or neighbor in {@code adjacency} is visited in
     * lexicographical order. Each returned cycle is sorted lexicographically, and the outer list is
     * ordered by descending cycle size and then lexicographically by comma-joined member names.
     *
     * @param adjacency directed adjacency map from source node to target nodes
     * @return deterministic list of multi-node strongly connected components
     */
    public static List<List<String>> findCycles(Map<String, Set<String>> adjacency) {
        Set<String> allNodes = new TreeSet<>(adjacency.keySet());
        for (Set<String> neighbors : adjacency.values()) {
            if (neighbors != null) {
                allNodes.addAll(neighbors);
            }
        }
        if (allNodes.size() <= 1) {
            return List.of();
        }
        TarjanState state = new TarjanState(adjacency);
        for (String node : allNodes) {
            if (!state.indices.containsKey(node)) {
                state.strongConnect(node);
            }
        }
        state.cycles.sort(Comparator.<List<String>>comparingInt(List::size)
                .reversed()
                .thenComparing(cycle -> String.join(",", cycle)));
        return List.copyOf(state.cycles);
    }

    private static String extractDeclaredPackage(List<String> lines) {
        for (String line : lines) {
            Matcher matcher = PACKAGE_DECLARATION.matcher(line);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return null;
    }

    private static String resolveDeclaredPackage(String target, Set<String> declaredPackages) {
        String[] parts = target.split("\\.");
        for (int len = parts.length; len >= 1; len--) {
            StringBuilder candidate = new StringBuilder();
            for (int i = 0; i < len; i++) {
                if (i > 0) {
                    candidate.append('.');
                }
                candidate.append(parts[i]);
            }
            String joined = candidate.toString();
            if (declaredPackages.contains(joined)) {
                return joined;
            }
        }
        return null;
    }

    private static final class TarjanState {
        private final Map<String, Set<String>> adjacency;
        private final Map<String, Integer> indices = new HashMap<>();
        private final Map<String, Integer> lowLink = new HashMap<>();
        private final Set<String> onStack = new HashSet<>();
        private final Deque<String> stack = new ArrayDeque<>();
        private final List<List<String>> cycles = new ArrayList<>();
        private int nextIndex = 0;

        private TarjanState(Map<String, Set<String>> adjacency) {
            this.adjacency = adjacency;
        }

        private void strongConnect(String node) {
            indices.put(node, nextIndex);
            lowLink.put(node, nextIndex);
            nextIndex++;
            stack.addLast(node);
            onStack.add(node);

            Set<String> rawNeighbors = adjacency.get(node);
            if (rawNeighbors != null && !rawNeighbors.isEmpty()) {
                List<String> sortedNeighbors = new ArrayList<>(rawNeighbors);
                sortedNeighbors.sort(String::compareTo);
                for (String neighbor : sortedNeighbors) {
                    if (!indices.containsKey(neighbor)) {
                        strongConnect(neighbor);
                        lowLink.put(node, Math.min(lowLink.get(node), lowLink.get(neighbor)));
                    } else if (onStack.contains(neighbor)) {
                        lowLink.put(node, Math.min(lowLink.get(node), indices.get(neighbor)));
                    }
                }
            }

            if (lowLink.get(node).equals(indices.get(node))) {
                List<String> component = new ArrayList<>();
                while (true) {
                    String member = stack.removeLast();
                    onStack.remove(member);
                    component.add(member);
                    if (member.equals(node)) {
                        break;
                    }
                }
                if (component.size() > 1) {
                    component.sort(String::compareTo);
                    cycles.add(List.copyOf(component));
                }
            }
        }
    }
}
