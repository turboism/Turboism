package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Static verifier that checks every concrete {@code com/live2d/*} and {@code jp/noids/*} method
 * entry in {@code bytecode-contracts/*.json} against reviewed Cubism host JAR class and ASM9 member
 * inventories, reusing {@link HostTableJarVerifier.JarInventory} and runtime
 * {@link BytecodeContractTable} version resolution.
 */
final class BytecodeContractJarVerifier {

    private static final List<String> CUBISM_OWNER_PREFIXES = List.of("com/live2d/", "jp/noids/");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private BytecodeContractJarVerifier() {}

    record MissingEntry(String contractFile, String methodKey, String targetSignature, List<String> missingVersions) {
        String format() {
            return contractFile + " [" + methodKey + "] -> " + targetSignature + " missing in " + missingVersions;
        }
    }

    record CoverageBaseline(
            Set<String> fullWildcard,
            Set<String> wildcardOwner,
            Set<String> wildcardMember,
            Set<String> wildcardDescriptor) {

        CoverageBaseline {
            fullWildcard = Collections.unmodifiableSet(new TreeSet<>(fullWildcard));
            wildcardOwner = Collections.unmodifiableSet(new TreeSet<>(wildcardOwner));
            wildcardMember = Collections.unmodifiableSet(new TreeSet<>(wildcardMember));
            wildcardDescriptor = Collections.unmodifiableSet(new TreeSet<>(wildcardDescriptor));
        }

        static CoverageBaseline load(final Path baselinePath) throws IOException {
            final JsonNode root = MAPPER.readTree(Files.readString(baselinePath, StandardCharsets.UTF_8));
            final JsonNode wildcards = root.path("wildcardContractMethods");
            return new CoverageBaseline(
                    readStringSet(wildcards.path("fullWildcard")),
                    readStringSet(wildcards.path("wildcardOwner")),
                    readStringSet(wildcards.path("wildcardMember")),
                    readStringSet(wildcards.path("wildcardDescriptor")));
        }

        private static Set<String> readStringSet(final JsonNode arrayNode) {
            final Set<String> out = new TreeSet<>();
            if (arrayNode.isArray()) {
                for (final JsonNode item : arrayNode) {
                    if (item.isTextual() && !item.asText().isBlank()) {
                        out.add(item.asText());
                    }
                }
            }
            return out;
        }
    }

    record BaselineVerificationResult(List<String> addedExemptions, List<String> staleExemptions) {
        boolean isSuccess() {
            return addedExemptions.isEmpty() && staleExemptions.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder();
            sb.append("Bytecode contract wildcard ratchet baseline mismatch:");
            if (!addedExemptions.isEmpty()) {
                sb.append("\n  Unexpected new wildcard entries not in baseline (")
                        .append(addedExemptions.size())
                        .append("):");
                for (final String entry : addedExemptions) {
                    sb.append("\n    + ").append(entry);
                }
            }
            if (!staleExemptions.isEmpty()) {
                sb.append("\n  Stale baseline entries that are now fixed and must be removed (")
                        .append(staleExemptions.size())
                        .append("):");
                for (final String entry : staleExemptions) {
                    sb.append("\n    - ").append(entry);
                }
            }
            return sb.toString();
        }
    }

    record VerificationResult(
            int versionsChecked,
            int contractsChecked,
            int concreteChecksPerformed,
            int wildcardOwnerSkipped,
            int wildcardMemberSkipped,
            int wildcardDescriptorSkipped,
            int nonHostEntriesSkipped,
            Set<String> observedFullWildcardEntries,
            Set<String> observedWildcardOwnerEntries,
            Set<String> observedWildcardMemberEntries,
            Set<String> observedWildcardDescriptorEntries,
            List<MissingEntry> missingEntries) {

        boolean isSuccess() {
            return missingEntries.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder();
            sb.append("Bytecode contract static JAR verification failed with ")
                    .append(missingEntries.size())
                    .append(" mismatch(es) across ")
                    .append(versionsChecked)
                    .append(" version(s), ")
                    .append(contractsChecked)
                    .append(" contract(s), and ")
                    .append(concreteChecksPerformed)
                    .append(" concrete check(s) (wildcardOwnerSkipped=")
                    .append(wildcardOwnerSkipped)
                    .append(", wildcardMemberSkipped=")
                    .append(wildcardMemberSkipped)
                    .append(", wildcardDescriptorSkipped=")
                    .append(wildcardDescriptorSkipped)
                    .append(", nonHostEntriesSkipped=")
                    .append(nonHostEntriesSkipped)
                    .append("):");
            for (final MissingEntry entry : missingEntries) {
                sb.append('\n').append("  - ").append(entry.format());
            }
            return sb.toString();
        }
    }

    /**
     * Verifies all concrete {@code com/live2d/*} and {@code jp/noids/*} method contracts in
     * {@code contractPaths} against {@code inventoriesByVersion}.
     */
    static VerificationResult verifyInventories(
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion, final List<Path> contractPaths)
            throws IOException {
        return verifyInventories(
                inventoriesByVersion, contractPaths, BytecodeContractTable.defaultFullWildcardBaseline());
    }

    /**
     * Verifies contracts using an explicit transitional full-wildcard allowlist (for offline tests).
     */
    static VerificationResult verifyInventories(
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion,
            final List<Path> contractPaths,
            final Set<String> allowedFullWildcardEntries)
            throws IOException {
        final List<String> allVersions = List.copyOf(inventoriesByVersion.keySet());
        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        final Set<String> observedFullWildcard = new TreeSet<>();
        final Set<String> observedWildcardOwner = new TreeSet<>();
        final Set<String> observedWildcardMember = new TreeSet<>();
        final Set<String> observedWildcardDescriptor = new TreeSet<>();
        int contractsChecked = 0;
        int concreteChecks = 0;
        int wildcardOwnerSkipped = 0;
        int wildcardMemberSkipped = 0;
        int wildcardDescriptorSkipped = 0;
        int nonHostEntriesSkipped = 0;

        for (final Path contractPath : contractPaths) {
            final String fileName = contractPath.getFileName().toString();
            final String json = Files.readString(contractPath, StandardCharsets.UTF_8);
            final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.parse(
                    json,
                    fileName,
                    new BytecodeContractTable.ReferenceResolver() {
                        @Override
                        public List<String> reviewedVersions() {
                            return ReviewedResourceTable.reviewedVersions();
                        }

                        @Override
                        public Map<String, String> resolveCatalogAlias(final String alias) {
                            return ReviewedResourceTable.catalogSymbolByVersion(alias);
                        }

                        @Override
                        public Map<String, String> resolveTargetTableValue(final String tableId, final String key) {
                            return ReviewedResourceTable.targetTableValueByVersion(tableId, key);
                        }
                    },
                    allowedFullWildcardEntries);
            contractsChecked++;

            for (final Map.Entry<String, BytecodeContractTable.MethodContract> entry :
                    contract.methods().entrySet()) {
                final String methodKey = entry.getKey();
                final BytecodeContractTable.MethodContract baseMethod = entry.getValue();
                final String entryId = contract.contractId() + "#" + methodKey;
                final boolean isFullWildcard = BytecodeContractTable.isVacuous(baseMethod);
                if (isFullWildcard) {
                    observedFullWildcard.add(entryId);
                }

                for (final String version : allVersions) {
                    if (!contract.supportsVersion(version) || !baseMethod.supportsVersion(version)) {
                        continue;
                    }
                    final BytecodeContractTable.MethodContract resolved = baseMethod.forVersion(version);
                    final String rawOwner = resolved.owner();
                    if (rawOwner == null || BytecodeContractTable.WILDCARD.equals(rawOwner)) {
                        wildcardOwnerSkipped++;
                        if (!isFullWildcard) {
                            observedWildcardOwner.add(entryId);
                        }
                        continue;
                    }
                    final String owner = rawOwner.replace('.', '/');
                    if (!isCubismOwner(owner)) {
                        nonHostEntriesSkipped++;
                        continue;
                    }

                    final HostTableJarVerifier.JarInventory inventory = inventoriesByVersion.get(version);
                    if (inventory == null) {
                        continue;
                    }
                    concreteChecks++;

                    if (!inventory.classes().contains(owner)) {
                        recordMissing(missingByKey, fileName, methodKey, owner, version);
                        continue;
                    }

                    if (!inventory.hasMemberInspection()) {
                        continue;
                    }

                    final String methodName = resolved.method();
                    final String descriptor = resolved.descriptor();
                    final boolean concreteMethod =
                            methodName != null && !BytecodeContractTable.WILDCARD.equals(methodName);
                    final boolean concreteDescriptor =
                            descriptor != null && !BytecodeContractTable.WILDCARD.equals(descriptor);
                    if (!concreteMethod && !concreteDescriptor) {
                        wildcardMemberSkipped++;
                        observedWildcardMember.add(entryId);
                        continue;
                    }

                    final HostTableJarVerifier.ClassMembers members = inventory.readMembers(owner);
                    if (concreteMethod) {
                        if (!concreteDescriptor) {
                            wildcardDescriptorSkipped++;
                            observedWildcardDescriptor.add(entryId);
                        }
                        final String expectedDescriptor = concreteDescriptor ? descriptor : null;
                        if (members == null || !members.hasMethod(methodName, expectedDescriptor)) {
                            final String detail = owner + "." + methodName
                                    + (expectedDescriptor != null ? expectedDescriptor : "(*)");
                            recordMissing(missingByKey, fileName, methodKey, detail, version);
                        }
                    } else if (!hasAnyMethodWithDescriptor(members, descriptor)) {
                        recordMissing(missingByKey, fileName, methodKey, owner + ".*" + descriptor, version);
                    }
                }
            }
        }

        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (final Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(new MissingEntry(
                    key.contractFile(), key.methodKey(), key.targetSignature(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(
                allVersions.size(),
                contractsChecked,
                concreteChecks,
                wildcardOwnerSkipped,
                wildcardMemberSkipped,
                wildcardDescriptorSkipped,
                nonHostEntriesSkipped,
                Collections.unmodifiableSet(observedFullWildcard),
                Collections.unmodifiableSet(observedWildcardOwner),
                Collections.unmodifiableSet(observedWildcardMember),
                Collections.unmodifiableSet(observedWildcardDescriptor),
                List.copyOf(missingEntries));
    }

    static BaselineVerificationResult verifyAgainstBaseline(
            final VerificationResult result, final CoverageBaseline baseline) {
        final List<String> added = new ArrayList<>();
        final List<String> stale = new ArrayList<>();
        diffCategory("fullWildcard", result.observedFullWildcardEntries(), baseline.fullWildcard(), added, stale);
        diffCategory("wildcardOwner", result.observedWildcardOwnerEntries(), baseline.wildcardOwner(), added, stale);
        diffCategory("wildcardMember", result.observedWildcardMemberEntries(), baseline.wildcardMember(), added, stale);
        diffCategory(
                "wildcardDescriptor",
                result.observedWildcardDescriptorEntries(),
                baseline.wildcardDescriptor(),
                added,
                stale);
        return new BaselineVerificationResult(List.copyOf(added), List.copyOf(stale));
    }

    private static void diffCategory(
            final String category,
            final Set<String> observed,
            final Set<String> expected,
            final List<String> added,
            final List<String> stale) {
        for (final String item : observed) {
            if (!expected.contains(item)) {
                added.add(category + ": " + item);
            }
        }
        for (final String item : expected) {
            if (!observed.contains(item)) {
                stale.add(category + ": " + item);
            }
        }
    }

    static boolean isCubismOwner(final String owner) {
        for (final String prefix : CUBISM_OWNER_PREFIXES) {
            if (owner.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAnyMethodWithDescriptor(
            final HostTableJarVerifier.ClassMembers members, final String descriptor) {
        if (members == null) {
            return false;
        }
        for (final Set<String> descriptors : members.methods().values()) {
            if (descriptors.contains(descriptor)) {
                return true;
            }
        }
        return false;
    }

    private static void recordMissing(
            final Map<MissingKey, List<String>> missingByKey,
            final String contractFile,
            final String methodKey,
            final String targetSignature,
            final String version) {
        missingByKey
                .computeIfAbsent(new MissingKey(contractFile, methodKey, targetSignature), ignored -> new ArrayList<>())
                .add(version);
    }

    private record MissingKey(String contractFile, String methodKey, String targetSignature) {}
}
