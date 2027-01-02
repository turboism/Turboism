package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Static bytecode and schema verifier for {@code editor-history-closure-rules.json}.
 *
 * <p>Validates across reviewed Cubism JARs that:
 * <ul>
 *   <li>Every reviewed version is covered by either a rule variant or an explicit
 *       {@code excludedVersions} range with no overlaps and no stale exclusions.</li>
 *   <li>Every declared obfuscated closure class exists in the corresponding version JAR.</li>
 *   <li>Every closure class implements the Kotlin function interface required by its
 *       {@code entryKind} ({@code Function0} for {@code LOCAL_SIMPLE_UNDO}, {@code Function1} for
 *       {@code LAMBDA_UNDO}).</li>
 *   <li>Every declared {@code captureField} exists on the closure class and matches
 *       {@code captureFieldDescriptor} when specified.</li>
 * </ul>
 */
final class ClosureRuleJarVerifier {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ENTRY_KIND_LOCAL_SIMPLE_UNDO = "LOCAL_SIMPLE_UNDO";
    private static final String ENTRY_KIND_LAMBDA_UNDO = "LAMBDA_UNDO";
    private static final String INTERFACE_FUNCTION_0 = "kotlin/jvm/functions/Function0";
    private static final String INTERFACE_FUNCTION_1 = "kotlin/jvm/functions/Function1";
    private static final String SCHEMA_VERSION_MARKER = "<schema>";

    private ClosureRuleJarVerifier() {}

    record Failure(String ruleId, String version, String closureClass, String detail) {
        String format() {
            final StringBuilder sb = new StringBuilder();
            sb.append(ruleId).append(" [").append(version).append(']');
            if (closureClass != null && !closureClass.isBlank()) {
                sb.append(' ').append(closureClass);
            }
            sb.append(": ").append(detail);
            return sb.toString();
        }
    }

    record VerificationResult(
            int versionsChecked,
            int rulesChecked,
            int classMappingsChecked,
            int captureFieldRulesChecked,
            int captureFieldChecksPerformed,
            int excludedVersionHits,
            List<Failure> failures) {

        boolean isSuccess() {
            return failures.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder();
            sb.append("Closure rule static JAR verification failed with ")
                    .append(failures.size())
                    .append(" error(s) across ")
                    .append(versionsChecked)
                    .append(" version(s), ")
                    .append(rulesChecked)
                    .append(" rule(s), ")
                    .append(classMappingsChecked)
                    .append(" class mapping(s), and ")
                    .append(captureFieldRulesChecked)
                    .append(" captureField rule(s):");
            for (final Failure failure : failures) {
                sb.append('\n').append("  - ").append(failure.format());
            }
            return sb.toString();
        }

        String formatSuccessSummary() {
            return "Verified "
                    + rulesChecked
                    + " closure rule(s), "
                    + classMappingsChecked
                    + " (version, closureClass) mapping(s), "
                    + captureFieldRulesChecked
                    + " captureField rule(s) ("
                    + captureFieldChecksPerformed
                    + " field check(s)), and "
                    + excludedVersionHits
                    + " explicit excluded version(s) across "
                    + versionsChecked
                    + " reviewed Cubism version(s)";
        }
    }

    /**
     * Verifies {@code editor-history-closure-rules.json} schema, version coverage, and ASM9
     * bytecode contracts against {@code inventoriesByVersion}.
     */
    static VerificationResult verifyInventories(
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion, final Path closureRulesPath)
            throws IOException {
        return verify(inventoriesByVersion.keySet(), inventoriesByVersion, closureRulesPath);
    }

    /**
     * Offline verification of {@code editor-history-closure-rules.json} schema, non-overlapping
     * version ranges, and complete reviewed-version coverage without requiring Cubism JARs.
     */
    static VerificationResult verifySchemaAndCoverageOffline(
            final Collection<String> reviewedVersions, final Path closureRulesPath) throws IOException {
        return verify(reviewedVersions, null, closureRulesPath);
    }

    private static VerificationResult verify(
            final Collection<String> reviewedVersions,
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion,
            final Path closureRulesPath)
            throws IOException {
        final Map<String, VersionTuple> parsedReviewedVersions = new LinkedHashMap<>();
        for (final String version : reviewedVersions) {
            parsedReviewedVersions.put(version, VersionTuple.parse(version));
        }

        final JsonNode root = MAPPER.readTree(closureRulesPath.toFile());
        final JsonNode rulesNode = root.path("rules");
        final List<Failure> failures = new ArrayList<>();
        if (!rulesNode.isArray() || rulesNode.isEmpty()) {
            failures.add(new Failure("<catalog>", SCHEMA_VERSION_MARKER, null, "rules array is missing or empty"));
            return new VerificationResult(parsedReviewedVersions.size(), 0, 0, 0, 0, 0, List.copyOf(failures));
        }

        int rulesChecked = 0;
        int classMappingsChecked = 0;
        int captureFieldRulesChecked = 0;
        int captureFieldChecksPerformed = 0;
        int excludedVersionHits = 0;
        final Set<String> seenRuleIds = new LinkedHashSet<>();

        for (final JsonNode ruleNode : rulesNode) {
            rulesChecked++;
            final String ruleId = optionalText(ruleNode, "id").orElse("<unnamed-rule-" + rulesChecked + ">");
            if (!seenRuleIds.add(ruleId)) {
                failures.add(new Failure(ruleId, SCHEMA_VERSION_MARKER, null, "duplicate rule id"));
            }

            final String entryKind = optionalText(ruleNode, "entryKind").orElse("");
            final String expectedInterface = expectedInterfaceFor(entryKind);
            if (expectedInterface == null) {
                failures.add(new Failure(
                        ruleId,
                        SCHEMA_VERSION_MARKER,
                        null,
                        "unsupported entryKind '"
                                + entryKind
                                + "' (expected "
                                + ENTRY_KIND_LOCAL_SIMPLE_UNDO
                                + " or "
                                + ENTRY_KIND_LAMBDA_UNDO
                                + ")"));
            }

            final Optional<String> captureField = optionalText(ruleNode, "captureField");
            final Optional<String> captureFieldDescriptor = optionalText(ruleNode, "captureFieldDescriptor");
            if (captureFieldDescriptor.isPresent() && captureField.isEmpty()) {
                failures.add(new Failure(
                        ruleId, SCHEMA_VERSION_MARKER, null, "captureFieldDescriptor declared without captureField"));
            }
            if (captureField.isPresent()) {
                captureFieldRulesChecked++;
            }
            validateAllowedTargetTypes(ruleId, ruleNode.path("allowedTargetTypes"), captureField, failures);

            final List<ParsedVariant> variants = parseVariants(ruleId, ruleNode.path("variants"), failures);
            final List<VersionRange> excludedRanges =
                    parseExcludedVersions(ruleId, ruleNode.path("excludedVersions"), failures);

            checkRangeOverlaps(ruleId, variants, excludedRanges, failures);
            checkExcludedRangesAgainstReviewed(ruleId, excludedRanges, parsedReviewedVersions, failures);

            for (final Map.Entry<String, VersionTuple> versionEntry : parsedReviewedVersions.entrySet()) {
                final String version = versionEntry.getKey();
                final VersionTuple tuple = versionEntry.getValue();

                final List<ParsedVariant> matchedVariants = new ArrayList<>();
                for (final ParsedVariant variant : variants) {
                    if (variant.range().contains(tuple)) {
                        matchedVariants.add(variant);
                    }
                }
                final boolean isExcluded = matchesAnyRange(excludedRanges, tuple);

                if (matchedVariants.isEmpty() && !isExcluded) {
                    failures.add(new Failure(
                            ruleId, version, null, "reviewed version not covered by any variant or excludedVersions"));
                    continue;
                }
                if (isExcluded && !matchedVariants.isEmpty()) {
                    failures.add(new Failure(
                            ruleId, version, null, "reviewed version matches both excludedVersions and a variant"));
                }
                if (isExcluded) {
                    excludedVersionHits++;
                }

                for (final ParsedVariant variant : matchedVariants) {
                    for (final String closureClass : variant.closureClasses()) {
                        classMappingsChecked++;
                        if (inventoriesByVersion == null) {
                            continue;
                        }
                        final HostTableJarVerifier.JarInventory inventory = inventoriesByVersion.get(version);
                        if (inventory == null) {
                            failures.add(new Failure(ruleId, version, closureClass, "missing JAR inventory"));
                            continue;
                        }
                        final String internalName = closureClass.replace('.', '/');
                        if (!inventory.classes().contains(internalName)) {
                            failures.add(new Failure(
                                    ruleId, version, closureClass, "closure class missing from Live2D_Cubism.jar"));
                            continue;
                        }

                        if (expectedInterface != null) {
                            final Set<String> interfaces = inventory.readInterfaces(internalName);
                            if (interfaces == null || !interfaces.contains(expectedInterface)) {
                                failures.add(new Failure(
                                        ruleId,
                                        version,
                                        closureClass,
                                        "expected interface "
                                                + expectedInterface
                                                + " for "
                                                + entryKind
                                                + " but found "
                                                + (interfaces == null ? "<unavailable>" : interfaces)));
                            }
                        }

                        if (captureField.isPresent()) {
                            captureFieldChecksPerformed++;
                            final String fieldName = captureField.orElseThrow();
                            final HostTableJarVerifier.ClassMembers members = inventory.readMembers(internalName);
                            if (members == null || !members.hasFieldNamed(fieldName)) {
                                failures.add(new Failure(
                                        ruleId,
                                        version,
                                        closureClass,
                                        "missing declared captureField '" + fieldName + "'"));
                            } else if (captureFieldDescriptor.isPresent()) {
                                final String expectedDesc = captureFieldDescriptor.orElseThrow();
                                if (!members.hasField(fieldName, expectedDesc)) {
                                    failures.add(new Failure(
                                            ruleId,
                                            version,
                                            closureClass,
                                            "captureField '"
                                                    + fieldName
                                                    + "' expected descriptor "
                                                    + expectedDesc
                                                    + " but found "
                                                    + members.fields().get(fieldName)));
                                }
                            }
                        }
                    }
                }
            }
        }

        return new VerificationResult(
                parsedReviewedVersions.size(),
                rulesChecked,
                classMappingsChecked,
                captureFieldRulesChecked,
                captureFieldChecksPerformed,
                excludedVersionHits,
                List.copyOf(failures));
    }

    private static void validateAllowedTargetTypes(
            final String ruleId,
            final JsonNode allowedNode,
            final Optional<String> captureField,
            final List<Failure> failures) {
        if (allowedNode.isMissingNode() || allowedNode.isNull()) {
            return;
        }
        if (!allowedNode.isArray()) {
            failures.add(new Failure(ruleId, SCHEMA_VERSION_MARKER, null, "allowedTargetTypes must be a JSON array"));
            return;
        }
        if (captureField.isEmpty()) {
            failures.add(new Failure(
                    ruleId, SCHEMA_VERSION_MARKER, null, "allowedTargetTypes declared without captureField"));
        }
        if (allowedNode.isEmpty()) {
            failures.add(new Failure(ruleId, SCHEMA_VERSION_MARKER, null, "allowedTargetTypes must not be empty"));
            return;
        }
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final Set<String> seen = new LinkedHashSet<>();
        for (final JsonNode entry : allowedNode) {
            if (!entry.isTextual() || entry.asText().isBlank()) {
                failures.add(new Failure(
                        ruleId, SCHEMA_VERSION_MARKER, null, "allowedTargetTypes contains blank or non-text entry"));
                continue;
            }
            final String targetType = entry.asText();
            if (!seen.add(targetType)) {
                failures.add(new Failure(
                        ruleId,
                        SCHEMA_VERSION_MARKER,
                        null,
                        "duplicate allowedTargetTypes entry '" + targetType + "'"));
                continue;
            }
            if (vocabulary.target(targetType).isEmpty()) {
                failures.add(new Failure(
                        ruleId,
                        SCHEMA_VERSION_MARKER,
                        null,
                        "unknown allowedTargetTypes entry '" + targetType + "' not in HistoryVocabulary"));
            }
        }
    }

    private static List<ParsedVariant> parseVariants(
            final String ruleId, final JsonNode variantsNode, final List<Failure> failures) {
        final List<ParsedVariant> result = new ArrayList<>();
        if (!variantsNode.isArray() || variantsNode.isEmpty()) {
            failures.add(new Failure(ruleId, SCHEMA_VERSION_MARKER, null, "variants array is missing or empty"));
            return result;
        }
        for (final JsonNode variantNode : variantsNode) {
            final Optional<String> versionSpec = optionalText(variantNode, "versions");
            if (versionSpec.isEmpty()) {
                failures.add(new Failure(ruleId, SCHEMA_VERSION_MARKER, null, "variant missing versions range"));
                continue;
            }
            final VersionRange range;
            try {
                range = VersionRange.parse(versionSpec.orElseThrow());
            } catch (IllegalArgumentException invalid) {
                failures.add(new Failure(
                        ruleId, SCHEMA_VERSION_MARKER, null, "invalid variant versions: " + invalid.getMessage()));
                continue;
            }
            final JsonNode classesNode = variantNode.path("closureClasses");
            final List<String> classes = new ArrayList<>();
            final Set<String> seenClasses = new LinkedHashSet<>();
            if (classesNode.isArray()) {
                for (final JsonNode classNode : classesNode) {
                    if (!classNode.isTextual() || classNode.asText().isBlank()) {
                        failures.add(new Failure(
                                ruleId,
                                versionSpec.orElseThrow(),
                                null,
                                "closureClasses contains blank or non-text entry"));
                        continue;
                    }
                    final String cls = classNode.asText();
                    if (!seenClasses.add(cls)) {
                        failures.add(new Failure(
                                ruleId, versionSpec.orElseThrow(), cls, "duplicate closureClass in variant"));
                    } else {
                        classes.add(cls);
                    }
                }
            }
            if (classes.isEmpty()) {
                failures.add(new Failure(ruleId, versionSpec.orElseThrow(), null, "variant has empty closureClasses"));
                continue;
            }
            result.add(new ParsedVariant(versionSpec.orElseThrow(), range, List.copyOf(classes)));
        }
        return result;
    }

    private static List<VersionRange> parseExcludedVersions(
            final String ruleId, final JsonNode excludedNode, final List<Failure> failures) {
        final List<VersionRange> result = new ArrayList<>();
        if (excludedNode.isMissingNode() || excludedNode.isNull()) {
            return result;
        }
        if (!excludedNode.isArray()) {
            failures.add(new Failure(ruleId, SCHEMA_VERSION_MARKER, null, "excludedVersions must be a JSON array"));
            return result;
        }
        for (final JsonNode entry : excludedNode) {
            if (!entry.isTextual() || entry.asText().isBlank()) {
                failures.add(new Failure(
                        ruleId, SCHEMA_VERSION_MARKER, null, "excludedVersions contains blank or non-text entry"));
                continue;
            }
            try {
                result.add(VersionRange.parse(entry.asText()));
            } catch (IllegalArgumentException invalid) {
                failures.add(new Failure(
                        ruleId,
                        SCHEMA_VERSION_MARKER,
                        null,
                        "invalid excludedVersions range: " + invalid.getMessage()));
            }
        }
        return result;
    }

    private static void checkRangeOverlaps(
            final String ruleId,
            final List<ParsedVariant> variants,
            final List<VersionRange> excludedRanges,
            final List<Failure> failures) {
        for (int i = 0; i < variants.size(); i++) {
            final ParsedVariant first = variants.get(i);
            for (int j = i + 1; j < variants.size(); j++) {
                final ParsedVariant second = variants.get(j);
                if (first.range().overlaps(second.range())) {
                    failures.add(new Failure(
                            ruleId,
                            SCHEMA_VERSION_MARKER,
                            null,
                            "overlapping variant version ranges: " + first.rawSpec() + " and " + second.rawSpec()));
                }
            }
        }
        for (int i = 0; i < excludedRanges.size(); i++) {
            final VersionRange first = excludedRanges.get(i);
            for (int j = i + 1; j < excludedRanges.size(); j++) {
                final VersionRange second = excludedRanges.get(j);
                if (first.overlaps(second)) {
                    failures.add(new Failure(
                            ruleId,
                            SCHEMA_VERSION_MARKER,
                            null,
                            "overlapping excludedVersions ranges: " + first.raw() + " and " + second.raw()));
                }
            }
            for (final ParsedVariant variant : variants) {
                if (first.overlaps(variant.range())) {
                    failures.add(new Failure(
                            ruleId,
                            SCHEMA_VERSION_MARKER,
                            null,
                            "excludedVersions range " + first.raw() + " overlaps variant range " + variant.rawSpec()));
                }
            }
        }
    }

    private static void checkExcludedRangesAgainstReviewed(
            final String ruleId,
            final List<VersionRange> excludedRanges,
            final Map<String, VersionTuple> reviewedVersions,
            final List<Failure> failures) {
        final Set<VersionTuple> reviewedSet = new LinkedHashSet<>(reviewedVersions.values());
        for (final VersionRange range : excludedRanges) {
            boolean matchedAny = false;
            for (final VersionTuple version : reviewedSet) {
                if (range.contains(version)) {
                    matchedAny = true;
                    break;
                }
            }
            if (!matchedAny) {
                failures.add(new Failure(
                        ruleId, range.raw(), null, "stale excludedVersions range matches no reviewed Cubism version"));
            } else if (!reviewedSet.contains(range.minInclusive()) || !reviewedSet.contains(range.maxInclusive())) {
                failures.add(new Failure(
                        ruleId,
                        range.raw(),
                        null,
                        "excludedVersions endpoints must exist in reviewed Cubism releases"));
            }
        }
    }

    private static boolean matchesAnyRange(final List<VersionRange> ranges, final VersionTuple version) {
        for (final VersionRange range : ranges) {
            if (range.contains(version)) {
                return true;
            }
        }
        return false;
    }

    private static String expectedInterfaceFor(final String entryKind) {
        if (ENTRY_KIND_LOCAL_SIMPLE_UNDO.equals(entryKind)) {
            return INTERFACE_FUNCTION_0;
        }
        if (ENTRY_KIND_LAMBDA_UNDO.equals(entryKind)) {
            return INTERFACE_FUNCTION_1;
        }
        return null;
    }

    private static Optional<String> optionalText(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.asText());
    }

    private record ParsedVariant(String rawSpec, VersionRange range, List<String> closureClasses) {}

    private record VersionRange(String raw, VersionTuple minInclusive, VersionTuple maxInclusive) {
        static VersionRange parse(final String spec) {
            final int dash = spec.indexOf('-');
            if (dash < 0) {
                final VersionTuple exact = VersionTuple.parse(spec);
                return new VersionRange(spec, exact, exact);
            }
            final VersionTuple min = VersionTuple.parse(spec.substring(0, dash));
            final VersionTuple max = VersionTuple.parse(spec.substring(dash + 1));
            if (min.compareTo(max) > 0) {
                throw new IllegalArgumentException("Inverted version range: " + spec);
            }
            return new VersionRange(spec, min, max);
        }

        boolean contains(final VersionTuple version) {
            return version.compareTo(minInclusive) >= 0 && version.compareTo(maxInclusive) <= 0;
        }

        boolean overlaps(final VersionRange other) {
            return this.minInclusive.compareTo(other.maxInclusive) <= 0
                    && other.minInclusive.compareTo(this.maxInclusive) <= 0;
        }
    }

    private record VersionTuple(int major, int minor, int patch) implements Comparable<VersionTuple> {
        static VersionTuple parse(final String raw) {
            if (raw == null || raw.isBlank()) {
                throw new IllegalArgumentException("Invalid version: " + raw);
            }
            final String[] parts = raw.strip().split("\\.");
            if (parts.length != 3) {
                throw new IllegalArgumentException("Invalid version: " + raw);
            }
            try {
                return new VersionTuple(
                        Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
            } catch (NumberFormatException invalid) {
                throw new IllegalArgumentException("Invalid version: " + raw, invalid);
            }
        }

        @Override
        public int compareTo(final VersionTuple other) {
            int cmp = Integer.compare(this.major, other.major);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(this.minor, other.minor);
            if (cmp != 0) {
                return cmp;
            }
            return Integer.compare(this.patch, other.patch);
        }
    }
}
