package dev.turboism.mapping.verification.contract;

import dev.turboism.mapping.verification.contract.BytecodeContractTable.CalleeReference;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.FieldReference;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.MethodContract;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.MethodOverride;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.ReferenceResolver;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Version-boundary matching, override resolution, reference expansion, and shape matching for
 * {@link BytecodeContractTable}.
 */
final class BytecodeContractMatcher {

    /** Strict {@code MAJOR.MINOR.PATCH} pattern for machine-verifiable version boundaries. */
    private static final Pattern VERSION_PATTERN = Pattern.compile("\\d+\\.\\d+\\.\\d+");

    /** Inclusive version-range separator. */
    static final String RANGE_SEPARATOR = "..";

    private BytecodeContractMatcher() {}

    static boolean isValidVersion(final String value) {
        return VERSION_PATTERN.matcher(value).matches();
    }

    static boolean isValidVersionRange(final String range) {
        final int sep = range.indexOf(RANGE_SEPARATOR);
        if (sep <= 0 || range.indexOf(RANGE_SEPARATOR, sep + RANGE_SEPARATOR.length()) >= 0) {
            return false;
        }
        final String start = range.substring(0, sep);
        final String end = range.substring(sep + RANGE_SEPARATOR.length());
        return VERSION_PATTERN.matcher(start).matches()
                && VERSION_PATTERN.matcher(end).matches()
                && compareVersions(start, end) <= 0;
    }

    static boolean matchesBoundaries(final String version, final String supportedSince, final String supportedRange) {
        if (supportedSince != null && compareVersions(version, supportedSince) < 0) {
            return false;
        }
        if (supportedRange != null && !matchesVersionSpec(version, supportedRange)) {
            return false;
        }
        return true;
    }

    static boolean matchesVersionSpec(final String version, final String spec) {
        final int sep = spec.indexOf(RANGE_SEPARATOR);
        if (sep < 0) {
            return version.equals(spec);
        }
        final String start = spec.substring(0, sep);
        final String end = spec.substring(sep + RANGE_SEPARATOR.length());
        return compareVersions(version, start) >= 0 && compareVersions(version, end) <= 0;
    }

    private static int compareVersions(final String left, final String right) {
        final String[] a = left.split("\\.");
        final String[] b = right.split("\\.");
        final int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            final int ai = i < a.length ? Integer.parseInt(a[i]) : 0;
            final int bi = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (ai != bi) {
                return Integer.compare(ai, bi);
            }
        }
        return 0;
    }

    static MethodContract forVersion(
            final MethodContract contract, final String version, final ReferenceResolver resolver) {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(resolver, "resolver");
        final Map<String, MethodOverride> overrides = contract.overrides();
        MethodOverride override = overrides.get(version);
        if (override == null) {
            for (final Map.Entry<String, MethodOverride> entry : overrides.entrySet()) {
                if (entry.getKey().contains(RANGE_SEPARATOR) && matchesVersionSpec(version, entry.getKey())) {
                    override = entry.getValue();
                    break;
                }
            }
        }
        final String rawOwner = override != null && override.owner() != null ? override.owner() : contract.owner();
        final String rawMethod = override != null && override.method() != null ? override.method() : contract.method();
        final String rawDescriptor =
                override != null && override.descriptor() != null ? override.descriptor() : contract.descriptor();
        final Set<String> mergedRequiredAccess = override != null && override.requiredAccess() != null
                ? override.requiredAccess()
                : contract.requiredAccess();
        final Set<String> mergedForbiddenAccess = override != null && override.forbiddenAccess() != null
                ? override.forbiddenAccess()
                : contract.forbiddenAccess();
        final List<FieldReference> rawFields = override != null && override.referencedFields() != null
                ? override.referencedFields()
                : contract.referencedFields();
        final List<CalleeReference> rawCallees = override != null && override.referencedCallees() != null
                ? override.referencedCallees()
                : contract.referencedCallees();
        final boolean hasRefs = BytecodeContractModel.isReference(rawOwner)
                || BytecodeContractModel.isReference(rawMethod)
                || BytecodeContractModel.isReference(rawDescriptor)
                || hasFieldRef(rawFields)
                || hasCalleeRef(rawCallees);
        if (override == null && !hasRefs) {
            return contract;
        }
        final String id = contract.id();
        final String resolvedOwner = resolveReference(rawOwner, version, resolver, id + ".owner");
        final String resolvedMethod = resolveReference(rawMethod, version, resolver, id + ".method");
        final String resolvedDescriptor = resolveReference(rawDescriptor, version, resolver, id + ".descriptor");
        final List<FieldReference> resolvedFields = resolveFieldReferences(rawFields, version, resolver, id);
        final List<CalleeReference> resolvedCallees = resolveCalleeReferences(rawCallees, version, resolver, id);
        final Map<String, Integer> mergedSlots;
        if (override == null || override.hostSlots() == null) {
            mergedSlots = contract.hostSlots();
        } else {
            final Map<String, Integer> combined = new LinkedHashMap<>(contract.hostSlots());
            combined.putAll(override.hostSlots());
            mergedSlots = combined;
        }
        final boolean overrideHasShape =
                override != null && (override.expectedShape() != null || override.expectedShapeSha256() != null);
        final List<String> resolvedShape = overrideHasShape
                ? (override.expectedShape() != null ? override.expectedShape() : List.of())
                : contract.expectedShape();
        final String resolvedShapeSha256 =
                overrideHasShape ? override.expectedShapeSha256() : contract.expectedShapeSha256();
        return new MethodContract(
                id,
                resolvedOwner,
                resolvedMethod,
                resolvedDescriptor,
                contract.supportedSince(),
                contract.supportedRange(),
                mergedRequiredAccess,
                mergedForbiddenAccess,
                resolvedFields,
                resolvedCallees,
                mergedSlots,
                override != null && override.scratchSlots() != null ? override.scratchSlots() : contract.scratchSlots(),
                resolvedShape,
                resolvedShapeSha256,
                Map.of(),
                contract.unsupportedVersions());
    }

    static MethodContract matchVersioned(
            final MethodContract contract,
            final String targetOwner,
            final String targetMethod,
            final String targetDesc,
            final ReferenceResolver resolver) {
        if (!BytecodeContractModel.isReference(contract.owner())
                && !BytecodeContractModel.isReference(contract.method())
                && !BytecodeContractModel.isReference(contract.descriptor())
                && contract.matchesSignature(targetOwner, targetMethod, targetDesc)) {
            return contract;
        }
        boolean hasRangeOverride = false;
        for (final String version : contract.overrides().keySet()) {
            if (version.contains(RANGE_SEPARATOR)) {
                hasRangeOverride = true;
                continue;
            }
            if (contract.supportsVersion(version)) {
                final MethodContract resolved = forVersion(contract, version, resolver);
                if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)) {
                    return resolved;
                }
            }
        }
        if (hasAnyReference(contract) || hasRangeOverride) {
            for (final String version : resolver.reviewedVersions()) {
                if (!contract.supportsVersion(version)) {
                    continue;
                }
                final MethodContract resolved = forVersion(contract, version, resolver);
                if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)) {
                    return resolved;
                }
            }
        }
        return null;
    }

    static boolean hasDeclaredExpectedShapeFor(
            final MethodContract contract,
            final String targetOwner,
            final String targetMethod,
            final String targetDesc,
            final ReferenceResolver resolver) {
        if (!BytecodeContractModel.isReference(contract.owner())
                && !BytecodeContractModel.isReference(contract.method())
                && !BytecodeContractModel.isReference(contract.descriptor())
                && contract.matchesSignature(targetOwner, targetMethod, targetDesc)
                && contract.hasExpectedShape()) {
            return true;
        }
        boolean hasRangeOverride = false;
        for (final String version : contract.overrides().keySet()) {
            if (version.contains(RANGE_SEPARATOR)) {
                hasRangeOverride = true;
                continue;
            }
            if (contract.supportsVersion(version)) {
                final MethodContract resolved = forVersion(contract, version, resolver);
                if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc) && resolved.hasExpectedShape()) {
                    return true;
                }
            }
        }
        if (hasAnyReference(contract) || hasRangeOverride) {
            for (final String version : resolver.reviewedVersions()) {
                if (!contract.supportsVersion(version)) {
                    continue;
                }
                final MethodContract resolved = forVersion(contract, version, resolver);
                if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc) && resolved.hasExpectedShape()) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean matchesDeclaredExpectedShape(
            final MethodContract contract,
            final String targetOwner,
            final String targetMethod,
            final String targetDesc,
            final List<String> observedShape,
            final ReferenceResolver resolver) {
        Objects.requireNonNull(observedShape, "observedShape");
        final String[] observedDigestCache = new String[1];
        if (!BytecodeContractModel.isReference(contract.owner())
                && !BytecodeContractModel.isReference(contract.method())
                && !BytecodeContractModel.isReference(contract.descriptor())
                && contract.matchesSignature(targetOwner, targetMethod, targetDesc)
                && contract.hasExpectedShape()
                && matchesExpectedShapeWithDigest(contract, observedShape, observedDigestCache)) {
            return true;
        }
        boolean hasRangeOverride = false;
        for (final String version : contract.overrides().keySet()) {
            if (version.contains(RANGE_SEPARATOR)) {
                hasRangeOverride = true;
                continue;
            }
            if (contract.supportsVersion(version)) {
                final MethodContract resolved = forVersion(contract, version, resolver);
                if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)
                        && resolved.hasExpectedShape()
                        && matchesExpectedShapeWithDigest(resolved, observedShape, observedDigestCache)) {
                    return true;
                }
            }
        }
        if (hasAnyReference(contract) || hasRangeOverride) {
            for (final String version : resolver.reviewedVersions()) {
                if (!contract.supportsVersion(version)) {
                    continue;
                }
                final MethodContract resolved = forVersion(contract, version, resolver);
                if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)
                        && resolved.hasExpectedShape()
                        && matchesExpectedShapeWithDigest(resolved, observedShape, observedDigestCache)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesExpectedShapeWithDigest(
            final MethodContract contract, final List<String> observedShape, final String[] observedDigestCache) {
        if (contract.expectedShapeSha256() != null) {
            if (observedDigestCache[0] == null) {
                observedDigestCache[0] = BytecodeContractModel.digestShape(observedShape);
            }
            return contract.expectedShapeSha256().equals(observedDigestCache[0]);
        }
        return !contract.expectedShape().isEmpty() && contract.expectedShape().equals(observedShape);
    }

    private static boolean hasAnyReference(final MethodContract contract) {
        if (BytecodeContractModel.isReference(contract.owner())
                || BytecodeContractModel.isReference(contract.method())
                || BytecodeContractModel.isReference(contract.descriptor())
                || hasFieldRef(contract.referencedFields())
                || hasCalleeRef(contract.referencedCallees())) {
            return true;
        }
        for (final MethodOverride override : contract.overrides().values()) {
            if (BytecodeContractModel.isReference(override.owner())
                    || BytecodeContractModel.isReference(override.method())
                    || BytecodeContractModel.isReference(override.descriptor())
                    || (override.referencedFields() != null && hasFieldRef(override.referencedFields()))
                    || (override.referencedCallees() != null && hasCalleeRef(override.referencedCallees()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasFieldRef(final List<FieldReference> refs) {
        for (final FieldReference ref : refs) {
            if (BytecodeContractModel.isReference(ref.owner())
                    || BytecodeContractModel.isReference(ref.name())
                    || BytecodeContractModel.isReference(ref.descriptor())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasCalleeRef(final List<CalleeReference> refs) {
        for (final CalleeReference ref : refs) {
            if (BytecodeContractModel.isReference(ref.owner())
                    || BytecodeContractModel.isReference(ref.method())
                    || BytecodeContractModel.isReference(ref.descriptor())) {
                return true;
            }
        }
        return false;
    }

    private static List<FieldReference> resolveFieldReferences(
            final List<FieldReference> refs, final String version, final ReferenceResolver resolver, final String id) {
        if (refs.isEmpty() || !hasFieldRef(refs)) {
            return refs;
        }
        final List<FieldReference> resolved = new ArrayList<>(refs.size());
        for (int i = 0; i < refs.size(); i++) {
            final FieldReference ref = refs.get(i);
            final String ctx = id + ".referencedFields[" + i + "]";
            resolved.add(new FieldReference(
                    resolveReference(ref.owner(), version, resolver, ctx + ".owner"),
                    resolveReference(ref.name(), version, resolver, ctx + ".name"),
                    resolveReference(ref.descriptor(), version, resolver, ctx + ".descriptor")));
        }
        return resolved;
    }

    private static List<CalleeReference> resolveCalleeReferences(
            final List<CalleeReference> refs, final String version, final ReferenceResolver resolver, final String id) {
        if (refs.isEmpty() || !hasCalleeRef(refs)) {
            return refs;
        }
        final List<CalleeReference> resolved = new ArrayList<>(refs.size());
        for (int i = 0; i < refs.size(); i++) {
            final CalleeReference ref = refs.get(i);
            final String ctx = id + ".referencedCallees[" + i + "]";
            resolved.add(new CalleeReference(
                    resolveReference(ref.owner(), version, resolver, ctx + ".owner"),
                    resolveReference(ref.method(), version, resolver, ctx + ".method"),
                    resolveReference(ref.descriptor(), version, resolver, ctx + ".descriptor")));
        }
        return resolved;
    }

    private static String resolveReference(
            final String value, final String version, final ReferenceResolver resolver, final String context) {
        if (!BytecodeContractModel.isReference(value)) {
            return value;
        }
        if (value.startsWith(BytecodeContractTable.TARGET_TABLE_REF_PREFIX)) {
            final String rest = value.substring(BytecodeContractTable.TARGET_TABLE_REF_PREFIX.length());
            final int hash = rest.indexOf('#');
            final String tableId = rest.substring(0, hash);
            final String key = rest.substring(hash + 1);
            return resolver.resolveTargetTableValue(tableId, version, key)
                    .orElseThrow(() -> new IllegalStateException("unresolved bytecode contract reference '" + value
                            + "' for version " + version + " at " + context));
        }
        final String alias = value.substring(1);
        return resolver.resolveCatalogClass(alias, version)
                .orElseThrow(() -> new IllegalStateException(
                        "unresolved host catalog reference '" + value + "' for version " + version + " at " + context));
    }
}
