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
        List<List<String>> cycles = findCyclesInSources(sources);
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
     * Checks all production sources of a module for package-level dependency cycles with a strict
     * zero-cycle requirement.
     *
     * @param modulePath Gradle project path of the module (e.g. {@code :runtime})
     * @param sources production Java source files belonging to the module
     * @return formatted violation messages, or an empty list when the package graph is acyclic
     */
    public static List<String> checkModuleSources(String modulePath, List<JavaSourceScan.SourceFile> sources) {
        return checkModuleSources(modulePath, sources, List.of(), true);
    }

    /**
     * Checks all production sources of a module against a monotonic package-cycle ratchet baseline.
     *
     * <p>When {@code baselineCycles} is empty, any detected multi-package strongly connected
     * component is rejected. When {@code baselineCycles} is non-empty, every detected component
     * must be a subset of a recorded baseline component (preventing new cycles or expansion of
     * existing cycles). When {@code enforceExactBaseline} is {@code true}, any baseline component
     * that has been eliminated, shrunk, or split is also reported so the baseline is tightened and
     * architectural debt never ratchets back up.
     *
     * @param modulePath Gradle project path of the module (e.g. {@code :sdk})
     * @param sources production Java source files belonging to the module
     * @param baselineCycles recorded strongly connected components allowed as legacy baseline
     * @param enforceExactBaseline whether to require tightening when actual cycles are strictly
     *     smaller than the baseline (disabled in minimal fixture builds)
     * @return deterministic violation messages, or an empty list when the ratchet is satisfied
     */
    public static List<String> checkModuleSources(
            String modulePath,
            List<JavaSourceScan.SourceFile> sources,
            List<List<String>> baselineCycles,
            boolean enforceExactBaseline) {
        List<List<String>> actualCycles = findCyclesInSources(sources);
        return checkCyclesAgainstBaseline(modulePath, actualCycles, baselineCycles, enforceExactBaseline);
    }

    /**
     * Compares detected strongly connected components for a module against a recorded ratchet
     * baseline.
     *
     * @param modulePath Gradle project path of the module
     * @param actualCycles strongly connected components detected in the current sources
     * @param baselineCycles recorded baseline strongly connected components
     * @param enforceExactBaseline whether to report stale baselines that can now be tightened
     * @return deterministic violation messages, or an empty list when the ratchet is satisfied
     */
    public static List<String> checkCyclesAgainstBaseline(
            String modulePath,
            List<List<String>> actualCycles,
            List<List<String>> baselineCycles,
            boolean enforceExactBaseline) {
        List<List<String>> normalizedActual = normalizeCycles(actualCycles);
        List<List<String>> normalizedBaseline = normalizeCycles(baselineCycles);

        if (normalizedBaseline.isEmpty()) {
            List<String> violations = new ArrayList<>(normalizedActual.size());
            for (List<String> cycle : normalizedActual) {
                violations.add("Module package cycle detected in "
                        + modulePath
                        + ": "
                        + String.join(" <-> ", cycle)
                        + " (module must maintain an acyclic package graph)");
            }
            return violations;
        }

        List<Set<String>> baselineSets = new ArrayList<>(normalizedBaseline.size());
        for (List<String> baselineCycle : normalizedBaseline) {
            baselineSets.add(new TreeSet<>(baselineCycle));
        }

        List<String> violations = new ArrayList<>();
        for (List<String> actual : normalizedActual) {
            boolean containedInBaseline = false;
            for (Set<String> baselineSet : baselineSets) {
                if (baselineSet.containsAll(actual)) {
                    containedInBaseline = true;
                    break;
                }
            }
            if (containedInBaseline) {
                continue;
            }
            Set<String> overlappingBaselineMembers = new TreeSet<>();
            for (Set<String> baselineSet : baselineSets) {
                for (String pkg : actual) {
                    if (baselineSet.contains(pkg)) {
                        overlappingBaselineMembers.addAll(baselineSet);
                        break;
                    }
                }
            }
            if (overlappingBaselineMembers.isEmpty()) {
                violations.add("New module package cycle detected in "
                        + modulePath
                        + ": "
                        + String.join(" <-> ", actual)
                        + " (not in packageCycleBaselines in gradle/boundaries/ratchets.json)");
            } else {
                List<String> addedMembers = new ArrayList<>();
                for (String pkg : actual) {
                    if (!overlappingBaselineMembers.contains(pkg)) {
                        addedMembers.add(pkg);
                    }
                }
                if (addedMembers.isEmpty()) {
                    violations.add("Module package cycle merged across baselines in "
                            + modulePath
                            + ": "
                            + String.join(" <-> ", actual)
                            + " (merges previously separate packageCycleBaselines in gradle/boundaries/ratchets.json)");
                } else {
                    violations.add("Module package cycle expanded in "
                            + modulePath
                            + ": "
                            + String.join(" <-> ", actual)
                            + " (new member(s) outside baseline: "
                            + String.join(", ", addedMembers)
                            + ")");
                }
            }
        }

        if (enforceExactBaseline && violations.isEmpty() && !normalizedActual.equals(normalizedBaseline)) {
            Set<List<String>> actualSet = new LinkedHashSet<>(normalizedActual);
            for (List<String> baseline : normalizedBaseline) {
                if (!actualSet.contains(baseline)) {
                    violations.add("Stale package cycle baseline in "
                            + modulePath
                            + ": recorded "
                            + String.join(" <-> ", baseline)
                            + " no longer matches actual cycles; tighten packageCycleBaselines in"
                            + " gradle/boundaries/ratchets.json");
                }
            }
        }

        return violations;
    }

    /**
     * Extracts the intra-module package dependency graph from production sources and returns all
     * multi-package strongly connected components in deterministic order.
     *
     * @param sources production Java source files belonging to a single module
     * @return deterministic list of multi-package strongly connected components
     */
    public static List<List<String>> findCyclesInSources(List<JavaSourceScan.SourceFile> sources) {
        Map<String, Set<String>> adjacency = buildPackageAdjacency(sources);
        if (adjacency.size() <= 1) {
            return List.of();
        }
        return findCycles(adjacency);
    }

    /**
     * Builds the deterministic intra-module package dependency adjacency map from production
     * sources.
     *
     * <p>Every declared package in {@code sources} appears as a key in the returned map (ordered
     * lexicographically). Its value is the set of distinct other declared packages referenced by
     * files in that package (excluding self-edges).
     *
     * @param sources production Java source files belonging to a single module
     * @return deterministic directed package adjacency map
     */
    public static Map<String, Set<String>> buildPackageAdjacency(List<JavaSourceScan.SourceFile> sources) {
        Map<String, List<JavaSourceScan.SourceFile>> filesByPackage = new LinkedHashMap<>();
        for (JavaSourceScan.SourceFile source : sources) {
            String declaredPackage = extractDeclaredPackage(source.lines());
            if (declaredPackage != null) {
                filesByPackage
                        .computeIfAbsent(declaredPackage, ignored -> new ArrayList<>())
                        .add(source);
            }
        }
        Set<String> declaredPackages = filesByPackage.keySet();
        Map<String, Set<String>> adjacency = new TreeMap<>();
        for (String pkg : declaredPackages) {
            adjacency.put(pkg, new TreeSet<>());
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
        return adjacency;
    }

    private static List<List<String>> normalizeCycles(List<List<String>> rawCycles) {
        if (rawCycles == null || rawCycles.isEmpty()) {
            return List.of();
        }
        List<List<String>> normalized = new ArrayList<>(rawCycles.size());
        for (List<String> cycle : rawCycles) {
            TreeSet<String> sorted = new TreeSet<>(cycle);
            if (sorted.size() > 1) {
                normalized.add(List.copyOf(sorted));
            }
        }
        normalized.sort(Comparator.<List<String>>comparingInt(List::size)
                .reversed()
                .thenComparing(cycle -> String.join(",", cycle)));
        return List.copyOf(normalized);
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
