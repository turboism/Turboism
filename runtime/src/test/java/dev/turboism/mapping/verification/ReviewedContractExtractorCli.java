package dev.turboism.mapping.verification;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Deterministic 21-JAR extraction CLI reusing {@link ReviewedMethodShape},
 * {@link HostTableJarVerifier.JarInventory}, and {@link BytecodeContractJarVerifier} to extract:
 * <ul>
 *   <li>{@code extract-expected-shape}: versioned {@code expectedShape} arrays for bytecode contracts
 *       and {@code bytecode-contract-expected-shape-baseline.json}.</li>
 *   <li>{@code extract-class-identity}: non-boilerplate {@code ClassIdentityContract}s for bare
 *       {@code sidecar.tables} class entries and weak {@code sidecar.catalog} symbols.</li>
 *   <li>{@code extract-descriptors}: exact JVM {@code descriptor}s for missing-descriptor members in
 *       {@code host-table-member-bindings.json} and {@code host-table-descriptor-coverage-baseline.json}.</li>
 * </ul>
 */
public final class ReviewedContractExtractorCli {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> BOILERPLATE_SUPERS = Set.of("java/lang/Object", "java/lang/Enum");
    private static final Set<String> BOILERPLATE_METHODS =
            Set.of("toString", "finalize", "hashCode", "equals", "clone", "values", "valueOf", "name", "ordinal");

    private ReviewedContractExtractorCli() {}

    public static void main(final String[] args) throws Exception {
        if (args.length == 0) {
            printUsage();
            System.exit(2);
        }
        final String command = args[0];
        String refRootArg = System.getProperty("turboism.cubismRefRoot", System.getenv("TURBOISM_CUBISM_REF_ROOT"));
        final Set<String> contractsFilter = new LinkedHashSet<>();
        final Set<String> fullShapeContracts = new LinkedHashSet<>();
        final Set<String> tablesFilter = new LinkedHashSet<>();
        boolean allContracts = false;
        boolean write = false;
        boolean refreshBaseline = false;
        boolean diagnoseMismatches = false;
        boolean highRiskOnly = false;
        int digestThreshold = Integer.MAX_VALUE;
        int maxEntries = Integer.MAX_VALUE;

        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--ref-root" -> refRootArg = args[++i];
                case "--contracts" -> contractsFilter.addAll(splitCsv(args[++i]));
                case "--all" -> allContracts = true;
                case "--full-shape-contracts" -> fullShapeContracts.addAll(splitCsv(args[++i]));
                case "--digest-threshold" -> digestThreshold = Integer.parseInt(args[++i]);
                case "--diagnose-mismatches" -> diagnoseMismatches = true;
                case "--tables" -> tablesFilter.addAll(splitCsv(args[++i]));
                case "--write" -> write = true;
                case "--refresh-baseline" -> refreshBaseline = true;
                case "--high-risk-only" -> highRiskOnly = true;
                case "--max-entries" -> maxEntries = Integer.parseInt(args[++i]);
                default -> {
                    System.err.println("Unknown option: " + args[i]);
                    printUsage();
                    System.exit(2);
                }
            }
        }
        if (refRootArg == null || refRootArg.isBlank()) {
            throw new IllegalArgumentException(
                    "Set --ref-root <dir>, -Dturboism.cubismRefRoot=<dir>, or TURBOISM_CUBISM_REF_ROOT");
        }

        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final Path refRoot = Path.of(refRootArg);
        final Map<String, HostTableJarVerifier.JarInventory> inventories =
                loadReviewedInventories(projectRoot, refRoot);
        try {
            switch (command) {
                case "extract-expected-shape" ->
                    extractExpectedShape(
                            projectRoot,
                            inventories,
                            contractsFilter,
                            allContracts,
                            fullShapeContracts,
                            digestThreshold,
                            diagnoseMismatches,
                            refreshBaseline,
                            write);
                case "extract-class-identity" -> extractClassIdentity(projectRoot, inventories, write);
                case "extract-descriptors" ->
                    extractDescriptors(projectRoot, inventories, tablesFilter, highRiskOnly, maxEntries, write);
                default -> {
                    System.err.println("Unknown command: " + command);
                    printUsage();
                    System.exit(2);
                }
            }
        } finally {
            for (final HostTableJarVerifier.JarInventory inv : inventories.values()) {
                inv.close();
            }
        }
    }

    private static void printUsage() {
        System.err.println("Usage: ReviewedContractExtractorCli <command> [options]");
        System.err.println("Commands:");
        System.err.println(
                "  extract-expected-shape [--contracts id1,id2 | --all] [--digest-threshold N] [--full-shape-contracts id1,id2] [--diagnose-mismatches] [--refresh-baseline] [--write] [--ref-root dir]");
        System.err.println("  extract-class-identity [--write] [--ref-root dir]");
        System.err.println(
                "  extract-descriptors [--tables t1,t2] [--high-risk-only] [--max-entries N] [--write] [--ref-root dir]");
    }

    private static List<String> splitCsv(final String csv) {
        final List<String> out = new ArrayList<>();
        for (final String part : csv.split(",")) {
            final String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static Map<String, HostTableJarVerifier.JarInventory> loadReviewedInventories(
            final Path projectRoot, final Path refRoot) throws IOException {
        final Path reviewedReleasesPath = projectRoot.resolve("compatibility/cubism/reviewed-releases.json");
        final JsonNode releases = MAPPER.readTree(reviewedReleasesPath.toFile()).path("releases");
        final Map<String, HostTableJarVerifier.JarInventory> inventories = new LinkedHashMap<>();
        for (final JsonNode release : releases) {
            final String version = release.path("version").asText();
            final List<Path> jars = new ArrayList<>();
            jars.add(refRoot.resolve(version)
                    .resolve(release.path("artifact").path("name").asText()));
            for (final JsonNode companion : release.path("companionArtifacts")) {
                jars.add(refRoot.resolve(version).resolve(companion.path("name").asText()));
            }
            inventories.put(version, HostTableJarVerifier.JarInventory.fromJars(jars));
        }
        return inventories;
    }

    // -------------------------------------------------------------------------
    // 1. extract-expected-shape
    // -------------------------------------------------------------------------

    private static void extractExpectedShape(
            final Path projectRoot,
            final Map<String, HostTableJarVerifier.JarInventory> inventories,
            final Set<String> contractsFilter,
            final boolean allContracts,
            final Set<String> fullShapeContracts,
            final int digestThreshold,
            final boolean diagnoseMismatches,
            final boolean refreshBaseline,
            final boolean write)
            throws IOException {
        final Path contractsDir =
                projectRoot.resolve("runtime/src/main/resources/dev/turboism/mapping/bytecode-contracts");
        final List<String> allVersions = List.copyOf(inventories.keySet());
        final Set<String> targetContractIds = new LinkedHashSet<>(contractsFilter);
        if (allContracts) {
            try (Stream<Path> stream = Files.list(contractsDir)) {
                stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .forEach(p -> {
                            final String fn = p.getFileName().toString();
                            targetContractIds.add(fn.substring(0, fn.length() - ".json".length()));
                        });
            }
        }

        if (diagnoseMismatches) {
            final Set<String> diagIds =
                    targetContractIds.isEmpty() ? listAllContractIds(contractsDir) : targetContractIds;
            diagnoseExpectedShapeMismatches(contractsDir, inventories, allVersions, diagIds);
            return;
        }

        int contractsUpdated = 0;
        int methodsUpdated = 0;
        int digestMethods = 0;
        int fullShapeMethods = 0;

        if (!targetContractIds.isEmpty()) {
            for (final String contractId : targetContractIds) {
                final Path contractPath = contractsDir.resolve(contractId + ".json");
                if (!Files.isRegularFile(contractPath)) {
                    throw new IllegalArgumentException("Contract file not found: " + contractPath);
                }
                final String rawJson = Files.readString(contractPath, StandardCharsets.UTF_8);
                final BytecodeContractTable.BytecodeContract parsed = BytecodeContractTable.parse(
                        rawJson, contractPath.getFileName().toString());
                final ObjectNode rootNode = (ObjectNode) MAPPER.readTree(rawJson);
                final ObjectNode methodsNode = (ObjectNode) rootNode.get("methods");
                boolean fileModified = false;

                for (final Map.Entry<String, BytecodeContractTable.MethodContract> entry :
                        parsed.methods().entrySet()) {
                    final String methodKey = entry.getKey();
                    final BytecodeContractTable.MethodContract methodContract = entry.getValue();
                    final Map<String, List<String>> shapeByVersion = new LinkedHashMap<>();

                    for (final String version : allVersions) {
                        if (!parsed.supportsVersion(version) || !methodContract.supportsVersion(version)) {
                            continue;
                        }
                        final BytecodeContractTable.MethodContract resolved =
                                methodContract.forVersion(version, BytecodeContractTable.DEFAULT_RESOLVER);
                        final String owner =
                                resolved.owner() != null ? resolved.owner().replace('.', '/') : null;
                        final String mName = resolved.method();
                        final String mDesc = resolved.descriptor();
                        if (owner == null
                                || (!owner.startsWith("com/live2d/") && !owner.startsWith("jp/noids/"))
                                || mName == null
                                || mDesc == null
                                || BytecodeContractTable.WILDCARD.equals(owner)
                                || BytecodeContractTable.WILDCARD.equals(mName)
                                || BytecodeContractTable.WILDCARD.equals(mDesc)) {
                            continue;
                        }
                        final byte[] bytes = inventories.get(version).readClassBytes(owner);
                        if (bytes == null) {
                            throw new IllegalStateException("Missing class " + owner + " in " + version + " for "
                                    + contractId + "#" + methodKey);
                        }
                        final List<String> shape = ReviewedMethodShape.read(bytes, owner, mName, mDesc);
                        if (shape == null) {
                            continue;
                        }
                        shapeByVersion.put(version, shape);
                    }

                    if (shapeByVersion.isEmpty()) {
                        continue;
                    }

                    final List<String> supportedVersions = List.copyOf(shapeByVersion.keySet());
                    final List<String> baseShape =
                            shapeByVersion.get(supportedVersions.get(supportedVersions.size() - 1));
                    int maxLen = 0;
                    for (final List<String> shape : shapeByVersion.values()) {
                        maxLen = Math.max(maxLen, shape.size());
                    }
                    final boolean useDigest = !fullShapeContracts.contains(contractId) && maxLen > digestThreshold;

                    final ObjectNode methodNode = (ObjectNode) methodsNode.get(methodKey);
                    final Map<String, JsonNode> nonBaseByVersion = new LinkedHashMap<>();
                    if (useDigest) {
                        final String baseDigest = BytecodeContractTable.computeShapeDigest(baseShape);
                        methodNode.remove("expectedShape");
                        methodNode.put("expectedShapeDigest", baseDigest);
                        for (final String version : supportedVersions) {
                            final String digest = BytecodeContractTable.computeShapeDigest(shapeByVersion.get(version));
                            if (!digest.equals(baseDigest)) {
                                nonBaseByVersion.put(
                                        version, MAPPER.getNodeFactory().textNode(digest));
                            }
                        }
                        applyVersionedShapeOverrides(
                                methodNode, allVersions, nonBaseByVersion, "expectedShapeDigest", "expectedShape");
                        digestMethods++;
                    } else {
                        methodNode.remove("expectedShapeDigest");
                        methodNode.set("expectedShape", toStringArray(baseShape));
                        for (final String version : supportedVersions) {
                            final List<String> shape = shapeByVersion.get(version);
                            if (!shape.equals(baseShape)) {
                                nonBaseByVersion.put(version, toStringArray(shape));
                            }
                        }
                        applyVersionedShapeOverrides(
                                methodNode, allVersions, nonBaseByVersion, "expectedShape", "expectedShapeDigest");
                        fullShapeMethods++;
                    }
                    fileModified = true;
                    methodsUpdated++;
                    System.out.println("Extracted "
                            + (useDigest ? "expectedShapeDigest" : "expectedShape")
                            + " for "
                            + contractId
                            + "#"
                            + methodKey
                            + " (versions="
                            + shapeByVersion.size()
                            + ", baseLen="
                            + baseShape.size()
                            + ", variantVersions="
                            + nonBaseByVersion.size()
                            + ")");
                }

                if (fileModified) {
                    contractsUpdated++;
                    if (write) {
                        writePrettyJson(contractPath, rootNode);
                    }
                }
            }
        }

        if (refreshBaseline) {
            final List<Path> allContractFiles;
            try (Stream<Path> stream = Files.list(contractsDir)) {
                allContractFiles = stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .toList();
            }
            final BytecodeContractJarVerifier.VerificationResult result =
                    BytecodeContractJarVerifier.verifyInventories(inventories, allContractFiles);
            if (!result.isSuccess()) {
                throw new IllegalStateException(result.formatFailureSummary());
            }
            final ObjectNode baselineRoot = MAPPER.createObjectNode();
            baselineRoot.put("format", "turboism.bytecode-contract-expected-shape-baseline/v1");
            baselineRoot.put("schemaVersion", 1);
            final ArrayNode arr = baselineRoot.putArray("missingExpectedShapeEntries");
            for (final String missing : result.missingExpectedShapeEntries()) {
                arr.add(missing);
            }
            final Path baselinePath =
                    projectRoot.resolve("scripts/verification-sources/bytecode-contract-expected-shape-baseline.json");
            System.out.println("Refreshed expectedShape baseline: "
                    + result.missingExpectedShapeEntries().size()
                    + " missing entries");
            if (write) {
                writePrettyJson(baselinePath, baselineRoot);
            }
        }

        System.out.println("extract-expected-shape complete: contractsUpdated="
                + contractsUpdated
                + ", methodsUpdated="
                + methodsUpdated
                + ", fullShapeMethods="
                + fullShapeMethods
                + ", digestMethods="
                + digestMethods
                + ", write="
                + write);
    }

    private static Set<String> listAllContractIds(final Path contractsDir) throws IOException {
        final Set<String> ids = new LinkedHashSet<>();
        try (Stream<Path> stream = Files.list(contractsDir)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .forEach(p -> {
                        final String fn = p.getFileName().toString();
                        ids.add(fn.substring(0, fn.length() - ".json".length()));
                    });
        }
        return ids;
    }

    private static void diagnoseExpectedShapeMismatches(
            final Path contractsDir,
            final Map<String, HostTableJarVerifier.JarInventory> inventories,
            final List<String> allVersions,
            final Set<String> contractIds)
            throws IOException {
        int mismatches = 0;
        for (final String contractId : contractIds) {
            final Path contractPath = contractsDir.resolve(contractId + ".json");
            if (!Files.isRegularFile(contractPath)) {
                throw new IllegalArgumentException("Contract file not found: " + contractPath);
            }
            final String rawJson = Files.readString(contractPath, StandardCharsets.UTF_8);
            final BytecodeContractTable.BytecodeContract parsed = BytecodeContractTable.parse(
                    rawJson, contractPath.getFileName().toString());
            for (final Map.Entry<String, BytecodeContractTable.MethodContract> entry :
                    parsed.methods().entrySet()) {
                final String methodKey = entry.getKey();
                final BytecodeContractTable.MethodContract methodContract = entry.getValue();
                List<String> referenceShape = null;
                for (final String version : allVersions) {
                    if (!parsed.supportsVersion(version) || !methodContract.supportsVersion(version)) {
                        continue;
                    }
                    final BytecodeContractTable.MethodContract resolved =
                            methodContract.forVersion(version, BytecodeContractTable.DEFAULT_RESOLVER);
                    final String owner =
                            resolved.owner() != null ? resolved.owner().replace('.', '/') : null;
                    if (owner == null
                            || (!owner.startsWith("com/live2d/") && !owner.startsWith("jp/noids/"))
                            || BytecodeContractTable.WILDCARD.equals(owner)
                            || BytecodeContractTable.WILDCARD.equals(resolved.method())
                            || BytecodeContractTable.WILDCARD.equals(resolved.descriptor())) {
                        continue;
                    }
                    final byte[] bytes = inventories.get(version).readClassBytes(owner);
                    if (bytes == null) {
                        continue;
                    }
                    final List<String> observed =
                            ReviewedMethodShape.read(bytes, owner, resolved.method(), resolved.descriptor());
                    if (observed == null) {
                        continue;
                    }
                    final String observedDigest = BytecodeContractTable.computeShapeDigest(observed);
                    if (resolved.hasExpectedShape()) {
                        final List<String> expected = resolved.expectedShape();
                        if (!expected.equals(observed)) {
                            mismatches++;
                            final int firstDiff = firstDiffIndex(expected, observed);
                            System.out.println("MISMATCH " + contractId + "#" + methodKey + " [" + version
                                    + "] firstDiff=" + firstDiff
                                    + " expectedToken=" + tokenAt(expected, firstDiff)
                                    + " observedToken=" + tokenAt(observed, firstDiff)
                                    + " expectedDigest=" + BytecodeContractTable.computeShapeDigest(expected)
                                    + " observedDigest=" + observedDigest);
                        } else if (referenceShape == null) {
                            referenceShape = observed;
                        }
                    } else if (resolved.hasExpectedShapeDigest()) {
                        final String expectedDigest = resolved.expectedShapeDigest();
                        if (!expectedDigest.equals(observedDigest)) {
                            mismatches++;
                            final String diffInfo;
                            if (referenceShape != null) {
                                final int firstDiff = firstDiffIndex(referenceShape, observed);
                                diffInfo = " firstDiffVsRef=" + firstDiff
                                        + " refToken=" + tokenAt(referenceShape, firstDiff)
                                        + " observedToken=" + tokenAt(observed, firstDiff);
                            } else {
                                diffInfo = "";
                            }
                            System.out.println("MISMATCH " + contractId + "#" + methodKey + " [" + version
                                    + "] expectedDigest=" + expectedDigest
                                    + " observedDigest=" + observedDigest
                                    + " observedSize=" + observed.size()
                                    + diffInfo);
                        } else if (referenceShape == null) {
                            referenceShape = observed;
                        }
                    }
                }
            }
        }
        System.out.println("diagnose-mismatches complete: mismatches=" + mismatches);
    }

    private static int firstDiffIndex(final List<String> a, final List<String> b) {
        final int minLen = Math.min(a.size(), b.size());
        for (int i = 0; i < minLen; i++) {
            if (!a.get(i).equals(b.get(i))) {
                return i;
            }
        }
        return minLen;
    }

    private static String tokenAt(final List<String> tokens, final int index) {
        return index < tokens.size() ? tokens.get(index) : "<end>";
    }

    private static void applyVersionedShapeOverrides(
            final ObjectNode targetNode,
            final List<String> allVersions,
            final Map<String, JsonNode> nonBaseValuesByVersion,
            final String activeFieldName,
            final String staleFieldName) {
        // Expand existing overrides per version so we never clobber existing descriptor/owner overrides,
        // while removing stale expectedShape / expectedShapeDigest entries.
        final Map<String, ObjectNode> existingPatchByVersion = new LinkedHashMap<>();
        final JsonNode existingOverrides = targetNode.get("overrides");
        if (existingOverrides != null && existingOverrides.isObject()) {
            for (final String version : allVersions) {
                ObjectNode merged = null;
                boolean explicitlyNull = false;
                final Iterator<Map.Entry<String, JsonNode>> it = existingOverrides.fields();
                while (it.hasNext()) {
                    final Map.Entry<String, JsonNode> ov = it.next();
                    if (!matchesVersionSpec(version, ov.getKey())) {
                        continue;
                    }
                    if (ov.getValue() == null || ov.getValue().isNull()) {
                        merged = null;
                        explicitlyNull = true;
                        continue;
                    }
                    if (ov.getValue().isObject()) {
                        explicitlyNull = false;
                        if (merged == null) {
                            merged = MAPPER.createObjectNode();
                        }
                        merged.setAll((ObjectNode) ov.getValue().deepCopy());
                    }
                }
                if (explicitlyNull) {
                    existingPatchByVersion.put(version, null);
                } else if (merged != null) {
                    merged.remove(activeFieldName);
                    merged.remove(staleFieldName);
                    if (!merged.isEmpty()) {
                        existingPatchByVersion.put(version, merged);
                    }
                }
            }
        }

        // Apply non-base values into per-version patch map.
        for (final Map.Entry<String, JsonNode> e : nonBaseValuesByVersion.entrySet()) {
            final String version = e.getKey();
            final ObjectNode patch =
                    existingPatchByVersion.computeIfAbsent(version, ignored -> MAPPER.createObjectNode());
            if (patch != null) {
                patch.set(activeFieldName, e.getValue());
            }
        }

        // Re-group contiguous identical patches into compact range keys.
        final ObjectNode rebuiltOverrides = MAPPER.createObjectNode();
        int idx = 0;
        while (idx < allVersions.size()) {
            final String v = allVersions.get(idx);
            if (!existingPatchByVersion.containsKey(v)) {
                idx++;
                continue;
            }
            final ObjectNode patch = existingPatchByVersion.get(v);
            int end = idx;
            while (end + 1 < allVersions.size()) {
                final String nextV = allVersions.get(end + 1);
                if (!existingPatchByVersion.containsKey(nextV)) {
                    break;
                }
                if (!Objects.equals(patch, existingPatchByVersion.get(nextV))) {
                    break;
                }
                end++;
            }
            final String key = idx == end ? allVersions.get(idx) : allVersions.get(idx) + ".." + allVersions.get(end);
            if (patch == null) {
                rebuiltOverrides.putNull(key);
            } else {
                rebuiltOverrides.set(key, patch);
            }
            idx = end + 1;
        }
        if (rebuiltOverrides.isEmpty()) {
            targetNode.remove("overrides");
        } else {
            targetNode.set("overrides", rebuiltOverrides);
        }
    }

    // -------------------------------------------------------------------------
    // 2. extract-class-identity
    // -------------------------------------------------------------------------

    private static void extractClassIdentity(
            final Path projectRoot,
            final Map<String, HostTableJarVerifier.JarInventory> inventories,
            final boolean write)
            throws IOException {
        final List<String> allVersions = List.copyOf(inventories.keySet());
        final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
        final Path catalogPath = resourcesRoot.resolve("mapping/host-class-catalog.json");
        final Path hostSymbolsPath = resourcesRoot.resolve("mapping/host-symbols.json");
        final Path targetClassesDir = resourcesRoot.resolve("adapter/cubism/target-classes");
        final Path sidecarPath = projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");

        final JsonNode catalogRoot = MAPPER.readTree(catalogPath.toFile());
        final ObjectNode sidecarRoot = (ObjectNode) MAPPER.readTree(sidecarPath.toFile());
        final ObjectNode sidecarCatalog = (ObjectNode) sidecarRoot.get("catalog");
        final ObjectNode sidecarTables = (ObjectNode) sidecarRoot.get("tables");

        int catalogUpdated = 0;
        int tablesUpdated = 0;

        // 2a. Fix weak catalog symbols
        final JsonNode symbolsNode = catalogRoot.get("symbols");
        final Iterator<String> symbolNames = symbolsNode.fieldNames();
        while (symbolNames.hasNext()) {
            final String symbolId = symbolNames.next();
            final JsonNode existing = sidecarCatalog.get(symbolId);
            final Map<String, String> classByVersion = new LinkedHashMap<>();
            for (final String version : allVersions) {
                final String resolved = resolveCatalogClass(symbolsNode.get(symbolId), version);
                if (resolved != null && !resolved.isBlank()) {
                    classByVersion.put(version, resolved.replace('.', '/'));
                }
            }
            if (isStrongIdentityForVersions(existing, classByVersion.keySet())) {
                continue;
            }
            final ObjectNode contract =
                    buildStrongClassIdentityContract(classByVersion, inventories, allVersions, false);
            sidecarCatalog.set(symbolId, contract);
            catalogUpdated++;
            System.out.println("Extracted ClassIdentityContract for catalog." + symbolId + " -> " + contract);
        }

        // 2b. Fix bare/weak sidecar.tables kind="class" entries
        final Map<String, JsonNode> tableNodes = new LinkedHashMap<>();
        tableNodes.put("host-symbols.json", MAPPER.readTree(hostSymbolsPath.toFile()));
        try (Stream<Path> stream = Files.list(targetClassesDir)) {
            for (final Path p : stream.filter(x -> x.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList()) {
                tableNodes.put(p.getFileName().toString(), MAPPER.readTree(p.toFile()));
            }
        }

        for (final Map.Entry<String, JsonNode> tableEntry : tableNodes.entrySet()) {
            final String tableName = tableEntry.getKey();
            final JsonNode tableNode = tableEntry.getValue();
            final JsonNode sidecarTableNode = sidecarTables.get(tableName);
            if (sidecarTableNode == null || !sidecarTableNode.isObject()) {
                continue;
            }
            final ObjectNode sidecarTable = (ObjectNode) sidecarTableNode;
            final Iterator<Map.Entry<String, JsonNode>> fields = sidecarTable.fields();
            final List<String> keysToUpdate = new ArrayList<>();
            while (fields.hasNext()) {
                final Map.Entry<String, JsonNode> entry = fields.next();
                final JsonNode spec = entry.getValue();
                if (spec.isObject() && "class".equals(spec.path("kind").asText(""))) {
                    final List<String> activeVersions = new ArrayList<>();
                    for (final String version : allVersions) {
                        if (supportsTableVersion(tableNode, version) && !isNullOverridden(spec, version)) {
                            activeVersions.add(version);
                        }
                    }
                    if (!isStrongIdentityForVersions(spec, activeVersions)) {
                        keysToUpdate.add(entry.getKey());
                    }
                }
            }
            for (final String key : keysToUpdate) {
                final JsonNode existingSpec = sidecarTable.get(key);
                final Map<String, String> classByVersion = new LinkedHashMap<>();
                for (final String version : allVersions) {
                    if (!supportsTableVersion(tableNode, version) || isNullOverridden(existingSpec, version)) {
                        continue;
                    }
                    String val = resolveTableValue(tableNode, tableName, key, version);
                    if (val != null && val.startsWith("@")) {
                        val = resolveCatalogClass(symbolsNode.get(val.substring(1)), version);
                    }
                    if (val != null && !val.isBlank()) {
                        final String internal = val.replace('.', '/');
                        if (inventories.get(version).readStructure(internal) != null) {
                            classByVersion.put(version, internal);
                        }
                    }
                }
                final ObjectNode contract =
                        buildStrongClassIdentityContract(classByVersion, inventories, allVersions, true);
                sidecarTable.set(key, contract);
                tablesUpdated++;
                System.out.println("Extracted ClassIdentityContract for " + tableName + "#" + key + " -> " + contract);
            }
        }

        if (write && (catalogUpdated > 0 || tablesUpdated > 0)) {
            writePrettyJson(sidecarPath, sidecarRoot);
        }
        System.out.println("extract-class-identity complete: catalogUpdated="
                + catalogUpdated
                + ", tablesUpdated="
                + tablesUpdated
                + ", write="
                + write);
    }

    private static ObjectNode buildStrongClassIdentityContract(
            final Map<String, String> classByVersion,
            final Map<String, HostTableJarVerifier.JarInventory> inventories,
            final List<String> allVersions,
            final boolean includeKindClass)
            throws IOException {
        if (classByVersion.isEmpty()) {
            throw new IllegalStateException("No versions resolved for class identity extraction");
        }
        final List<String> versions = List.copyOf(classByVersion.keySet());
        final Map<String, HostTableJarVerifier.ClassStructure> structs = new LinkedHashMap<>();
        final Map<String, HostTableJarVerifier.ClassMembers> membersMap = new LinkedHashMap<>();
        for (final String v : versions) {
            final String cls = classByVersion.get(v);
            final HostTableJarVerifier.ClassStructure st = inventories.get(v).readStructure(cls);
            final HostTableJarVerifier.ClassMembers mem = inventories.get(v).readMembers(cls);
            if (st == null || mem == null) {
                throw new IllegalStateException("Missing bytecode for " + cls + " in " + v);
            }
            structs.put(v, st);
            membersMap.put(v, mem);
        }

        final ObjectNode contract = MAPPER.createObjectNode();
        if (includeKindClass) {
            contract.put("kind", "class");
        }

        // 1. expectedSuperName (with overrides if it varies across versions)
        final String latestV = versions.get(versions.size() - 1);
        final String baseSuper = structs.get(latestV).superName();
        final Map<String, ObjectNode> overridesByVersion = new LinkedHashMap<>();
        boolean allVersionsHaveStrongSuper = baseSuper != null && !BOILERPLATE_SUPERS.contains(baseSuper);
        if (baseSuper != null) {
            contract.put("expectedSuperName", baseSuper);
            for (final String v : versions) {
                final String sup = structs.get(v).superName();
                if (sup == null || BOILERPLATE_SUPERS.contains(sup)) {
                    allVersionsHaveStrongSuper = false;
                }
                if (!Objects.equals(sup, baseSuper) && sup != null) {
                    overridesByVersion
                            .computeIfAbsent(v, ignored -> MAPPER.createObjectNode())
                            .put("expectedSuperName", sup);
                }
            }
        }

        // 2. Intersection of requiredInterfaces
        Set<String> commonInterfaces = null;
        for (final String v : versions) {
            final Set<String> ifaces = new TreeSet<>(structs.get(v).interfaces());
            if (commonInterfaces == null) {
                commonInterfaces = ifaces;
            } else {
                commonInterfaces.retainAll(ifaces);
            }
        }
        boolean ifaceIsStrong = false;
        if (commonInterfaces != null && !commonInterfaces.isEmpty()) {
            final ArrayNode ifaceArr = contract.putArray("requiredInterfaces");
            for (final String iface : commonInterfaces) {
                ifaceArr.add(iface);
            }
            ifaceIsStrong = true;
        }

        // 3. Pick a stable non-boilerplate member (method or field) or constructor to anchor identity.
        // Even if super is non-boilerplate, adding a stable member if available strengthens identity;
        // if any version's super is boilerplate and no common interfaces exist, it is mandatory.
        final List<MemberSig> commonNonBpMethods = findCommonNonBoilerplateMethods(membersMap, versions);
        final List<MemberSig> commonFields = findCommonFields(membersMap, versions);
        final List<String> commonCtors = findCommonConstructors(membersMap, versions);

        boolean addedStrongAssertion = allVersionsHaveStrongSuper || ifaceIsStrong;

        if (!commonNonBpMethods.isEmpty()) {
            final MemberSig chosen = pickBestMethod(commonNonBpMethods);
            final ArrayNode rm = contract.putArray("requiredMembers");
            final ObjectNode mObj = rm.addObject();
            mObj.put("memberKind", "method");
            mObj.put("name", chosen.name());
            mObj.put("descriptor", chosen.descriptor());
            addedStrongAssertion = true;
        } else if (!commonFields.isEmpty()) {
            final MemberSig chosen = pickBestField(commonFields);
            final ArrayNode rm = contract.putArray("requiredMembers");
            final ObjectNode fObj = rm.addObject();
            fObj.put("memberKind", "field");
            fObj.put("name", chosen.name());
            fObj.put("descriptor", chosen.descriptor());
            addedStrongAssertion = true;
        } else if (!commonCtors.isEmpty()) {
            final ArrayNode rc = contract.putArray("requiredConstructors");
            rc.add(commonCtors.get(0));
            addedStrongAssertion = true;
        }

        // Fallback if member names/descriptors differ across versions (e.g. re-obfuscated):
        // pick per-version non-boilerplate method or field and emit overrides.
        if (!addedStrongAssertion) {
            final MemberSig baseSig = pickPerVersionNonBoilerplateMember(membersMap.get(latestV));
            if (baseSig != null) {
                final ArrayNode rm = contract.putArray("requiredMembers");
                final ObjectNode obj = rm.addObject();
                obj.put("memberKind", baseSig.kind());
                obj.put("name", baseSig.name());
                obj.put("descriptor", baseSig.descriptor());
                for (final String v : versions) {
                    final HostTableJarVerifier.ClassMembers mem = membersMap.get(v);
                    final boolean matches = "field".equals(baseSig.kind())
                            ? mem.hasField(baseSig.name(), baseSig.descriptor())
                            : mem.hasMethod(baseSig.name(), baseSig.descriptor());
                    if (!matches) {
                        final MemberSig alt = pickPerVersionNonBoilerplateMember(mem);
                        if (alt == null) {
                            throw new IllegalStateException(
                                    "No non-boilerplate member found for " + classByVersion.get(v) + " in " + v);
                        }
                        final ObjectNode patch =
                                overridesByVersion.computeIfAbsent(v, ignored -> MAPPER.createObjectNode());
                        final ArrayNode prm = patch.putArray("requiredMembers");
                        final ObjectNode pObj = prm.addObject();
                        pObj.put("memberKind", alt.kind());
                        pObj.put("name", alt.name());
                        pObj.put("descriptor", alt.descriptor());
                    }
                }
                addedStrongAssertion = true;
            }
        }

        if (!addedStrongAssertion) {
            throw new IllegalStateException("Could not synthesize strong ClassIdentityContract for " + classByVersion);
        }

        if (!overridesByVersion.isEmpty()) {
            final ObjectNode ovNode = groupContiguousOverrides(allVersions, overridesByVersion);
            if (!ovNode.isEmpty()) {
                contract.set("overrides", ovNode);
            }
        }
        return contract;
    }

    private record MemberSig(String kind, String name, String descriptor) {}

    private static List<MemberSig> findCommonNonBoilerplateMethods(
            final Map<String, HostTableJarVerifier.ClassMembers> membersMap, final List<String> versions) {
        Set<MemberSig> common = null;
        for (final String v : versions) {
            final Set<MemberSig> cur = new LinkedHashSet<>();
            for (final Map.Entry<String, Set<String>> e :
                    membersMap.get(v).methods().entrySet()) {
                final String name = e.getKey();
                if ("<init>".equals(name)
                        || "<clinit>".equals(name)
                        || name.contains("$")
                        || BOILERPLATE_METHODS.contains(name)) {
                    continue;
                }
                for (final String desc : e.getValue()) {
                    cur.add(new MemberSig("method", name, desc));
                }
            }
            if (common == null) {
                common = cur;
            } else {
                common.retainAll(cur);
            }
        }
        if (common == null) {
            return List.of();
        }
        final List<MemberSig> list = new ArrayList<>(common);
        list.sort(Comparator.comparing(MemberSig::name).thenComparing(MemberSig::descriptor));
        return list;
    }

    private static List<MemberSig> findCommonFields(
            final Map<String, HostTableJarVerifier.ClassMembers> membersMap, final List<String> versions) {
        Set<MemberSig> common = null;
        for (final String v : versions) {
            final Set<MemberSig> cur = new LinkedHashSet<>();
            for (final Map.Entry<String, Set<String>> e :
                    membersMap.get(v).fields().entrySet()) {
                final String name = e.getKey();
                if (name.contains("$")) {
                    continue;
                }
                for (final String desc : e.getValue()) {
                    cur.add(new MemberSig("field", name, desc));
                }
            }
            if (common == null) {
                common = cur;
            } else {
                common.retainAll(cur);
            }
        }
        if (common == null) {
            return List.of();
        }
        final List<MemberSig> list = new ArrayList<>(common);
        list.sort(Comparator.comparing(MemberSig::name).thenComparing(MemberSig::descriptor));
        return list;
    }

    private static List<String> findCommonConstructors(
            final Map<String, HostTableJarVerifier.ClassMembers> membersMap, final List<String> versions) {
        Set<String> common = null;
        for (final String v : versions) {
            final Set<String> cur = new TreeSet<>(membersMap.get(v).methods().getOrDefault("<init>", Set.of()));
            if (common == null) {
                common = cur;
            } else {
                common.retainAll(cur);
            }
        }
        if (common == null) {
            return List.of();
        }
        final List<String> list = new ArrayList<>(common);
        // Prefer parameterized constructors over ()V for stronger identity.
        list.sort(Comparator.comparingInt((String d) -> "()V".equals(d) ? 1 : 0)
                .thenComparing(Comparator.naturalOrder()));
        return list;
    }

    private static MemberSig pickBestMethod(final List<MemberSig> candidates) {
        // Prefer readable (longer) method names over single-letter obfuscated ones, deterministic tie-break.
        return candidates.stream()
                .min(Comparator.comparingInt((MemberSig m) -> m.name().length() >= 3 ? 0 : 1)
                        .thenComparing(MemberSig::name)
                        .thenComparing(MemberSig::descriptor))
                .orElseThrow();
    }

    private static MemberSig pickBestField(final List<MemberSig> candidates) {
        return candidates.stream()
                .min(Comparator.comparingInt((MemberSig f) -> f.name().length() >= 3 ? 0 : 1)
                        .thenComparing(MemberSig::name)
                        .thenComparing(MemberSig::descriptor))
                .orElseThrow();
    }

    private static MemberSig pickPerVersionNonBoilerplateMember(final HostTableJarVerifier.ClassMembers mem) {
        final List<MemberSig> methods = new ArrayList<>();
        for (final Map.Entry<String, Set<String>> e : mem.methods().entrySet()) {
            final String name = e.getKey();
            if ("<init>".equals(name)
                    || "<clinit>".equals(name)
                    || name.contains("$")
                    || BOILERPLATE_METHODS.contains(name)) {
                continue;
            }
            for (final String desc : e.getValue()) {
                methods.add(new MemberSig("method", name, desc));
            }
        }
        if (!methods.isEmpty()) {
            return pickBestMethod(methods);
        }
        final List<MemberSig> fields = new ArrayList<>();
        for (final Map.Entry<String, Set<String>> e : mem.fields().entrySet()) {
            final String name = e.getKey();
            if (name.contains("$")) {
                continue;
            }
            for (final String desc : e.getValue()) {
                fields.add(new MemberSig("field", name, desc));
            }
        }
        if (!fields.isEmpty()) {
            return pickBestField(fields);
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // 3. extract-descriptors
    // -------------------------------------------------------------------------

    private static void extractDescriptors(
            final Path projectRoot,
            final Map<String, HostTableJarVerifier.JarInventory> inventories,
            final Set<String> tablesFilter,
            final boolean highRiskOnly,
            final int maxEntries,
            final boolean write)
            throws IOException {
        final List<String> allVersions = List.copyOf(inventories.keySet());
        final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
        final Path catalogPath = resourcesRoot.resolve("mapping/host-class-catalog.json");
        final Path hostSymbolsPath = resourcesRoot.resolve("mapping/host-symbols.json");
        final Path targetClassesDir = resourcesRoot.resolve("adapter/cubism/target-classes");
        final Path sidecarPath = projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");
        final Path baselinePath =
                projectRoot.resolve("scripts/verification-sources/host-table-descriptor-coverage-baseline.json");

        final List<Path> targetClassTables;
        try (Stream<Path> stream = Files.list(targetClassesDir)) {
            targetClassTables = stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }

        final HostTableJarVerifier.VerificationResult verification = HostTableJarVerifier.verifyInventories(
                inventories, catalogPath, hostSymbolsPath, targetClassTables, sidecarPath);
        if (!verification.isSuccess()) {
            throw new IllegalStateException(verification.formatFailureSummary());
        }

        final Set<String> highRiskIds = new TreeSet<>();
        for (final HostTableJarVerifier.OverloadRiskEntry risk : verification.highRiskOverloads()) {
            highRiskIds.add(risk.entryId());
        }
        System.out.println("Total missingDescriptorMembers="
                + verification.missingDescriptorMembers().size()
                + ", highRiskOverloads="
                + highRiskIds.size());

        final JsonNode catalogSymbols = MAPPER.readTree(catalogPath.toFile()).get("symbols");
        final JsonNode hostSymbolsRoot = MAPPER.readTree(hostSymbolsPath.toFile());
        final Map<String, JsonNode> tablesByName = new HashMap<>();
        tablesByName.put("host-symbols.json", hostSymbolsRoot);
        for (final Path p : targetClassTables) {
            tablesByName.put(p.getFileName().toString(), MAPPER.readTree(p.toFile()));
        }

        final ObjectNode sidecarRoot = (ObjectNode) MAPPER.readTree(sidecarPath.toFile());
        final ObjectNode sidecarTables = (ObjectNode) sidecarRoot.get("tables");
        final ObjectNode baselineRoot = (ObjectNode) MAPPER.readTree(baselinePath.toFile());

        final Path contractsDir =
                projectRoot.resolve("runtime/src/main/resources/dev/turboism/mapping/bytecode-contracts");
        final Map<String, Map<String, Set<String>>> exactTargetTableDescriptorsByVersion =
                indexExactTargetTableDescriptorsByVersion(contractsDir, allVersions);

        final Set<String> candidates =
                new TreeSet<>(highRiskOnly ? highRiskIds : verification.missingDescriptorMembers());
        final Set<String> updatedEntries = new TreeSet<>();
        int skippedAmbiguous = 0;
        int skippedMultiOwner = 0;

        for (final String entryId : candidates) {
            if (updatedEntries.size() >= maxEntries) {
                break;
            }
            final int hash = entryId.indexOf('#');
            if (hash <= 0) {
                continue;
            }
            final String tableName = entryId.substring(0, hash);
            final String key = entryId.substring(hash + 1);
            if (!tablesFilter.isEmpty() && !tablesFilter.contains(tableName)) {
                continue;
            }
            final JsonNode tableNode = tablesByName.get(tableName);
            final ObjectNode sidecarTable = (ObjectNode) sidecarTables.get(tableName);
            if (tableNode == null || sidecarTable == null) {
                continue;
            }
            final JsonNode specNode = sidecarTable.get(key);
            if (specNode == null || !specNode.isObject()) {
                continue;
            }
            final ObjectNode spec = (ObjectNode) specNode;
            final String memberKind = spec.path("memberKind").asText("");
            if (!"field".equals(memberKind) && !"method".equals(memberKind)) {
                continue;
            }
            // Skip specs that already have complex overrides on owner/kind/memberKind
            if (spec.has("owners")) {
                skippedMultiOwner++;
                continue;
            }
            final String ownerRef = spec.path("owner").asText("");
            if (ownerRef.isBlank()) {
                continue;
            }

            final Map<String, String> descriptorByVersion = new LinkedHashMap<>();
            boolean unambiguousAllVersions = true;

            for (final String version : allVersions) {
                if (!supportsTableVersion(tableNode, version)) {
                    continue;
                }
                final String memberName = resolveTableValue(tableNode, tableName, key, version);
                if (memberName == null || memberName.isBlank()) {
                    continue;
                }
                final String effectiveOwnerRef = resolveOverriddenOwnerRef(spec, ownerRef, version);
                if (effectiveOwnerRef == null) {
                    continue;
                }
                final String ownerInternal = resolveOwnerRef(
                        effectiveOwnerRef, tableNode, tableName, catalogSymbols, hostSymbolsRoot, version);
                if (ownerInternal == null) {
                    unambiguousAllVersions = false;
                    break;
                }
                final Set<String> matchingDescs = findMemberDescriptorsInHierarchy(
                        inventories.get(version), ownerInternal, memberName, memberKind);
                if (matchingDescs.size() == 1) {
                    descriptorByVersion.put(version, matchingDescs.iterator().next());
                } else if (matchingDescs.size() > 1) {
                    // Disambiguate overloaded members ONLY when a verified bytecode contract explicitly
                    // binds this exact @targetTable:<tableId>#<key> entry to a single verified descriptor.
                    final String tableId = tableName.endsWith(".json")
                            ? tableName.substring(0, tableName.length() - ".json".length())
                            : tableName;
                    final String exactRef = tableId + "#" + key;
                    final Set<String> contractDescs = exactTargetTableDescriptorsByVersion
                            .getOrDefault(version, Map.of())
                            .getOrDefault(exactRef, Set.of());
                    final Set<String> intersection = new TreeSet<>(matchingDescs);
                    intersection.retainAll(contractDescs);
                    if (intersection.size() == 1) {
                        descriptorByVersion.put(version, intersection.iterator().next());
                    } else {
                        unambiguousAllVersions = false;
                        break;
                    }
                } else {
                    unambiguousAllVersions = false;
                    break;
                }
            }

            if (!unambiguousAllVersions || descriptorByVersion.isEmpty()) {
                skippedAmbiguous++;
                continue;
            }

            final List<String> supported = List.copyOf(descriptorByVersion.keySet());
            final String baseDesc = descriptorByVersion.get(supported.get(supported.size() - 1));
            spec.put("descriptor", baseDesc);

            final Map<String, ObjectNode> descOverrides = new LinkedHashMap<>();
            for (final String v : supported) {
                final String d = descriptorByVersion.get(v);
                if (!baseDesc.equals(d)) {
                    descOverrides
                            .computeIfAbsent(v, ignored -> MAPPER.createObjectNode())
                            .put("descriptor", d);
                }
            }
            if (!descOverrides.isEmpty()) {
                mergeObjectOverrides(spec, allVersions, descOverrides);
            }
            updatedEntries.add(entryId);
            System.out.println("Extracted descriptor for " + entryId + " -> " + baseDesc
                    + (descOverrides.isEmpty() ? "" : " (+" + descOverrides.size() + " version overrides)"));
        }

        if (write && !updatedEntries.isEmpty()) {
            writePrettyJson(sidecarPath, sidecarRoot);
            final Set<String> remaining = new TreeSet<>();
            for (final JsonNode item : baselineRoot.path("missingDescriptorMembers")) {
                final String id = item.asText();
                if (!updatedEntries.contains(id)) {
                    remaining.add(id);
                }
            }
            final ArrayNode newArr = baselineRoot.putArray("missingDescriptorMembers");
            for (final String id : remaining) {
                newArr.add(id);
            }
            writePrettyJson(baselinePath, baselineRoot);
        }

        System.out.println("extract-descriptors complete: updated="
                + updatedEntries.size()
                + ", skippedAmbiguous="
                + skippedAmbiguous
                + ", skippedMultiOwner="
                + skippedMultiOwner
                + ", write="
                + write);
    }

    private static Map<String, Map<String, Set<String>>> indexExactTargetTableDescriptorsByVersion(
            final Path contractsDir, final List<String> allVersions) throws IOException {
        final Map<String, Map<String, Set<String>>> byVersion = new HashMap<>();
        final List<Path> contractFiles;
        try (Stream<Path> stream = Files.list(contractsDir)) {
            contractFiles = stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }
        for (final Path p : contractFiles) {
            final String raw = Files.readString(p, StandardCharsets.UTF_8);
            final BytecodeContractTable.BytecodeContract contract =
                    BytecodeContractTable.parse(raw, p.getFileName().toString());
            for (final String version : allVersions) {
                if (!contract.supportsVersion(version)) {
                    continue;
                }
                final Map<String, Set<String>> versionMap =
                        byVersion.computeIfAbsent(version, ignored -> new HashMap<>());
                for (final BytecodeContractTable.MethodContract mc :
                        contract.methods().values()) {
                    if (!mc.supportsVersion(version)) {
                        continue;
                    }
                    final BytecodeContractTable.MethodContract resolved =
                            mc.forVersion(version, BytecodeContractTable.DEFAULT_RESOLVER);
                    final String rawMethod = mc.method();
                    if (rawMethod != null
                            && rawMethod.startsWith(BytecodeContractTable.TARGET_TABLE_REF_PREFIX)
                            && resolved.descriptor() != null
                            && !BytecodeContractTable.WILDCARD.equals(resolved.descriptor())) {
                        final String ref = rawMethod.substring(BytecodeContractTable.TARGET_TABLE_REF_PREFIX.length());
                        versionMap
                                .computeIfAbsent(ref, ignored -> new TreeSet<>())
                                .add(resolved.descriptor());
                    }
                    final List<BytecodeContractTable.CalleeReference> rawCallees = mc.referencedCallees();
                    final List<BytecodeContractTable.CalleeReference> resCallees = resolved.referencedCallees();
                    if (rawCallees.size() == resCallees.size()) {
                        for (int i = 0; i < rawCallees.size(); i++) {
                            final String rm = rawCallees.get(i).method();
                            final String rd = resCallees.get(i).descriptor();
                            if (rm != null
                                    && rm.startsWith(BytecodeContractTable.TARGET_TABLE_REF_PREFIX)
                                    && rd != null
                                    && !BytecodeContractTable.WILDCARD.equals(rd)) {
                                final String ref = rm.substring(BytecodeContractTable.TARGET_TABLE_REF_PREFIX.length());
                                versionMap
                                        .computeIfAbsent(ref, ignored -> new TreeSet<>())
                                        .add(rd);
                            }
                        }
                    }
                    final List<BytecodeContractTable.FieldReference> rawFields = mc.referencedFields();
                    final List<BytecodeContractTable.FieldReference> resFields = resolved.referencedFields();
                    if (rawFields.size() == resFields.size()) {
                        for (int i = 0; i < rawFields.size(); i++) {
                            final String rn = rawFields.get(i).name();
                            final String rd = resFields.get(i).descriptor();
                            if (rn != null
                                    && rn.startsWith(BytecodeContractTable.TARGET_TABLE_REF_PREFIX)
                                    && rd != null
                                    && !BytecodeContractTable.WILDCARD.equals(rd)) {
                                final String ref = rn.substring(BytecodeContractTable.TARGET_TABLE_REF_PREFIX.length());
                                versionMap
                                        .computeIfAbsent(ref, ignored -> new TreeSet<>())
                                        .add(rd);
                            }
                        }
                    }
                }
            }
        }
        return byVersion;
    }

    private static Set<String> findMemberDescriptorsInHierarchy(
            final HostTableJarVerifier.JarInventory inventory,
            final String startOwner,
            final String memberName,
            final String memberKind)
            throws IOException {
        final Set<String> result = new TreeSet<>();
        final java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        final Set<String> visited = new LinkedHashSet<>();
        queue.add(startOwner);
        visited.add(startOwner);
        while (!queue.isEmpty()) {
            final String current = queue.poll();
            final HostTableJarVerifier.ClassMembers members = inventory.readMembers(current);
            if (members == null) {
                continue;
            }
            if ("field".equals(memberKind)) {
                final Set<String> descs = members.fields().get(memberName);
                if (descs != null) {
                    result.addAll(descs);
                }
            } else {
                final Set<String> descs = members.methods().get(memberName);
                if (descs != null) {
                    result.addAll(descs);
                }
            }
            if (members.superName() != null && visited.add(members.superName())) {
                queue.add(members.superName());
            }
            for (final String iface : members.interfaces()) {
                if (visited.add(iface)) {
                    queue.add(iface);
                }
            }
        }
        return result;
    }

    private static String resolveOverriddenOwnerRef(
            final ObjectNode spec, final String defaultOwner, final String version) {
        String effective = defaultOwner;
        final JsonNode overrides = spec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> e = it.next();
                if (!matchesVersionSpec(version, e.getKey())) {
                    continue;
                }
                final JsonNode patch = e.getValue();
                if (patch == null || patch.isNull()) {
                    return null;
                }
                if (patch.isTextual()) {
                    effective = patch.asText();
                } else if (patch.isObject() && patch.has("owner")) {
                    effective = patch.get("owner").asText();
                }
            }
        }
        return effective;
    }

    private static String resolveOwnerRef(
            final String ref,
            final JsonNode tableNode,
            final String tableName,
            final JsonNode catalogSymbols,
            final JsonNode hostSymbolsRoot,
            final String version) {
        if (ref.startsWith("@value:")) {
            final String key = ref.substring("@value:".length());
            final String v = resolveTableValue(tableNode, tableName, key, version);
            return v != null ? v.replace('.', '/') : null;
        }
        if (ref.startsWith("@hostSymbol:")) {
            final String key = ref.substring("@hostSymbol:".length());
            final String v = resolveTableValue(hostSymbolsRoot, "host-symbols.json", key, version);
            return v != null ? v.replace('.', '/') : null;
        }
        if (ref.startsWith("@")) {
            final String sym = ref.substring(1);
            final String v = resolveCatalogClass(catalogSymbols.get(sym), version);
            return v != null ? v.replace('.', '/') : null;
        }
        return ref.replace('.', '/');
    }

    private static void mergeObjectOverrides(
            final ObjectNode targetNode,
            final List<String> allVersions,
            final Map<String, ObjectNode> newOverridesByVersion) {
        final Map<String, ObjectNode> mergedByVersion = new LinkedHashMap<>();
        final JsonNode existing = targetNode.get("overrides");
        if (existing != null && existing.isObject()) {
            for (final String v : allVersions) {
                ObjectNode patch = null;
                boolean sawNull = false;
                final Iterator<Map.Entry<String, JsonNode>> it = existing.fields();
                while (it.hasNext()) {
                    final Map.Entry<String, JsonNode> e = it.next();
                    if (!matchesVersionSpec(v, e.getKey())) {
                        continue;
                    }
                    final JsonNode val = e.getValue();
                    if (val == null || val.isNull()) {
                        patch = null;
                        sawNull = true;
                    } else if (val.isTextual()) {
                        sawNull = false;
                        if (patch == null) {
                            patch = MAPPER.createObjectNode();
                        }
                        patch.put("owner", val.asText());
                    } else if (val.isObject()) {
                        sawNull = false;
                        if (patch == null) {
                            patch = MAPPER.createObjectNode();
                        }
                        patch.setAll((ObjectNode) val.deepCopy());
                    }
                }
                if (sawNull) {
                    mergedByVersion.put(v, null);
                } else if (patch != null) {
                    mergedByVersion.put(v, patch);
                }
            }
        }
        for (final Map.Entry<String, ObjectNode> e : newOverridesByVersion.entrySet()) {
            final String v = e.getKey();
            final ObjectNode existingPatch = mergedByVersion.get(v);
            if (mergedByVersion.containsKey(v) && existingPatch == null) {
                continue;
            }
            final ObjectNode patch = existingPatch != null ? existingPatch : MAPPER.createObjectNode();
            patch.setAll(e.getValue());
            mergedByVersion.put(v, patch);
        }
        final ObjectNode grouped = groupContiguousOverrides(allVersions, mergedByVersion);
        if (!grouped.isEmpty()) {
            targetNode.set("overrides", grouped);
        }
    }

    // -------------------------------------------------------------------------
    // Shared helpers
    // -------------------------------------------------------------------------

    private static ObjectNode groupContiguousOverrides(
            final List<String> allVersions, final Map<String, ObjectNode> patchByVersion) {
        final ObjectNode out = MAPPER.createObjectNode();
        int idx = 0;
        while (idx < allVersions.size()) {
            final String v = allVersions.get(idx);
            if (!patchByVersion.containsKey(v)) {
                idx++;
                continue;
            }
            final ObjectNode patch = patchByVersion.get(v);
            int end = idx;
            while (end + 1 < allVersions.size()) {
                final String nextV = allVersions.get(end + 1);
                if (!patchByVersion.containsKey(nextV)) {
                    break;
                }
                if (!Objects.equals(patch, patchByVersion.get(nextV))) {
                    break;
                }
                end++;
            }
            final String key = idx == end ? allVersions.get(idx) : allVersions.get(idx) + ".." + allVersions.get(end);
            if (patch == null) {
                out.putNull(key);
            } else {
                out.set(key, patch);
            }
            idx = end + 1;
        }
        return out;
    }

    private static boolean isStrongIdentityForVersions(final JsonNode spec, final Collection<String> versions) {
        if (spec == null || !spec.isObject()) {
            return false;
        }
        if (versions.isEmpty()) {
            return HostTableJarVerifier.isStrongClassIdentityContract(
                    HostTableJarVerifier.resolveClassIdentityContract(spec, ""));
        }
        for (final String version : versions) {
            final HostTableJarVerifier.ClassIdentityContract resolved =
                    HostTableJarVerifier.resolveClassIdentityContract(spec, version);
            if (!HostTableJarVerifier.isStrongClassIdentityContract(resolved)) {
                return false;
            }
        }
        return true;
    }

    private static String resolveCatalogClass(final JsonNode symbolSpec, final String version) {
        if (symbolSpec == null || !symbolSpec.isObject()) {
            return null;
        }
        String result = symbolSpec.path("default").isTextual()
                ? symbolSpec.get("default").asText()
                : null;
        final JsonNode overrides = symbolSpec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> e = it.next();
                if (matchesVersionSpec(version, e.getKey())) {
                    result = e.getValue().isTextual() ? e.getValue().asText() : null;
                }
            }
        }
        return result;
    }

    private static String resolveTableValue(
            final JsonNode tableNode, final String tableName, final String key, final String version) {
        final JsonNode values = tableNode.get("values");
        if (values == null || !values.isObject()) {
            return null;
        }
        String result = null;
        final JsonNode def = values.get("default");
        if (def != null && def.isObject() && def.has(key) && def.get(key).isTextual()) {
            result = def.get(key).asText();
        }
        final JsonNode overrides = values.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> e = it.next();
                if (matchesVersionSpec(version, e.getKey())
                        && e.getValue().isObject()
                        && e.getValue().has(key)) {
                    final JsonNode v = e.getValue().get(key);
                    result = v.isTextual() ? v.asText() : null;
                }
            }
        }
        return result;
    }

    private static boolean supportsTableVersion(final JsonNode tableNode, final String version) {
        if (tableNode == null || !tableNode.isObject()) {
            return true;
        }
        final String since = tableNode.path("supportedSince").asText("");
        if (!since.isBlank() && HostTableJarVerifier.compareVersions(version, since) < 0) {
            return false;
        }
        final String until = tableNode.path("supportedUntil").asText("");
        if (!until.isBlank() && HostTableJarVerifier.compareVersions(version, until) > 0) {
            return false;
        }
        final String range = tableNode.path("supportedRange").asText("");
        if (!range.isBlank() && !matchesVersionSpec(version, range)) {
            return false;
        }
        return true;
    }

    private static boolean isNullOverridden(final JsonNode spec, final String version) {
        if (spec == null || !spec.isObject()) {
            return false;
        }
        final JsonNode ov = spec.get("overrides");
        if (ov == null || !ov.isObject()) {
            return false;
        }
        boolean isNull = false;
        final Iterator<Map.Entry<String, JsonNode>> it = ov.fields();
        while (it.hasNext()) {
            final Map.Entry<String, JsonNode> e = it.next();
            if (matchesVersionSpec(version, e.getKey())) {
                isNull = e.getValue() == null || e.getValue().isNull();
            }
        }
        return isNull;
    }

    private static boolean matchesVersionSpec(final String version, final String spec) {
        final int rangeIdx = spec.indexOf("..");
        if (rangeIdx < 0) {
            return version.equals(spec);
        }
        final String start = spec.substring(0, rangeIdx);
        final String end = spec.substring(rangeIdx + 2);
        return HostTableJarVerifier.compareVersions(version, start) >= 0
                && HostTableJarVerifier.compareVersions(version, end) <= 0;
    }

    private static ArrayNode toStringArray(final List<String> items) {
        final ArrayNode arr = MAPPER.createArrayNode();
        for (final String s : items) {
            arr.add(s);
        }
        return arr;
    }

    private static void writePrettyJson(final Path path, final JsonNode root) throws IOException {
        final DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentArraysWith(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE);
        final ObjectWriter writer = MAPPER.writer(printer);
        final String json = writer.writeValueAsString(root) + "\n";
        Files.writeString(path, json, StandardCharsets.UTF_8);
    }
}
