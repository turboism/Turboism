package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import dev.turboism.adapter.cubism.weaving.ReviewedMethodShape;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Offline materializer that extracts canonical {@link ReviewedMethodShape#read} bytecode shapes
 * across reviewed Cubism host JARs, writes minimal {@code expectedShapeSha256} digests + contiguous
 * version-range {@code overrides} into runtime {@code bytecode-contracts/*.json}, and atomically
 * writes full {@code expectedShape} token arrays into test-only {@code bytecode-contract-shapes/*.json}.
 */
public final class BytecodeContractShapeMaterializer {

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private BytecodeContractShapeMaterializer() {}

    record MaterializationReport(
            int contractsProcessed,
            int contractsUpdated,
            int methodsMaterialized,
            int shapeOverridesEmitted,
            int methodsSkipped) {}

    /**
     * CLI entry point: materializes {@code expectedShapeSha256} into runtime contracts and full
     * {@code expectedShape} arrays into test shape fixtures across all reviewed Cubism JARs.
     *
     * <p>Args: {@code [cubismRefRoot] [contractsDir] [shapesDir]}. Defaults to
     * {@code TURBOISM_CUBISM_REF_ROOT} / {@code TURBOISM_CUBISM_REF},
     * {@code runtime/src/main/resources/dev/turboism/mapping/bytecode-contracts}, and
     * {@code runtime/src/test/resources/dev/turboism/mapping/bytecode-contract-shapes}.</p>
     */
    public static void main(final String[] args) throws IOException {
        final Path refRoot = args.length >= 1 ? Path.of(args[0]) : resolveDefaultRefRoot();
        final Path contractsDir = args.length >= 2
                ? Path.of(args[1])
                : Path.of("runtime/src/main/resources/dev/turboism/mapping/bytecode-contracts");
        final Path shapesDir = args.length >= 3 ? Path.of(args[2]) : BytecodeContractShapeFixtures.DEFAULT_SHAPES_DIR;

        final Map<String, HostTableJarVerifier.JarInventory> inventories = loadReviewedInventories(refRoot);
        try {
            final MaterializationReport report =
                    materializeDirectory(contractsDir, shapesDir, inventories, BytecodeContractTable.DEFAULT_RESOLVER);
            System.out.printf(
                    "Materialized expectedShapeSha256 + test shape fixtures across %d versions: contractsProcessed=%d, "
                            + "contractsUpdated=%d, methodsMaterialized=%d, shapeOverridesEmitted=%d, methodsSkipped=%d%n",
                    inventories.size(),
                    report.contractsProcessed(),
                    report.contractsUpdated(),
                    report.methodsMaterialized(),
                    report.shapeOverridesEmitted(),
                    report.methodsSkipped());
        } finally {
            for (final HostTableJarVerifier.JarInventory inventory : inventories.values()) {
                inventory.close();
            }
        }
    }

    static MaterializationReport materializeDirectory(
            final Path contractsDir,
            final Path shapesDir,
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion,
            final BytecodeContractTable.ReferenceResolver resolver)
            throws IOException {
        final List<Path> contractFiles;
        try (Stream<Path> stream = Files.list(contractsDir)) {
            contractFiles = stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }
        int contractsProcessed = 0;
        int contractsUpdated = 0;
        int methodsMaterialized = 0;
        int shapeOverridesEmitted = 0;
        int methodsSkipped = 0;

        for (final Path contractPath : contractFiles) {
            final FileStats stats = materializeContractFile(contractPath, shapesDir, inventoriesByVersion, resolver);
            contractsProcessed++;
            if (stats.updated()) {
                contractsUpdated++;
            }
            methodsMaterialized += stats.methodsMaterialized();
            shapeOverridesEmitted += stats.shapeOverridesEmitted();
            methodsSkipped += stats.methodsSkipped();
        }

        return new MaterializationReport(
                contractsProcessed, contractsUpdated, methodsMaterialized, shapeOverridesEmitted, methodsSkipped);
    }

    record FileStats(boolean updated, int methodsMaterialized, int shapeOverridesEmitted, int methodsSkipped) {}

    static FileStats materializeContractFile(
            final Path contractPath,
            final Path shapesDir,
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion,
            final BytecodeContractTable.ReferenceResolver resolver)
            throws IOException {
        final String fileName = contractPath.getFileName().toString();
        final String originalJson = Files.readString(contractPath, StandardCharsets.UTF_8);
        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.parse(originalJson, fileName);
        final JsonNode rootNode = MAPPER.readTree(originalJson);
        if (!(rootNode instanceof ObjectNode rootObj)) {
            return new FileStats(false, 0, 0, 0);
        }
        final JsonNode methodsNode = rootObj.get("methods");
        if (!(methodsNode instanceof ObjectNode methodsObj)) {
            return new FileStats(false, 0, 0, 0);
        }

        final List<String> orderedVersions = List.copyOf(inventoriesByVersion.keySet());
        final ObjectNode fixtureMethodsObj = MAPPER.createObjectNode();
        int methodsMaterialized = 0;
        int shapeOverridesEmitted = 0;
        int methodsSkipped = 0;
        boolean runtimeModified = false;

        for (final Map.Entry<String, BytecodeContractTable.MethodContract> entry :
                contract.methods().entrySet()) {
            final String methodKey = entry.getKey();
            final BytecodeContractTable.MethodContract baseMethod = entry.getValue();
            final JsonNode rawMethodNode = methodsObj.get(methodKey);
            if (!(rawMethodNode instanceof ObjectNode methodObj)) {
                methodsSkipped++;
                continue;
            }

            final Map<String, List<String>> shapeByVersion = new LinkedHashMap<>();
            for (final String version : orderedVersions) {
                if (!contract.supportsVersion(version) || !baseMethod.supportsVersion(version)) {
                    continue;
                }
                final BytecodeContractTable.MethodContract resolved;
                try {
                    resolved = baseMethod.forVersion(version, resolver);
                } catch (final IllegalStateException ignored) {
                    continue;
                }
                final String rawOwner = resolved.owner();
                final String methodName = resolved.method();
                final String descriptor = resolved.descriptor();
                if (rawOwner == null
                        || BytecodeContractTable.WILDCARD.equals(rawOwner)
                        || methodName == null
                        || BytecodeContractTable.WILDCARD.equals(methodName)
                        || descriptor == null
                        || BytecodeContractTable.WILDCARD.equals(descriptor)) {
                    continue;
                }
                final String owner = rawOwner.replace('.', '/');
                if (!isHostOwner(owner)) {
                    continue;
                }
                final HostTableJarVerifier.JarInventory inventory = inventoriesByVersion.get(version);
                if (inventory == null) {
                    continue;
                }
                final byte[] classBytes = inventory.readClassBytes(owner);
                if (classBytes == null) {
                    continue;
                }
                final List<String> shape = ReviewedMethodShape.read(classBytes, owner, methodName, descriptor);
                if (shape != null) {
                    shapeByVersion.put(version, shape);
                }
            }

            if (shapeByVersion.isEmpty()) {
                methodsSkipped++;
                continue;
            }

            final List<String> baseShape = selectBaseShape(shapeByVersion, orderedVersions);
            final String baseShapeSha256 = ReviewedMethodShape.digest(baseShape);
            final ObjectNode existingOverrides = methodObj.get("overrides") instanceof ObjectNode ov ? ov : null;

            final Map<String, JsonNode> desiredPerVersion = new LinkedHashMap<>();
            final Map<String, JsonNode> desiredFixturePerVersion = new LinkedHashMap<>();
            for (final String version : orderedVersions) {
                final JsonNode existing = resolveExistingOverrideNode(existingOverrides, version);
                if (existing instanceof NullNode) {
                    desiredPerVersion.put(version, NullNode.getInstance());
                    continue;
                }
                final ObjectNode merged =
                        existing instanceof ObjectNode obj ? stripExpectedShapeFields(obj) : MAPPER.createObjectNode();
                final List<String> versionShape = shapeByVersion.get(version);
                if (versionShape != null && !versionShape.equals(baseShape)) {
                    merged.put("expectedShapeSha256", ReviewedMethodShape.digest(versionShape));
                    final ObjectNode fixtureOv = MAPPER.createObjectNode();
                    fixtureOv.set("expectedShape", BytecodeContractShapeFixtures.toArrayNode(versionShape));
                    desiredFixturePerVersion.put(version, fixtureOv);
                }
                if (!merged.isEmpty()) {
                    desiredPerVersion.put(version, merged);
                }
            }

            final ObjectNode compressedOverrides = compressOverrides(orderedVersions, desiredPerVersion);
            for (final Iterator<Map.Entry<String, JsonNode>> it = compressedOverrides.fields(); it.hasNext(); ) {
                final JsonNode val = it.next().getValue();
                if (val instanceof ObjectNode obj && obj.has("expectedShapeSha256")) {
                    shapeOverridesEmitted++;
                }
            }

            final ObjectNode compressedFixtureOverrides = compressOverrides(orderedVersions, desiredFixturePerVersion);
            final ObjectNode fixtureMethodNode = MAPPER.createObjectNode();
            fixtureMethodNode.set("expectedShape", BytecodeContractShapeFixtures.toArrayNode(baseShape));
            if (!compressedFixtureOverrides.isEmpty()) {
                fixtureMethodNode.set("overrides", compressedFixtureOverrides);
            }
            fixtureMethodsObj.set(methodKey, fixtureMethodNode);

            final JsonNode prevBaseShape = methodObj.get("expectedShape");
            final JsonNode prevBaseSha256 = methodObj.get("expectedShapeSha256");
            final JsonNode prevOverrides = methodObj.get("overrides");
            final JsonNode nextOverrides = compressedOverrides.isEmpty() ? null : compressedOverrides;

            if (prevBaseShape != null
                    || !Objects.equals(prevBaseSha256, TextNode.valueOf(baseShapeSha256))
                    || !Objects.equals(prevOverrides, nextOverrides)) {
                methodObj.remove("expectedShape");
                methodObj.put("expectedShapeSha256", baseShapeSha256);
                if (nextOverrides == null) {
                    methodObj.remove("overrides");
                } else {
                    methodObj.set("overrides", nextOverrides);
                }
                runtimeModified = true;
            }
            methodsMaterialized++;
        }

        boolean fixtureModified = false;
        if (!fixtureMethodsObj.isEmpty()) {
            final Path fixturePath = shapesDir.resolve(contract.contractId() + ".json");
            final ObjectNode fixtureRoot =
                    BytecodeContractShapeFixtures.buildFixtureDocument(contract.contractId(), fixtureMethodsObj);
            fixtureModified = BytecodeContractShapeFixtures.writeJsonAtomicallyIfChanged(fixturePath, fixtureRoot);
        }
        if (runtimeModified) {
            BytecodeContractShapeFixtures.writeJsonAtomicallyIfChanged(contractPath, rootObj);
        }
        return new FileStats(
                runtimeModified || fixtureModified, methodsMaterialized, shapeOverridesEmitted, methodsSkipped);
    }

    /**
     * Selects the most frequent shape across supported versions, breaking ties in favor of the
     * latest chronological Cubism version so the base shape stays aligned with current releases.
     */
    static List<String> selectBaseShape(
            final Map<String, List<String>> shapeByVersion, final List<String> orderedVersions) {
        final Map<List<String>, Integer> counts = new LinkedHashMap<>();
        final Map<List<String>, Integer> latestIndex = new LinkedHashMap<>();
        for (int i = 0; i < orderedVersions.size(); i++) {
            final List<String> shape = shapeByVersion.get(orderedVersions.get(i));
            if (shape != null) {
                counts.merge(shape, 1, Integer::sum);
                latestIndex.put(shape, i);
            }
        }
        List<String> best = null;
        int bestCount = -1;
        int bestLatest = -1;
        for (final Map.Entry<List<String>, Integer> entry : counts.entrySet()) {
            final int count = entry.getValue();
            final int latest = latestIndex.getOrDefault(entry.getKey(), -1);
            if (count > bestCount || (count == bestCount && latest > bestLatest)) {
                best = entry.getKey();
                bestCount = count;
                bestLatest = latest;
            }
        }
        return best == null ? List.of() : best;
    }

    /**
     * Resolves the single matching raw JSON override node for {@code version} using the exact same
     * precedence rules as {@link BytecodeContractTable.MethodContract#forVersion}: exact match
     * beats range match, and the first matching range wins.
     */
    private static JsonNode resolveExistingOverrideNode(final ObjectNode overrides, final String version) {
        if (overrides == null || overrides.isEmpty()) {
            return null;
        }
        if (overrides.has(version)) {
            return overrides.get(version);
        }
        for (final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields(); it.hasNext(); ) {
            final Map.Entry<String, JsonNode> entry = it.next();
            final String selector = entry.getKey();
            if (selector.contains("..") && matchesRange(selector, version)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static boolean matchesRange(final String range, final String version) {
        final int sep = range.indexOf("..");
        if (sep <= 0 || sep + 2 >= range.length()) {
            return false;
        }
        final String min = range.substring(0, sep);
        final String max = range.substring(sep + 2);
        return compareVersions(version, min) >= 0 && compareVersions(version, max) <= 0;
    }

    private static int compareVersions(final String left, final String right) {
        final String[] l = left.split("\\.");
        final String[] r = right.split("\\.");
        final int len = Math.max(l.length, r.length);
        for (int i = 0; i < len; i++) {
            final int lv = i < l.length ? parseIntSafe(l[i]) : 0;
            final int rv = i < r.length ? parseIntSafe(r[i]) : 0;
            if (lv != rv) {
                return Integer.compare(lv, rv);
            }
        }
        return 0;
    }

    private static int parseIntSafe(final String part) {
        try {
            return Integer.parseInt(part);
        } catch (final NumberFormatException ignored) {
            return 0;
        }
    }

    private static ObjectNode stripExpectedShapeFields(final ObjectNode source) {
        final ObjectNode copy = source.deepCopy();
        copy.remove("expectedShape");
        copy.remove("expectedShapeSha256");
        return copy;
    }

    private static ObjectNode compressOverrides(
            final List<String> orderedVersions, final Map<String, JsonNode> desiredPerVersion) {
        final ObjectNode out = MAPPER.createObjectNode();
        int i = 0;
        while (i < orderedVersions.size()) {
            final String startVersion = orderedVersions.get(i);
            final JsonNode value = desiredPerVersion.get(startVersion);
            if (value == null) {
                i++;
                continue;
            }
            int j = i;
            while (j + 1 < orderedVersions.size()
                    && Objects.equals(value, desiredPerVersion.get(orderedVersions.get(j + 1)))) {
                j++;
            }
            final String key = i == j ? startVersion : startVersion + ".." + orderedVersions.get(j);
            out.set(key, value.deepCopy());
            i = j + 1;
        }
        return out;
    }

    private static boolean isHostOwner(final String owner) {
        return HostClassClassifier.defaultPolicy().isHostOwner(owner);
    }

    private static Path resolveDefaultRefRoot() {
        for (final String env : List.of("TURBOISM_CUBISM_REF_ROOT", "TURBOISM_CUBISM_REF")) {
            final String value = System.getenv(env);
            if (value != null && !value.isBlank()) {
                return Path.of(value);
            }
        }
        throw new IllegalStateException("Set TURBOISM_CUBISM_REF_ROOT or pass cubismRefRoot as args[0]");
    }

    private static Map<String, HostTableJarVerifier.JarInventory> loadReviewedInventories(final Path refRoot)
            throws IOException {
        final Map<String, HostTableJarVerifier.JarInventory> inventories = new LinkedHashMap<>();
        try {
            for (final HostArtifactDigest digest : ReviewedHostArtifacts.all()) {
                final String version =
                        ReviewedHostArtifacts.cubismVersionOf(digest).orElseThrow();
                final Path versionDir = refRoot.resolve(version);
                final List<Path> jars;
                try (Stream<Path> stream = Files.list(versionDir)) {
                    jars = stream.filter(Files::isRegularFile)
                            .filter(p -> p.getFileName().toString().endsWith(".jar"))
                            .sorted()
                            .toList();
                }
                if (jars.isEmpty()) {
                    throw new IOException("Missing reviewed Cubism JARs for " + version + " under " + versionDir);
                }
                inventories.put(version, HostTableJarVerifier.JarInventory.fromJars(jars));
            }
            return Collections.unmodifiableMap(inventories);
        } catch (final IOException | RuntimeException failure) {
            for (final HostTableJarVerifier.JarInventory inventory : inventories.values()) {
                inventory.close();
            }
            throw failure;
        }
    }
}
