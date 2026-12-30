package dev.turboism.gradle.internal.boundary;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Monotonic cross-package coupling ratchet checker for governed core modules.
 *
 * <p>Evaluates outgoing (efferent) and incoming (afferent) intra-module cross-package edge counts
 * for selected hub packages against recorded upper bounds in {@code gradle/boundaries/ratchets.json}.
 * When {@code enforceExactBaseline} is {@code true}, any limit that is strictly looser than the
 * current edge count is also rejected so ratchets tighten monotonically over time.
 */
public final class PackageCouplingRatchetChecker {

    private PackageCouplingRatchetChecker() {}

    /**
     * Upper-bound coupling limits for a single package within a module.
     *
     * @param maxOutgoing optional maximum number of distinct intra-module packages this package may reference
     * @param maxIncoming optional maximum number of distinct intra-module packages that may reference this package
     */
    public record PackageEdgeLimit(Integer maxOutgoing, Integer maxIncoming) {}

    /**
     * Evaluates cross-package edge-count ratchets for a module directly from its production sources.
     *
     * @param modulePath Gradle project path of the module (e.g. {@code :sdk})
     * @param sources production Java source files belonging to the module
     * @param limits recorded per-package edge limits for this module
     * @param enforceExactBaseline whether to require tightening when actual counts are strictly below limits
     * @return deterministic violation messages, or an empty list when all ratchets are satisfied
     */
    public static List<String> checkModuleSources(
            String modulePath,
            List<JavaSourceScan.SourceFile> sources,
            Map<String, PackageEdgeLimit> limits,
            boolean enforceExactBaseline) {
        if (limits == null || limits.isEmpty()) {
            return List.of();
        }
        Map<String, Set<String>> adjacency = PackageAcyclicityChecker.buildPackageAdjacency(sources);
        return checkAdjacency(modulePath, adjacency, limits, enforceExactBaseline);
    }

    /**
     * Evaluates cross-package edge-count ratchets against a precomputed directed package adjacency map.
     *
     * @param modulePath Gradle project path of the module (e.g. {@code :sdk})
     * @param adjacency directed package adjacency map (source package to distinct target packages)
     * @param limits recorded per-package edge limits for this module
     * @param enforceExactBaseline whether to require tightening when actual counts are strictly below limits
     * @return deterministic violation messages, or an empty list when all ratchets are satisfied
     */
    public static List<String> checkAdjacency(
            String modulePath,
            Map<String, Set<String>> adjacency,
            Map<String, PackageEdgeLimit> limits,
            boolean enforceExactBaseline) {
        if (limits == null || limits.isEmpty()) {
            return List.of();
        }
        Map<String, Set<String>> incoming = new TreeMap<>();
        for (String pkg : adjacency.keySet()) {
            incoming.put(pkg, new TreeSet<>());
        }
        for (Map.Entry<String, Set<String>> entry : adjacency.entrySet()) {
            String src = entry.getKey();
            Set<String> targets = entry.getValue();
            if (targets == null) {
                continue;
            }
            for (String target : targets) {
                if (!target.equals(src)) {
                    incoming.computeIfAbsent(target, ignored -> new TreeSet<>()).add(src);
                }
            }
        }

        List<String> violations = new ArrayList<>();
        TreeMap<String, PackageEdgeLimit> sortedLimits = new TreeMap<>(limits);
        for (Map.Entry<String, PackageEdgeLimit> entry : sortedLimits.entrySet()) {
            String pkg = entry.getKey();
            PackageEdgeLimit limit = entry.getValue();
            if (!adjacency.containsKey(pkg)) {
                if (enforceExactBaseline) {
                    violations.add("Stale packageEdgeRatchets entry in "
                            + modulePath
                            + ": package "
                            + pkg
                            + " does not exist in module sources; remove it from gradle/boundaries/ratchets.json");
                }
                continue;
            }
            int actualOutgoing = countDistinctNonSelf(pkg, adjacency.get(pkg));
            int actualIncoming = incoming.getOrDefault(pkg, Set.of()).size();
            if (limit.maxOutgoing() != null) {
                if (actualOutgoing > limit.maxOutgoing()) {
                    violations.add("Package outgoing coupling ratchet exceeded in "
                            + modulePath
                            + " for "
                            + pkg
                            + ": "
                            + actualOutgoing
                            + " outgoing cross-package edge(s) exceed limit "
                            + limit.maxOutgoing()
                            + " (avoid adding new cross-package dependencies from this hub)");
                } else if (enforceExactBaseline && actualOutgoing < limit.maxOutgoing()) {
                    violations.add("Package outgoing coupling ratchet in "
                            + modulePath
                            + " for "
                            + pkg
                            + " can be tightened: actual "
                            + actualOutgoing
                            + " < limit "
                            + limit.maxOutgoing()
                            + "; tighten packageEdgeRatchets in gradle/boundaries/ratchets.json");
                }
            }
            if (limit.maxIncoming() != null) {
                if (actualIncoming > limit.maxIncoming()) {
                    violations.add("Package incoming coupling ratchet exceeded in "
                            + modulePath
                            + " for "
                            + pkg
                            + ": "
                            + actualIncoming
                            + " incoming cross-package edge(s) exceed limit "
                            + limit.maxIncoming()
                            + " (avoid adding new cross-package dependencies onto this hub)");
                } else if (enforceExactBaseline && actualIncoming < limit.maxIncoming()) {
                    violations.add("Package incoming coupling ratchet in "
                            + modulePath
                            + " for "
                            + pkg
                            + " can be tightened: actual "
                            + actualIncoming
                            + " < limit "
                            + limit.maxIncoming()
                            + "; tighten packageEdgeRatchets in gradle/boundaries/ratchets.json");
                }
            }
        }
        return violations;
    }

    private static int countDistinctNonSelf(String pkg, Set<String> targets) {
        if (targets == null || targets.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (String target : targets) {
            if (!target.equals(pkg)) {
                count++;
            }
        }
        return count;
    }
}
