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
import java.util.List;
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

    NativeHistoryClosureRuleCatalog(final boolean loaded, final List<ClosureRule> rules) {
        this.loaded = loaded;
        this.rules = List.copyOf(rules);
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
        final Optional<VersionTuple> hostVersion = VersionTuple.tryParse(resolver.admittedCubismVersion());
        if (hostVersion.isEmpty()) {
            return Optional.empty();
        }
        final Object[] candidates = {primaryClosure, secondaryClosure};
        for (final Object candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            final String className = candidate.getClass().getName();
            final Optional<ClosureRule> matched = matchRule(entryKind, hostVersion.orElseThrow(), className);
            if (matched.isPresent()) {
                final ClosureRule rule = matched.orElseThrow();
                final HistoryTarget target = resolveCapturedOrFallbackTarget(resolver, candidate, rule);
                return Optional.of(new ClosureClassification(rule.id(), target, rule.property()));
            }
        }
        return Optional.empty();
    }

    Optional<ClosureRule> matchRule(
            final EntryKind entryKind, final VersionTuple hostVersion, final String closureClassName) {
        for (final ClosureRule rule : rules) {
            if (rule.entryKind() != entryKind) {
                continue;
            }
            for (final VersionVariant variant : rule.variants()) {
                if (variant.versions().contains(hostVersion)
                        && variant.closureClasses().contains(closureClassName)) {
                    return Optional.of(rule);
                }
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
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            final String[] parts = raw.strip().split("\\.");
            if (parts.length != 3) {
                return Optional.empty();
            }
            try {
                return Optional.of(new VersionTuple(
                        Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])));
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
}
