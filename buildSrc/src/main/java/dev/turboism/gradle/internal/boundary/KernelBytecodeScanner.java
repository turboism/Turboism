package dev.turboism.gradle.internal.boundary;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Unified pure-kernel source-import and compiled-bytecode boundary scanner.
 *
 * <p>Replaces the duplicated bytecode needle loops for {@code :persistence-core} and
 * {@code :compatibility-policy} with a single parameterized scanner that reuses
 * {@link PluginClassReferences#indexOfNeedle} and {@link PluginClassReferences#isBinaryNameByte}.
 */
public final class KernelBytecodeScanner {

    private static final byte[] BINARY_NEEDLE = "dev/turboism/".getBytes(StandardCharsets.UTF_8);

    private static final byte[] DOTTED_NEEDLE = "dev.turboism.".getBytes(StandardCharsets.UTF_8);

    private KernelBytecodeScanner() {}

    /**
     * Scans one compiled {@code .class} file against a pure-kernel bytecode boundary rule.
     *
     * <p>Checks occur in deterministic order:
     *
     * <ol>
     *   <li>Forbidden raw binary prefixes (e.g. {@code javax/swing/}, {@code com/live2d/}).
     *   <li>Binary {@code dev/turboism/<segment>} references outside {@code allowedDevTurboismRoots}.
     *   <li>Dotted {@code dev.turboism.<segment>} string payloads outside
     *       {@code allowedDevTurboismRoots}.
     *   <li>Restricted binary prefixes with an explicit member allowlist (for example, allowing only
     *       {@code java/io/IOException} under {@code java/io/} in {@code :persistence-core}).
     * </ol>
     *
     * @param relativePath path relative to the repository root reported in violation messages
     * @param bytes raw {@code .class} file bytes
     * @param rule parameterized kernel bytecode rule
     * @return violation messages in deterministic scan order
     */
    public static List<String> scanClassBytes(String relativePath, byte[] bytes, Rule rule) {
        List<String> violations = new ArrayList<>();
        for (String prefix : rule.forbiddenBinaryPrefixes()) {
            byte[] needle = prefix.getBytes(StandardCharsets.UTF_8);
            if (PluginClassReferences.indexOfNeedle(bytes, needle, 0) >= 0) {
                violations.add(rule.ownerLabel() + " class " + relativePath + " references forbidden " + prefix);
            }
        }
        scanDevTurboismReferences(relativePath, bytes, BINARY_NEEDLE, "dev/turboism/", rule, violations);
        scanDevTurboismReferences(relativePath, bytes, DOTTED_NEEDLE, "dev.turboism.", rule, violations);
        for (Map.Entry<String, Set<String>> entry :
                rule.allowedBinaryPrefixMembers().entrySet()) {
            String binaryPrefix = entry.getKey();
            Set<String> allowedMembers = entry.getValue();
            byte[] needle = binaryPrefix.getBytes(StandardCharsets.UTF_8);
            String dottedPrefix = binaryPrefix.replace('/', '.');
            int offset = PluginClassReferences.indexOfNeedle(bytes, needle, 0);
            while (offset >= 0) {
                String segment = segmentAfter(bytes, needle, offset);
                if (!segment.isEmpty() && !allowedMembers.contains(segment)) {
                    violations.add(rule.ownerLabel()
                            + " class "
                            + relativePath
                            + " references forbidden "
                            + dottedPrefix
                            + segment);
                }
                offset = PluginClassReferences.indexOfNeedle(bytes, needle, offset + needle.length);
            }
        }
        return violations;
    }

    /**
     * Scans a pure-kernel production Java source file's {@code import} statements against its
     * allowlisted import prefixes.
     *
     * @param relativePath path relative to the repository root reported in violation messages
     * @param lines source file lines in 1-based line order
     * @param rule parameterized kernel rule containing {@code ownerLabel},
     *     {@code importRejectionDescription}, and {@code allowedImportPrefixes}
     * @return violation messages in line order
     */
    public static List<String> scanSourceImports(String relativePath, List<String> lines, Rule rule) {
        List<String> violations = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            String trimmed = lines.get(index).trim();
            if (!trimmed.startsWith("import ")) {
                continue;
            }
            String imported = trimmed.substring("import ".length());
            if (imported.startsWith("static ")) {
                imported = imported.substring("static ".length());
            }
            if (imported.endsWith(";")) {
                imported = imported.substring(0, imported.length() - 1);
            }
            imported = imported.trim();
            boolean allowed = false;
            for (String prefix : rule.allowedImportPrefixes()) {
                if (imported.startsWith(prefix)) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) {
                violations.add(rule.ownerLabel()
                        + " import rejected in "
                        + relativePath
                        + ":"
                        + (index + 1)
                        + ": "
                        + rule.importRejectionDescription()
                        + " must not name '"
                        + imported
                        + "'");
            }
        }
        return violations;
    }

    private static void scanDevTurboismReferences(
            String relativePath,
            byte[] bytes,
            byte[] needle,
            String displayPrefix,
            Rule rule,
            List<String> violations) {
        int offset = PluginClassReferences.indexOfNeedle(bytes, needle, 0);
        while (offset >= 0) {
            String segment = segmentAfter(bytes, needle, offset);
            if (!segment.isEmpty() && !rule.allowedDevTurboismRoots().contains(segment)) {
                violations.add(rule.ownerLabel()
                        + " class "
                        + relativePath
                        + " references forbidden package "
                        + displayPrefix
                        + segment);
            }
            offset = PluginClassReferences.indexOfNeedle(bytes, needle, offset + needle.length);
        }
    }

    private static String segmentAfter(byte[] bytes, byte[] needle, int offset) {
        int start = offset + needle.length;
        int end = start;
        while (end < bytes.length && PluginClassReferences.isBinaryNameByte(bytes[end])) {
            end++;
        }
        return new String(bytes, start, end - start, StandardCharsets.UTF_8);
    }

    /**
     * Parameterized isolation contract for one pure-kernel module.
     *
     * @param projectPath Gradle project path (e.g. {@code :persistence-core})
     * @param ownerLabel human-readable module label used in violation messages
     * @param sourceDir repository-relative production Java source directory
     * @param importRejectionDescription phrase describing the kernel in import violation messages
     * @param allowedImportPrefixes allowlisted source import prefixes
     * @param forbiddenBinaryPrefixes forbidden bytecode binary prefixes
     * @param allowedDevTurboismRoots allowed {@code dev/turboism/<root>} and
     *     {@code dev.turboism.<root>} segments
     * @param allowedBinaryPrefixMembers restricted binary prefixes mapped to their exclusively
     *     permitted immediate class names (e.g. {@code "java/io/" -> {"IOException"}})
     */
    public record Rule(
            String projectPath,
            String ownerLabel,
            String sourceDir,
            String importRejectionDescription,
            List<String> allowedImportPrefixes,
            List<String> forbiddenBinaryPrefixes,
            Set<String> allowedDevTurboismRoots,
            Map<String, Set<String>> allowedBinaryPrefixMembers) {}
}
