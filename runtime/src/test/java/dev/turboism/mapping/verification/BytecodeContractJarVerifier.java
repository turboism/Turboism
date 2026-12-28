package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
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
 * entry in {@code bytecode-contracts/*.json} against reviewed Cubism host JAR class and ASM9
 * member inventories, reusing {@link HostTableJarVerifier.JarInventory} and runtime
 * {@link BytecodeContractTable} version and reference resolution.
 */
final class BytecodeContractJarVerifier {

    private static final List<String> HOST_OWNER_PREFIXES = List.of("com/live2d/", "jp/noids/");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private BytecodeContractJarVerifier() {}

    record MissingEntry(String contractFile, String methodKey, String targetSignature, List<String> missingVersions) {
        String format() {
            return contractFile + " [" + methodKey + "] -> " + targetSignature + " missing in " + missingVersions;
        }
    }

    record VerificationResult(
            int versionsChecked,
            int contractsChecked,
            int concreteChecksPerformed,
            int wildcardOwnerSkipped,
            int wildcardMemberSkipped,
            int wildcardDescriptorSkipped,
            int nonHostSkipped,
            Set<String> wildcardOwnerEntries,
            Set<String> wildcardMemberEntries,
            Set<String> wildcardDescriptorEntries,
            Set<String> missingExpectedShapeEntries,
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
                    .append(", nonHostSkipped=")
                    .append(nonHostSkipped)
                    .append("):");
            for (final MissingEntry entry : missingEntries) {
                sb.append('\n').append("  - ").append(entry.format());
            }
            return sb.toString();
        }
    }

    record BaselineCheckResult(
            Set<String> unexpectedWildcardOwners,
            Set<String> staleWildcardOwners,
            Set<String> unexpectedWildcardMembers,
            Set<String> staleWildcardMembers,
            Set<String> unexpectedWildcardDescriptors,
            Set<String> staleWildcardDescriptors,
            Set<String> unexpectedMissingExpectedShapes,
            Set<String> staleMissingExpectedShapes) {

        boolean isSuccess() {
            return unexpectedWildcardOwners.isEmpty()
                    && staleWildcardOwners.isEmpty()
                    && unexpectedWildcardMembers.isEmpty()
                    && staleWildcardMembers.isEmpty()
                    && unexpectedWildcardDescriptors.isEmpty()
                    && staleWildcardDescriptors.isEmpty()
                    && unexpectedMissingExpectedShapes.isEmpty()
                    && staleMissingExpectedShapes.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder("Bytecode contract coverage ratchet failed:");
            appendDiff(sb, "Unexpected new wildcardOwnerEntries (not in baseline)", unexpectedWildcardOwners);
            appendDiff(sb, "Stale wildcardOwnerEntries (remove fixed entries from baseline)", staleWildcardOwners);
            appendDiff(sb, "Unexpected new wildcardMemberEntries (not in baseline)", unexpectedWildcardMembers);
            appendDiff(sb, "Stale wildcardMemberEntries (remove fixed entries from baseline)", staleWildcardMembers);
            appendDiff(sb, "Unexpected new wildcardDescriptorEntries (not in baseline)", unexpectedWildcardDescriptors);
            appendDiff(
                    sb,
                    "Stale wildcardDescriptorEntries (remove fixed entries from baseline)",
                    staleWildcardDescriptors);
            appendDiff(
                    sb,
                    "Unexpected new missingExpectedShapeEntries (materialize expectedShape or add to baseline)",
                    unexpectedMissingExpectedShapes);
            appendDiff(
                    sb,
                    "Stale missingExpectedShapeEntries (remove now-materialized entries from baseline)",
                    staleMissingExpectedShapes);
            return sb.toString();
        }

        private static void appendDiff(final StringBuilder sb, final String label, final Set<String> entries) {
            if (entries.isEmpty()) {
                return;
            }
            sb.append('\n')
                    .append("  ")
                    .append(label)
                    .append(" (")
                    .append(entries.size())
                    .append("):");
            for (final String entry : entries) {
                sb.append('\n').append("    - ").append(entry);
            }
        }
    }

    /** Bidirectional ratchet result for {@code bytecode-contract-expected-shape-baseline.json}. */
    record ExpectedShapeBaselineCheckResult(
            Set<String> unexpectedMissingExpectedShape, Set<String> staleBaselineEntries) {

        boolean isSuccess() {
            return unexpectedMissingExpectedShape.isEmpty() && staleBaselineEntries.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder("Bytecode contract expectedShape coverage ratchet failed:");
            BaselineCheckResult.appendDiff(
                    sb,
                    "Unexpected new concrete methods omitting expectedShape (not in baseline)",
                    unexpectedMissingExpectedShape);
            BaselineCheckResult.appendDiff(
                    sb, "Stale missingExpectedShapeEntries (remove fixed entries from baseline)", staleBaselineEntries);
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
                inventoriesByVersion, contractPaths, null, null, BytecodeContractTable.DEFAULT_RESOLVER);
    }

    static VerificationResult verifyInventories(
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion,
            final List<Path> contractPaths,
            final Path shapesDir)
            throws IOException {
        return verifyInventories(
                inventoriesByVersion, contractPaths, shapesDir, null, BytecodeContractTable.DEFAULT_RESOLVER);
    }

    static VerificationResult verifyInventories(
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion,
            final List<Path> contractPaths,
            final Set<String> allowedAllWildcardKeys,
            final BytecodeContractTable.ReferenceResolver resolver)
            throws IOException {
        return verifyInventories(inventoriesByVersion, contractPaths, null, allowedAllWildcardKeys, resolver);
    }

    static VerificationResult verifyInventories(
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion,
            final List<Path> contractPaths,
            final Path shapesDir,
            final Set<String> allowedAllWildcardKeys,
            final BytecodeContractTable.ReferenceResolver resolver)
            throws IOException {
        final List<String> allVersions = List.copyOf(inventoriesByVersion.keySet());
        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        final Set<String> wildcardOwnerEntries = new TreeSet<>();
        final Set<String> wildcardMemberEntries = new TreeSet<>();
        final Set<String> wildcardDescriptorEntries = new TreeSet<>();
        final Set<String> missingExpectedShapeEntries = new TreeSet<>();
        int contractsChecked = 0;
        int concreteChecks = 0;
        int wildcardOwnerSkipped = 0;
        int wildcardMemberSkipped = 0;
        int wildcardDescriptorSkipped = 0;
        int nonHostSkipped = 0;

        for (final Path contractPath : contractPaths) {
            final String fileName = contractPath.getFileName().toString();
            final String json = Files.readString(contractPath, StandardCharsets.UTF_8);
            final BytecodeContractTable.BytecodeContract contract = allowedAllWildcardKeys == null
                    ? BytecodeContractTable.parse(json, fileName)
                    : BytecodeContractTable.parse(json, fileName, allowedAllWildcardKeys);
            contractsChecked++;
            final BytecodeContractShapeFixtures.ContractShapeFixture shapeFixture =
                    loadShapeFixtureIfPresent(shapesDir, contract.contractId());

            for (final Map.Entry<String, BytecodeContractTable.MethodContract> entry :
                    contract.methods().entrySet()) {
                final String methodKey = entry.getKey();
                final String entryId = contract.contractId() + "#" + methodKey;
                final BytecodeContractTable.MethodContract baseMethod = entry.getValue();

                for (final String version : allVersions) {
                    if (!contract.supportsVersion(version) || !baseMethod.supportsVersion(version)) {
                        continue;
                    }
                    final BytecodeContractTable.MethodContract resolved;
                    try {
                        resolved = baseMethod.forVersion(version, resolver);
                    } catch (final IllegalStateException failure) {
                        recordMissing(missingByKey, fileName, methodKey, failure.getMessage(), version);
                        continue;
                    }
                    final String rawOwner = resolved.owner();
                    if (rawOwner == null || BytecodeContractTable.WILDCARD.equals(rawOwner)) {
                        wildcardOwnerSkipped++;
                        wildcardOwnerEntries.add(entryId);
                        continue;
                    }
                    final String owner = rawOwner.replace('.', '/');
                    if (!isHostOwner(owner)) {
                        nonHostSkipped++;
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
                        wildcardMemberEntries.add(entryId);
                        verifyReferencedMembers(inventory, resolved, fileName, methodKey, version, missingByKey);
                        continue;
                    }
                    if (!concreteMethod) {
                        wildcardMemberSkipped++;
                        wildcardMemberEntries.add(entryId);
                    }
                    if (concreteMethod && !concreteDescriptor) {
                        wildcardDescriptorSkipped++;
                        wildcardDescriptorEntries.add(entryId);
                    }

                    final HostTableJarVerifier.ClassMembers members = inventory.readMembers(owner);
                    if (concreteMethod) {
                        final String expectedDescriptor = concreteDescriptor ? descriptor : null;
                        final boolean methodPresent = members != null
                                && (expectedDescriptor != null
                                        ? members.hasMethod(methodName, expectedDescriptor)
                                        : members.hasMethodNamed(methodName));
                        if (!methodPresent) {
                            final String detail = owner + "." + methodName
                                    + (expectedDescriptor != null ? expectedDescriptor : "(*)");
                            recordMissing(missingByKey, fileName, methodKey, detail, version);
                        } else if (concreteDescriptor) {
                            verifyMethodAccess(
                                    inventory,
                                    members,
                                    owner,
                                    methodName,
                                    descriptor,
                                    resolved,
                                    fileName,
                                    methodKey,
                                    version,
                                    missingByKey);
                            verifyMethodLocalSlots(
                                    inventory,
                                    owner,
                                    methodName,
                                    descriptor,
                                    resolved,
                                    fileName,
                                    methodKey,
                                    version,
                                    missingByKey);
                            verifyExpectedShape(
                                    inventory,
                                    owner,
                                    methodName,
                                    descriptor,
                                    resolved,
                                    shapeFixture,
                                    shapesDir != null,
                                    fileName,
                                    methodKey,
                                    entryId,
                                    version,
                                    missingExpectedShapeEntries,
                                    missingByKey);
                        }
                    } else if (!hasAnyMethodWithDescriptor(members, descriptor)) {
                        recordMissing(missingByKey, fileName, methodKey, owner + ".*" + descriptor, version);
                    }
                    if ((!concreteMethod || !concreteDescriptor) && resolved.hasExpectedShape()) {
                        recordMissing(
                                missingByKey,
                                fileName,
                                methodKey,
                                owner + "." + methodName + descriptor
                                        + " declares expectedShape without concrete method and descriptor",
                                version);
                    }
                    verifyReferencedMembers(inventory, resolved, fileName, methodKey, version, missingByKey);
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
                nonHostSkipped,
                Collections.unmodifiableSet(wildcardOwnerEntries),
                Collections.unmodifiableSet(wildcardMemberEntries),
                Collections.unmodifiableSet(wildcardDescriptorEntries),
                Collections.unmodifiableSet(missingExpectedShapeEntries),
                List.copyOf(missingEntries));
    }

    /**
     * Checks observed concrete methods omitting {@code expectedShape} strictly against
     * {@code bytecode-contract-expected-shape-baseline.json}. Fails both on newly introduced
     * methods missing {@code expectedShape} and on stale baseline entries that have been fixed.
     */
    static ExpectedShapeBaselineCheckResult verifyExpectedShapeBaseline(
            final VerificationResult result, final Path baselinePath) throws IOException {
        final JsonNode root = MAPPER.readTree(baselinePath.toFile());
        return verifyExpectedShapeBaseline(result, readStringSet(root, "missingExpectedShapeEntries"));
    }

    static ExpectedShapeBaselineCheckResult verifyExpectedShapeBaseline(
            final VerificationResult result, final Set<String> expectedMissingEntries) {
        return new ExpectedShapeBaselineCheckResult(
                difference(result.missingExpectedShapeEntries(), expectedMissingEntries),
                difference(expectedMissingEntries, result.missingExpectedShapeEntries()));
    }

    /**
     * Checks observed wildcard skip sets and missing expectedShape entries strictly against
     * {@code bytecode-contract-coverage-baseline.json}. Fails both on newly introduced gaps and
     * on stale baseline entries that have already been fixed.
     */
    static BaselineCheckResult verifyBaseline(final VerificationResult result, final Path baselinePath)
            throws IOException {
        final JsonNode root = MAPPER.readTree(baselinePath.toFile());
        return verifyBaseline(
                result,
                readStringSet(root, "wildcardOwnerEntries"),
                readStringSet(root, "wildcardMemberEntries"),
                readStringSet(root, "wildcardDescriptorEntries"),
                readStringSet(root, "missingExpectedShapeEntries"));
    }

    static BaselineCheckResult verifyBaseline(
            final VerificationResult result,
            final Set<String> expectedWildcardOwners,
            final Set<String> expectedWildcardMembers,
            final Set<String> expectedWildcardDescriptors,
            final Set<String> expectedMissingExpectedShapes) {
        return new BaselineCheckResult(
                difference(result.wildcardOwnerEntries(), expectedWildcardOwners),
                difference(expectedWildcardOwners, result.wildcardOwnerEntries()),
                difference(result.wildcardMemberEntries(), expectedWildcardMembers),
                difference(expectedWildcardMembers, result.wildcardMemberEntries()),
                difference(result.wildcardDescriptorEntries(), expectedWildcardDescriptors),
                difference(expectedWildcardDescriptors, result.wildcardDescriptorEntries()),
                difference(result.missingExpectedShapeEntries(), expectedMissingExpectedShapes),
                difference(expectedMissingExpectedShapes, result.missingExpectedShapeEntries()));
    }

    private static boolean isHostOwner(final String owner) {
        for (final String prefix : HOST_OWNER_PREFIXES) {
            if (owner.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> readStringSet(final JsonNode root, final String field) {
        final Set<String> values = new TreeSet<>();
        final JsonNode array = root.get(field);
        if (array != null && array.isArray()) {
            for (final JsonNode item : array) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    values.add(item.asText());
                }
            }
        }
        return Collections.unmodifiableSet(values);
    }

    private static Set<String> difference(final Set<String> left, final Set<String> right) {
        final Set<String> diff = new TreeSet<>(left);
        diff.removeAll(right);
        return Collections.unmodifiableSet(diff);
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

    private static void verifyMethodAccess(
            final HostTableJarVerifier.JarInventory inventory,
            final HostTableJarVerifier.ClassMembers members,
            final String owner,
            final String methodName,
            final String descriptor,
            final BytecodeContractTable.MethodContract resolved,
            final String fileName,
            final String methodKey,
            final String version,
            final Map<MissingKey, List<String>> missingByKey)
            throws IOException {
        if (resolved.requiredAccess().isEmpty() && resolved.forbiddenAccess().isEmpty()) {
            return;
        }
        Integer actualAccess = members.methodAccess(methodName, descriptor);
        if (actualAccess == null) {
            final HostTableJarVerifier.MethodLocalLayout layout =
                    inventory.readMethodLocalLayout(owner, methodName, descriptor);
            if (layout != null) {
                actualAccess = layout.access();
            }
        }
        if (actualAccess == null) {
            return;
        }
        final String methodSig = owner + "." + methodName + descriptor;
        for (final String required : resolved.requiredAccess()) {
            final int bit = BytecodeContractTable.accessFlagBit(required);
            if ((actualAccess & bit) == 0) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        methodSig + " missing required access flag '" + required + "' (actual=0x"
                                + Integer.toHexString(actualAccess) + ")",
                        version);
            }
        }
        for (final String forbidden : resolved.forbiddenAccess()) {
            final int bit = BytecodeContractTable.accessFlagBit(forbidden);
            if ((actualAccess & bit) != 0) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        methodSig + " has forbidden access flag '" + forbidden + "' (actual=0x"
                                + Integer.toHexString(actualAccess) + ")",
                        version);
            }
        }
    }

    private static void verifyReferencedMembers(
            final HostTableJarVerifier.JarInventory inventory,
            final BytecodeContractTable.MethodContract resolved,
            final String fileName,
            final String methodKey,
            final String version,
            final Map<MissingKey, List<String>> missingByKey)
            throws IOException {
        for (final BytecodeContractTable.FieldReference field : resolved.referencedFields()) {
            final String owner = field.owner().replace('.', '/');
            if (!isHostOwner(owner)) {
                continue;
            }
            if (!inventory.classes().contains(owner)) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        "referencedField " + owner + "." + field.name() + ":" + field.descriptor() + " (owner missing)",
                        version);
                continue;
            }
            if (!hasFieldInHierarchy(inventory, owner, field.name(), field.descriptor())) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        "referencedField " + owner + "." + field.name() + ":" + field.descriptor(),
                        version);
            }
        }
        for (final BytecodeContractTable.CalleeReference callee : resolved.referencedCallees()) {
            final String owner = callee.owner().replace('.', '/');
            if (!isHostOwner(owner)) {
                continue;
            }
            if (!inventory.classes().contains(owner)) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        "referencedCallee " + owner + "." + callee.method() + callee.descriptor() + " (owner missing)",
                        version);
                continue;
            }
            if (!hasMethodInHierarchy(inventory, owner, callee.method(), callee.descriptor())) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        "referencedCallee " + owner + "." + callee.method() + callee.descriptor(),
                        version);
            }
        }
    }

    private static final Map<String, HostTableJarVerifier.ClassMembers> RUNTIME_CLASS_MEMBERS_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean hasMethodInHierarchy(
            final HostTableJarVerifier.JarInventory inventory,
            final String startOwner,
            final String methodName,
            final String descriptor)
            throws IOException {
        final java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        final Set<String> visited = new java.util.HashSet<>();
        queue.add(startOwner);
        visited.add(startOwner);
        while (!queue.isEmpty()) {
            final String current = queue.poll();
            final HostTableJarVerifier.ClassMembers members = readMembersOrRuntime(inventory, current);
            if (members == null) {
                continue;
            }
            if (members.hasMethod(methodName, descriptor)) {
                return true;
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
        return false;
    }

    private static boolean hasFieldInHierarchy(
            final HostTableJarVerifier.JarInventory inventory,
            final String startOwner,
            final String fieldName,
            final String descriptor)
            throws IOException {
        final java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        final Set<String> visited = new java.util.HashSet<>();
        queue.add(startOwner);
        visited.add(startOwner);
        while (!queue.isEmpty()) {
            final String current = queue.poll();
            final HostTableJarVerifier.ClassMembers members = readMembersOrRuntime(inventory, current);
            if (members == null) {
                continue;
            }
            if (members.hasField(fieldName, descriptor)) {
                return true;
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
        return false;
    }

    private static HostTableJarVerifier.ClassMembers readMembersOrRuntime(
            final HostTableJarVerifier.JarInventory inventory, final String internalName) throws IOException {
        if (inventory.classes().contains(internalName)) {
            return inventory.readMembers(internalName);
        }
        if (RUNTIME_CLASS_MEMBERS_CACHE.containsKey(internalName)) {
            return RUNTIME_CLASS_MEMBERS_CACHE.get(internalName);
        }
        final String resource = internalName + ".class";
        final ClassLoader cl = BytecodeContractJarVerifier.class.getClassLoader();
        try (java.io.InputStream in =
                cl != null ? cl.getResourceAsStream(resource) : ClassLoader.getSystemResourceAsStream(resource)) {
            if (in == null) {
                return null;
            }
            final HostTableJarVerifier.ClassMembers parsed = HostTableJarVerifier.parseClassMembers(in.readAllBytes());
            RUNTIME_CLASS_MEMBERS_CACHE.put(internalName, parsed);
            return parsed;
        }
    }

    private static void verifyMethodLocalSlots(
            final HostTableJarVerifier.JarInventory inventory,
            final String owner,
            final String methodName,
            final String descriptor,
            final BytecodeContractTable.MethodContract resolved,
            final String fileName,
            final String methodKey,
            final String version,
            final Map<MissingKey, List<String>> missingByKey)
            throws IOException {
        final Map<String, Integer> hostSlots = resolved.hostSlots();
        final BytecodeContractTable.ScratchSlotSpec scratch = resolved.scratchSlots();
        final String methodSig = owner + "." + methodName + descriptor;

        // 1. Validate scratchSlots internal consistency (always checked, even without bytecode layout).
        final int budget = scratch.budget();
        final int safetyMargin = scratch.safetyMargin();
        if (budget < 0) {
            recordMissing(
                    missingByKey, fileName, methodKey, methodSig + " scratchSlots.budget=" + budget + " < 0", version);
        }
        if (safetyMargin < 0) {
            recordMissing(
                    missingByKey,
                    fileName,
                    methodKey,
                    methodSig + " scratchSlots.safetyMargin=" + safetyMargin + " < 0",
                    version);
        }
        if (budget > 0 && scratch.names().size() > budget) {
            recordMissing(
                    missingByKey,
                    fileName,
                    methodKey,
                    methodSig + " scratchSlots.names.size=" + scratch.names().size() + " exceeds budget=" + budget,
                    version);
        }
        int maxScratchExtent = Math.max(0, budget);
        for (final Map.Entry<String, List<Integer>> group : scratch.slotGroups().entrySet()) {
            final String groupName = group.getKey();
            for (final int offset : group.getValue()) {
                if (offset < 0) {
                    recordMissing(
                            missingByKey,
                            fileName,
                            methodKey,
                            methodSig + " scratchSlots.slotGroups." + groupName + " offset=" + offset + " < 0",
                            version);
                } else if (budget > 0 && offset >= budget) {
                    recordMissing(
                            missingByKey,
                            fileName,
                            methodKey,
                            methodSig + " scratchSlots.slotGroups." + groupName + " offset=" + offset + " >= budget="
                                    + budget,
                            version);
                }
                if (offset >= 0 && offset + 1 > maxScratchExtent) {
                    maxScratchExtent = offset + 1;
                }
            }
        }

        // 2. Lazily parse host method local layout and validate hostSlots + scratchSlots bounds.
        if (hostSlots.isEmpty() && maxScratchExtent == 0 && safetyMargin == 0) {
            return;
        }
        final HostTableJarVerifier.MethodLocalLayout layout =
                inventory.readMethodLocalLayout(owner, methodName, descriptor);
        if (layout == null) {
            return;
        }
        if (!layout.hasCode()) {
            recordMissing(
                    missingByKey,
                    fileName,
                    methodKey,
                    methodSig + " has no Code attribute for hostSlots/scratchSlots verification",
                    version);
            return;
        }

        final int maxLocals = layout.maxLocals();
        final int paramSlotCount = layout.paramSlotCount();
        final Set<Integer> accessedSlots = layout.accessedSlots();
        final int scratchBase = maxLocals + Math.max(0, safetyMargin);

        for (final Map.Entry<String, Integer> slotEntry : hostSlots.entrySet()) {
            final String slotName = slotEntry.getKey();
            final int slotIndex = slotEntry.getValue();
            if (slotIndex < 0 || slotIndex >= maxLocals) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        methodSig + " hostSlot '" + slotName + "'=" + slotIndex + " out of bounds (maxLocals="
                                + maxLocals + ")",
                        version);
                continue;
            }
            if (slotIndex >= paramSlotCount && !accessedSlots.contains(slotIndex)) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        methodSig + " hostSlot '" + slotName + "'=" + slotIndex
                                + " not accessed in method body (paramSlots=" + paramSlotCount + ", maxLocals="
                                + maxLocals + ")",
                        version);
            }
            if (maxScratchExtent > 0 && slotIndex >= scratchBase) {
                recordMissing(
                        missingByKey,
                        fileName,
                        methodKey,
                        methodSig + " hostSlot '" + slotName + "'=" + slotIndex + " conflicts with scratchBase="
                                + scratchBase,
                        version);
            }
        }

        if (maxScratchExtent > 0 && (long) scratchBase + maxScratchExtent > 65535L) {
            recordMissing(
                    missingByKey,
                    fileName,
                    methodKey,
                    methodSig + " scratchSlots overflow u2 maxLocals (" + scratchBase + " + " + maxScratchExtent + ")",
                    version);
        }
    }

    private static BytecodeContractShapeFixtures.ContractShapeFixture loadShapeFixtureIfPresent(
            final Path shapesDir, final String contractId) throws IOException {
        if (shapesDir == null) {
            return null;
        }
        final Path fixturePath = shapesDir.resolve(contractId + ".json");
        if (!Files.isRegularFile(fixturePath)) {
            return null;
        }
        return BytecodeContractShapeFixtures.load(fixturePath);
    }

    private static void verifyExpectedShape(
            final HostTableJarVerifier.JarInventory inventory,
            final String owner,
            final String methodName,
            final String descriptor,
            final BytecodeContractTable.MethodContract resolved,
            final BytecodeContractShapeFixtures.ContractShapeFixture shapeFixture,
            final boolean requireFixtureForDigest,
            final String fileName,
            final String methodKey,
            final String entryId,
            final String version,
            final Set<String> missingExpectedShapeEntries,
            final Map<MissingKey, List<String>> missingByKey)
            throws IOException {
        final byte[] classBytes = inventory.readClassBytes(owner);
        if (classBytes == null) {
            return;
        }
        final String methodSig = owner + "." + methodName + descriptor;
        final List<String> observed = ReviewedMethodShape.read(classBytes, owner, methodName, descriptor);
        if (!resolved.hasExpectedShape()) {
            if (observed != null) {
                missingExpectedShapeEntries.add(entryId);
            }
            return;
        }
        if (observed == null) {
            recordMissing(
                    missingByKey,
                    fileName,
                    methodKey,
                    methodSig + " expectedShape declared but method has no concrete bytecode shape",
                    version);
            return;
        }
        final String declaredSha256 = resolved.expectedShapeSha256();
        if (declaredSha256 != null) {
            final List<String> fixtureExpected =
                    shapeFixture != null ? shapeFixture.resolveExpectedShape(methodKey, version) : null;
            if (requireFixtureForDigest) {
                if (fixtureExpected == null) {
                    recordMissing(
                            missingByKey,
                            fileName,
                            methodKey,
                            methodSig + " missing expectedShape test fixture for " + entryId,
                            version);
                } else {
                    final String fixtureSha256 = ReviewedMethodShape.digest(fixtureExpected);
                    if (!declaredSha256.equals(fixtureSha256)) {
                        recordMissing(
                                missingByKey,
                                fileName,
                                methodKey,
                                methodSig + " expectedShapeSha256 drift between runtime contract (" + declaredSha256
                                        + ") and test fixture (" + fixtureSha256 + ")",
                                version);
                    }
                }
            }
            final String observedSha256 = ReviewedMethodShape.digest(observed);
            if (!declaredSha256.equals(observedSha256)) {
                final List<String> diagnosticExpected =
                        fixtureExpected != null ? fixtureExpected : resolved.expectedShape();
                if (!diagnosticExpected.isEmpty()) {
                    recordShapeTokenMismatch(
                            missingByKey, fileName, methodKey, methodSig, diagnosticExpected, observed, version);
                } else {
                    recordMissing(
                            missingByKey,
                            fileName,
                            methodKey,
                            methodSig + " expectedShapeSha256 mismatch (expected=" + declaredSha256 + ", observed="
                                    + observedSha256 + ")",
                            version);
                }
            }
            return;
        }
        final List<String> expected = resolved.expectedShape();
        if (!expected.equals(observed)) {
            recordShapeTokenMismatch(missingByKey, fileName, methodKey, methodSig, expected, observed, version);
        }
    }

    private static void recordShapeTokenMismatch(
            final Map<MissingKey, List<String>> missingByKey,
            final String fileName,
            final String methodKey,
            final String methodSig,
            final List<String> expected,
            final List<String> observed,
            final String version) {
        final int minLen = Math.min(expected.size(), observed.size());
        int firstDiff = minLen;
        for (int i = 0; i < minLen; i++) {
            if (!expected.get(i).equals(observed.get(i))) {
                firstDiff = i;
                break;
            }
        }
        final String expectedToken = firstDiff < expected.size() ? expected.get(firstDiff) : "<end>";
        final String observedToken = firstDiff < observed.size() ? observed.get(firstDiff) : "<end>";
        recordMissing(
                missingByKey,
                fileName,
                methodKey,
                methodSig + " expectedShape mismatch at index " + firstDiff + " (expected=" + expectedToken
                        + ", observed=" + observedToken + ", expectedSize=" + expected.size() + ", observedSize="
                        + observed.size() + ")",
                version);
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
