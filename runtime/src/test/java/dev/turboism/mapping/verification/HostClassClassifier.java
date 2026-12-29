package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unified, JSON-policy-driven classifier distinguishing Cubism host classes (named host packages
 * and default-package obfuscated classes) from Turboism internal framework classes and external
 * non-host dependencies.
 *
 * <p>All package prefixes and default-package rules are loaded from
 * {@code scripts/verification-sources/host-class-classification.json} with zero hardcoded package
 * whitelists in Java.</p>
 */
final class HostClassClassifier {

    static final String POLICY_RELATIVE_PATH = "scripts/verification-sources/host-class-classification.json";
    private static final String EXPECTED_FORMAT = "turboism.host-class-classification/v1";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern DESCRIPTOR_OBJECT_TYPE_PATTERN = Pattern.compile("L([^;()\\[\\s]+);");

    private final List<String> hostPackagePrefixes;
    private final List<String> internalFrameworkPrefixes;
    private final List<String> externalNonHostPackagePrefixes;
    private final boolean failClosedDefaultPackage;
    private final Set<String> excludedDefaultPackageNames;

    private static final class DefaultHolder {
        private static final HostClassClassifier INSTANCE = loadDefault();

        private static HostClassClassifier loadDefault() {
            final Path policyPath =
                    EditorSelectorContractTestPaths.projectRoot().resolve(POLICY_RELATIVE_PATH);
            try {
                return load(policyPath);
            } catch (final IOException failure) {
                throw new UncheckedIOException(
                        "Failed to load host class classification policy: " + policyPath, failure);
            }
        }
    }

    private HostClassClassifier(
            final List<String> hostPackagePrefixes,
            final List<String> internalFrameworkPrefixes,
            final List<String> externalNonHostPackagePrefixes,
            final boolean failClosedDefaultPackage,
            final Set<String> excludedDefaultPackageNames) {
        this.hostPackagePrefixes = List.copyOf(hostPackagePrefixes);
        this.internalFrameworkPrefixes = List.copyOf(internalFrameworkPrefixes);
        this.externalNonHostPackagePrefixes = List.copyOf(externalNonHostPackagePrefixes);
        this.failClosedDefaultPackage = failClosedDefaultPackage;
        this.excludedDefaultPackageNames =
                Collections.unmodifiableSet(new LinkedHashSet<>(excludedDefaultPackageNames));
    }

    static HostClassClassifier defaultPolicy() {
        return DefaultHolder.INSTANCE;
    }

    static HostClassClassifier load(final Path policyPath) throws IOException {
        return parse(Files.readString(policyPath, StandardCharsets.UTF_8));
    }

    static HostClassClassifier parse(final String json) throws IOException {
        final JsonNode root = MAPPER.readTree(json);
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Host class classification policy must be a JSON object");
        }
        final String format = root.path("format").asText("");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalArgumentException("Unexpected host class classification policy format: " + format
                    + " (expected " + EXPECTED_FORMAT + ")");
        }
        final List<String> hostPrefixes = readRequiredStringList(root, "hostPackagePrefixes");
        final List<String> internalPrefixes = readRequiredStringList(root, "internalFrameworkPrefixes");
        final List<String> externalPrefixes = readRequiredStringList(root, "externalNonHostPackagePrefixes");
        final JsonNode defaultPkgNode = root.path("defaultPackageHostClass");
        final boolean failClosed =
                defaultPkgNode.path("failClosedInStructuredClassPositions").asBoolean(true);
        final Set<String> excluded = new LinkedHashSet<>(readOptionalStringList(defaultPkgNode, "excludedNames"));
        return new HostClassClassifier(hostPrefixes, internalPrefixes, externalPrefixes, failClosed, excluded);
    }

    List<String> hostPackagePrefixes() {
        return hostPackagePrefixes;
    }

    List<String> internalFrameworkPrefixes() {
        return internalFrameworkPrefixes;
    }

    List<String> externalNonHostPackagePrefixes() {
        return externalNonHostPackagePrefixes;
    }

    boolean failClosedDefaultPackage() {
        return failClosedDefaultPackage;
    }

    /** Returns true when {@code name} starts with a configured Cubism host package prefix. */
    boolean isNamedHostPackage(final String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        final String normalized = normalizeInternalName(name);
        return startsWithAny(normalized, hostPackagePrefixes);
    }

    /** Returns true when {@code name} starts with a configured internal framework prefix. */
    boolean isInternalFrameworkClass(final String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        final String normalized = normalizeInternalName(name);
        return startsWithAny(normalized, internalFrameworkPrefixes);
    }

    /** Returns true when {@code name} starts with a configured external non-host prefix. */
    boolean isExternalNonHostClass(final String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        final String normalized = normalizeInternalName(name);
        return startsWithAny(normalized, externalNonHostPackagePrefixes);
    }

    /**
     * Returns true when {@code name} belongs to an external library or internal framework package
     * (never a Cubism host class).
     */
    boolean isNonHostOwner(final String name) {
        return isExternalNonHostClass(name) || isInternalFrameworkClass(name);
    }

    /**
     * Returns true when {@code name} is a valid unqualified JVM internal class name in the default
     * package (no {@code /}, no {@code .}, not an array/descriptor/wildcard, and not excluded).
     */
    boolean isDefaultPackageHostClass(final String name) {
        if (name == null || name.isBlank() || excludedDefaultPackageNames.contains(name)) {
            return false;
        }
        if (startsWithAny(name, externalNonHostPackagePrefixes)) {
            return false;
        }
        if (!Character.isJavaIdentifierStart(name.charAt(0))) {
            return false;
        }
        for (int i = 1; i < name.length(); i++) {
            if (!Character.isJavaIdentifierPart(name.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Classifies a structured class owner for Cubism host verification
     * ({@link BytecodeContractJarVerifier}, {@link BytecodeContractShapeMaterializer},
     * {@link AsmEmissionContractScanner}). Matches named host packages and, when fail-closed mode
     * is enabled, any valid default-package internal class name.
     */
    boolean isHostOwner(final String owner) {
        if (owner == null || owner.isBlank() || isNonHostOwner(owner)) {
            return false;
        }
        if (isNamedHostPackage(owner)) {
            return true;
        }
        return failClosedDefaultPackage && isDefaultPackageHostClass(owner);
    }

    /**
     * Returns true when {@code name} starts with a named host package prefix (and optionally an
     * internal framework prefix, for host-table contexts that also validate framework paths).
     */
    boolean isHostClassPath(final String name, final boolean includeInternalFramework) {
        if (isNamedHostPackage(name)) {
            return true;
        }
        return includeInternalFramework && isInternalFrameworkClass(name);
    }

    /**
     * Returns true when {@code name} in a structured class position (descriptor object type,
     * compound owner/type, or {@code .class} resource) should be verified as a host class.
     */
    boolean isHostClassInStructuredPosition(final String name, final boolean includeInternalFramework) {
        if (name == null || name.isBlank() || isExternalNonHostClass(name)) {
            return false;
        }
        if (isHostClassPath(name, includeInternalFramework)) {
            return true;
        }
        return failClosedDefaultPackage && isDefaultPackageHostClass(name);
    }

    /**
     * Extracts all host internal class names referenced by {@code L<internalName>;} tokens inside a
     * JVM field or method descriptor, including default-package host classes such as {@code LT;}.
     */
    List<String> extractDescriptorHostClasses(final String descriptor, final boolean includeInternalFramework) {
        if (descriptor == null || descriptor.indexOf('L') < 0 || descriptor.indexOf(';') < 0) {
            return List.of();
        }
        final List<String> classes = new ArrayList<>();
        final Matcher matcher = DESCRIPTOR_OBJECT_TYPE_PATTERN.matcher(descriptor);
        while (matcher.find()) {
            final String candidate = matcher.group(1);
            if (isHostClassInStructuredPosition(candidate, includeInternalFramework)) {
                classes.add(normalizeInternalName(candidate));
            }
        }
        return classes;
    }

    private static boolean startsWithAny(final String normalized, final List<String> prefixes) {
        for (final String prefix : prefixes) {
            if (normalized.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeInternalName(final String name) {
        return name.replace('.', '/');
    }

    private static List<String> readRequiredStringList(final JsonNode root, final String field) {
        final List<String> values = readOptionalStringList(root, field);
        if (values.isEmpty()) {
            throw new IllegalArgumentException(
                    "Host class classification policy missing non-empty array field: " + field);
        }
        return values;
    }

    private static List<String> readOptionalStringList(final JsonNode parent, final String field) {
        final JsonNode array = parent.get(field);
        if (array == null || !array.isArray()) {
            return List.of();
        }
        final List<String> values = new ArrayList<>(array.size());
        for (final JsonNode item : array) {
            if (item.isTextual() && !item.asText().isBlank()) {
                values.add(item.asText());
            }
        }
        return values;
    }
}
