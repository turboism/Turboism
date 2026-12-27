package dev.turboism.adapter.cubism.editor.history.decoder;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable JSON-driven catalog for passive, read-only classification of closure-based undo
 * entries ({@code LambdaUndo} and {@code UUUndo$LocalSimpleUndoImpl}).
 *
 * <p>Loaded once from {@code /dev/turboism/adapter/cubism/editor-history-closure-rules.json}.
 * Never invokes any closure callback; inspects only runtime class names, admitted host version
 * ranges, and at most one whitelisted declared capture field per matched closure instance.</p>
 */
final class NativeHistoryClosureRuleCatalog {

    static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/editor-history-closure-rules.json";
    private static final NativeHistoryClosureRuleCatalog INSTANCE = load(RESOURCE_PATH);

    private final boolean loaded;
    private final List<ClosureRule> rules;
    private final EnumMap<EntryKind, Map<String, List<IndexedVariant>>> ruleIndex;
    private volatile CachedHostVersion cachedHostVersion;

    NativeHistoryClosureRuleCatalog(final boolean loaded, final List<ClosureRule> rules) {
        this.loaded = loaded;
        this.rules = List.copyOf(rules);
        this.ruleIndex = buildRuleIndex(this.rules);
    }

    private static EnumMap<EntryKind, Map<String, List<IndexedVariant>>> buildRuleIndex(final List<ClosureRule> rules) {
        final EnumMap<EntryKind, Map<String, List<IndexedVariant>>> mutableByKind = new EnumMap<>(EntryKind.class);
        for (final ClosureRule rule : rules) {
            if (rule.entryKind() == null) {
                continue;
            }
            final Map<String, List<IndexedVariant>> byClass =
                    mutableByKind.computeIfAbsent(rule.entryKind(), ignored -> new HashMap<>());
            for (final VersionVariant variant : rule.variants()) {
                final IndexedVariant indexed = new IndexedVariant(variant.versions(), rule);
                for (final String closureClass : variant.closureClasses()) {
                    byClass.computeIfAbsent(closureClass, ignored -> new ArrayList<>())
                            .add(indexed);
                }
            }
        }
        final EnumMap<EntryKind, Map<String, List<IndexedVariant>>> frozen = new EnumMap<>(EntryKind.class);
        for (final Map.Entry<EntryKind, Map<String, List<IndexedVariant>>> kindEntry : mutableByKind.entrySet()) {
            final Map<String, List<IndexedVariant>> frozenByClass =
                    new HashMap<>(kindEntry.getValue().size());
            for (final Map.Entry<String, List<IndexedVariant>> classEntry :
                    kindEntry.getValue().entrySet()) {
                frozenByClass.put(classEntry.getKey(), List.copyOf(classEntry.getValue()));
            }
            frozen.put(kindEntry.getKey(), Map.copyOf(frozenByClass));
        }
        return frozen;
    }

    static NativeHistoryClosureRuleCatalog instance() {
        return INSTANCE;
    }

    static NativeHistoryClosureRuleCatalog parse(final InputStream stream) throws IOException {
        final JsonNode root = RuntimeJson.strict().readTree(stream);
        final List<ClosureRule> rules = new ArrayList<>();
        for (final JsonNode node : root.path("rules")) {
            final List<VersionVariant> variants = new ArrayList<>();
            for (final JsonNode variantNode : node.path("variants")) {
                final VersionRange range = VersionRange.parse(text(variantNode, "versions"));
                final List<String> classes = new ArrayList<>();
                for (final JsonNode classNode : variantNode.path("closureClasses")) {
                    if (classNode.isTextual() && !classNode.asText().isBlank()) {
                        classes.add(classNode.asText());
                    }
                }
                if (classes.isEmpty()) {
                    throw new IllegalArgumentException("Closure rule variant has empty closureClasses");
                }
                variants.add(new VersionVariant(range, Set.copyOf(classes)));
            }
            if (variants.isEmpty()) {
                throw new IllegalArgumentException("Closure rule has empty variants");
            }
            rules.add(new ClosureRule(
                    text(node, "id"),
                    EntryKind.valueOf(text(node, "entryKind")),
                    text(node, "targetType"),
                    text(node, "fallbackId"),
                    text(node, "property"),
                    CubismOperation.valueOf(text(node, "operation")),
                    optionalText(node, "captureField"),
                    List.copyOf(variants)));
        }
        return new NativeHistoryClosureRuleCatalog(true, rules);
    }

    boolean isLoaded() {
        return loaded;
    }

    List<ClosureRule> rules() {
        return rules;
    }

    /**
     * Passively classifies one closure-based undo entry from its read-only closure object(s).
     *
     * <p>Matches strictly by {@link EntryKind}, admitted Cubism host version range, and exact
     * closure class name. When the matched rule declares a single-hop {@code captureField}, reads
     * only that declared field (depth 1) and projects it through {@link ModelTargetProjection};
     * otherwise falls back to the rule's declared {@code targetType} and {@code fallbackId}.</p>
     */
    Optional<ClosureClassification> classify(
            final EntryKind entryKind,
            final VerifiedMemberResolver resolver,
            final Object primaryClosure,
            final Object secondaryClosure) {
        if (!loaded || entryKind == null || resolver == null) {
            return Optional.empty();
        }
        final Optional<VersionTuple> hostVersion = parseHostVersion(resolver.admittedCubismVersion());
        if (hostVersion.isEmpty()) {
            return Optional.empty();
        }
        final VersionTuple version = hostVersion.orElseThrow();
        final Optional<ClosureClassification> primary = classifyCandidate(entryKind, resolver, version, primaryClosure);
        if (primary.isPresent()) {
            return primary;
        }
        return classifyCandidate(entryKind, resolver, version, secondaryClosure);
    }

    private Optional<ClosureClassification> classifyCandidate(
            final EntryKind entryKind,
            final VerifiedMemberResolver resolver,
            final VersionTuple hostVersion,
            final Object candidate) {
        if (candidate == null) {
            return Optional.empty();
        }
        final Optional<ClosureRule> matched =
                matchRule(entryKind, hostVersion, candidate.getClass().getName());
        if (matched.isEmpty()) {
            return Optional.empty();
        }
        final ClosureRule rule = matched.orElseThrow();
        final HistoryTarget target = resolveCapturedOrFallbackTarget(resolver, candidate, rule);
        return Optional.of(new ClosureClassification(rule.id(), target, rule.property()));
    }

    private Optional<VersionTuple> parseHostVersion(final String rawVersion) {
        if (rawVersion == null) {
            return Optional.empty();
        }
        final CachedHostVersion cached = this.cachedHostVersion;
        if (cached != null && rawVersion.equals(cached.rawVersion())) {
            return cached.parsed();
        }
        final Optional<VersionTuple> parsed = VersionTuple.tryParse(rawVersion);
        this.cachedHostVersion = new CachedHostVersion(rawVersion, parsed);
        return parsed;
    }

    Optional<ClosureRule> matchRule(
            final EntryKind entryKind, final VersionTuple hostVersion, final String closureClassName) {
        if (entryKind == null || hostVersion == null || closureClassName == null) {
            return Optional.empty();
        }
        final Map<String, List<IndexedVariant>> byClass = ruleIndex.get(entryKind);
        if (byClass == null) {
            return Optional.empty();
        }
        final List<IndexedVariant> candidates = byClass.get(closureClassName);
        if (candidates == null) {
            return Optional.empty();
        }
        for (final IndexedVariant candidate : candidates) {
            if (candidate.versions().contains(hostVersion)) {
                return Optional.of(candidate.rule());
            }
        }
        return Optional.empty();
    }

    private static HistoryTarget resolveCapturedOrFallbackTarget(
            final VerifiedMemberResolver resolver, final Object closure, final ClosureRule rule) {
        if (rule.captureField().isPresent()) {
            final Object captured =
                    readSingleDeclaredField(closure, rule.captureField().orElseThrow());
            if (captured != null) {
                try {
                    Optional<HistoryTarget> projected = ModelTargetProjection.resolveDomain(resolver, captured);
                    if (projected.isEmpty()) {
                        projected = ModelTargetProjection.resolve(resolver, captured);
                    }
                    if (projected.isPresent()
                            && rule.targetType().equals(projected.orElseThrow().type())) {
                        return projected.orElseThrow();
                    }
                } catch (RuntimeException unavailable) {
                    // Fail closed to rule fallback target below.
                }
            }
        }
        return new HistoryTarget(rule.targetType(), Optional.of(rule.fallbackId()), Optional.empty());
    }

    private static Object readSingleDeclaredField(final Object closure, final String fieldName) {
        try {
            final Field field = ReflectAccess.optionalDeclaredField(closure.getClass(), fieldName);
            return field == null ? null : field.get(closure);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }

    private static NativeHistoryClosureRuleCatalog load(final String resourcePath) {
        try (InputStream stream = NativeHistoryClosureRuleCatalog.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return empty();
            }
            return parse(stream);
        } catch (IOException | RuntimeException ignored) {
            return empty();
        }
    }

    private static NativeHistoryClosureRuleCatalog empty() {
        return new NativeHistoryClosureRuleCatalog(false, List.of());
    }

    private static String text(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing required text field: " + field);
        }
        return value.asText();
    }

    private static Optional<String> optionalText(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.asText());
    }

    enum EntryKind {
        LAMBDA_UNDO,
        LOCAL_SIMPLE_UNDO
    }

    record ClosureClassification(String ruleId, HistoryTarget target, String property) {}

    record ClosureRule(
            String id,
            EntryKind entryKind,
            String targetType,
            String fallbackId,
            String property,
            CubismOperation operation,
            Optional<String> captureField,
            List<VersionVariant> variants) {}

    record VersionVariant(VersionRange versions, Set<String> closureClasses) {}

    record VersionRange(VersionTuple minInclusive, VersionTuple maxInclusive) {
        static VersionRange parse(final String spec) {
            final int dash = spec.indexOf('-');
            if (dash < 0) {
                final VersionTuple exact = VersionTuple.parse(spec);
                return new VersionRange(exact, exact);
            }
            final VersionTuple min = VersionTuple.parse(spec.substring(0, dash));
            final VersionTuple max = VersionTuple.parse(spec.substring(dash + 1));
            if (min.compareTo(max) > 0) {
                throw new IllegalArgumentException("Inverted version range: " + spec);
            }
            return new VersionRange(min, max);
        }

        boolean contains(final VersionTuple version) {
            return version.compareTo(minInclusive) >= 0 && version.compareTo(maxInclusive) <= 0;
        }
    }

    record VersionTuple(int major, int minor, int patch) implements Comparable<VersionTuple> {
        static VersionTuple parse(final String raw) {
            return tryParse(raw).orElseThrow(() -> new IllegalArgumentException("Invalid version: " + raw));
        }

        static Optional<VersionTuple> tryParse(final String raw) {
            if (raw == null) {
                return Optional.empty();
            }
            final String stripped = raw.strip();
            if (stripped.isEmpty()) {
                return Optional.empty();
            }
            final int dot1 = stripped.indexOf('.');
            if (dot1 <= 0) {
                return Optional.empty();
            }
            final int dot2 = stripped.indexOf('.', dot1 + 1);
            if (dot2 <= dot1 + 1 || dot2 >= stripped.length() - 1) {
                return Optional.empty();
            }
            if (stripped.indexOf('.', dot2 + 1) >= 0) {
                return Optional.empty();
            }
            try {
                return Optional.of(new VersionTuple(
                        Integer.parseInt(stripped, 0, dot1, 10),
                        Integer.parseInt(stripped, dot1 + 1, dot2, 10),
                        Integer.parseInt(stripped, dot2 + 1, stripped.length(), 10)));
            } catch (NumberFormatException ignored) {
                return Optional.empty();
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

    private record IndexedVariant(VersionRange versions, ClosureRule rule) {}

    private record CachedHostVersion(String rawVersion, Optional<VersionTuple> parsed) {}
}
