package dev.turboism.mapping.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Static verifier that checks every concrete {@code com/live2d/*} method entry in
 * {@code bytecode-contracts/*.json} against reviewed Cubism host JAR class and ASM9 member
 * inventories, reusing {@link HostTableJarVerifier.JarInventory} and runtime
 * {@link BytecodeContractTable} version resolution.
 */
final class BytecodeContractJarVerifier {

    private static final String CUBISM_OWNER_PREFIX = "com/live2d/";

    private BytecodeContractJarVerifier() {}

    record MissingEntry(String contractFile, String methodKey, String targetSignature, List<String> missingVersions) {
        String format() {
            return contractFile + " [" + methodKey + "] -> " + targetSignature + " missing in " + missingVersions;
        }
    }

    record VerificationResult(
            int versionsChecked, int contractsChecked, int concreteChecksPerformed, List<MissingEntry> missingEntries) {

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
                    .append(" concrete check(s):");
            for (final MissingEntry entry : missingEntries) {
                sb.append('\n').append("  - ").append(entry.format());
            }
            return sb.toString();
        }
    }

    /**
     * Verifies all concrete {@code com/live2d/*} method contracts in {@code contractPaths}
     * against {@code inventoriesByVersion}.
     */
    static VerificationResult verifyInventories(
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion, final List<Path> contractPaths)
            throws IOException {
        final List<String> allVersions = List.copyOf(inventoriesByVersion.keySet());
        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        int contractsChecked = 0;
        int concreteChecks = 0;

        for (final Path contractPath : contractPaths) {
            final String fileName = contractPath.getFileName().toString();
            final String json = Files.readString(contractPath, StandardCharsets.UTF_8);
            final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.parse(json, fileName);
            contractsChecked++;

            for (final Map.Entry<String, BytecodeContractTable.MethodContract> entry :
                    contract.methods().entrySet()) {
                final String methodKey = entry.getKey();
                final BytecodeContractTable.MethodContract baseMethod = entry.getValue();

                for (final String version : allVersions) {
                    if (!contract.supportsVersion(version) || !baseMethod.supportsVersion(version)) {
                        continue;
                    }
                    final BytecodeContractTable.MethodContract resolved = baseMethod.forVersion(version);
                    final String rawOwner = resolved.owner();
                    if (rawOwner == null || BytecodeContractTable.WILDCARD.equals(rawOwner)) {
                        continue;
                    }
                    final String owner = rawOwner.replace('.', '/');
                    if (!owner.startsWith(CUBISM_OWNER_PREFIX)) {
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
                        continue;
                    }

                    final HostTableJarVerifier.ClassMembers members = inventory.readMembers(owner);
                    if (concreteMethod) {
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
                allVersions.size(), contractsChecked, concreteChecks, List.copyOf(missingEntries));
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
