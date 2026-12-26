package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.lang.reflect.Array;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Projects {@code SimpleUndo} payloads targeting verified Cubism 5 and Animation domain objects
 * or basic-data wrappers whose selectors are declared in JSON and verified per feature family via
 * {@link VerifiedMemberResolver#authorizesFeature}.
 *
 * <p>Every family fails closed when its selectors are absent or unauthorized on the connected
 * Cubism version (for example, AutoYure or Rotate3D on Cubism 5.0.x). Never invokes
 * {@link Object#toString()} on untrusted host objects.</p>
 */
final class DomainUndoDecoder {

    private DomainUndoDecoder() {}

    /**
     * Attempts to decode a {@code SimpleUndo} payload whose target is a verified Cubism 5 or
     * Animation domain object or basic-data wrapper.
     */
    static Optional<NativeHistoryDecodeResult> tryDecodeSimpleDomain(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        if (target == null) {
            return Optional.empty();
        }
        final VerifiedMemberResolver resolver = context.resolver();
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        final String boundedLabel = context.boundedLabel(label);

        final Map<String, String> sceneBasic = catalog.undoEntry("sceneBasicData");
        if (matchesEntry(
                resolver, target, EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES, sceneBasic)) {
            final Object sceneSource = resolver.readField(sceneBasic.get("originalAlias"), target);
            final Optional<HistoryTarget> projected = ModelTargetProjection.resolveDomain(resolver, sceneSource);
            return Optional.of(decodedObjectSet(
                    boundedLabel,
                    projected.orElseGet(() ->
                            new HistoryTarget("ANIMATION_SCENE", Optional.of("animation-scene"), Optional.empty())),
                    "scene",
                    Optional.empty(),
                    Optional.empty()));
        }

        final Map<String, String> trackBasic = catalog.undoEntry("trackBasicData");
        if (matchesEntry(
                resolver, target, EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES, trackBasic)) {
            final Object trackSource = resolver.readField(trackBasic.get("originalAlias"), target);
            final Optional<HistoryTarget> projected = ModelTargetProjection.resolveDomain(resolver, trackSource);
            return Optional.of(decodedObjectSet(
                    boundedLabel,
                    projected.orElseGet(() ->
                            new HistoryTarget("ANIMATION_TRACK", Optional.of("animation-track"), Optional.empty())),
                    "track",
                    Optional.empty(),
                    Optional.empty()));
        }

        final Optional<NativeHistoryDomainCatalog.TargetRule> matchedRule = matchDomainRule(resolver, catalog, target);
        if (matchedRule.isEmpty()) {
            return Optional.empty();
        }
        final Optional<HistoryTarget> domainTarget = ModelTargetProjection.resolveDomain(resolver, target);
        if (domainTarget.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryDomainCatalog.TargetRule rule = matchedRule.orElseThrow();
        final HistoryTarget projected = domainTarget.orElseThrow();
        final Object afterSnapshot = redo != null ? redo : (context.mayReadLiveTarget(entry) ? target : null);
        final Optional<String> beforeSummary = summarizeSnapshot(resolver, undo, rule);
        final Optional<String> afterSummary = summarizeSnapshot(resolver, afterSnapshot, rule);
        return Optional.of(
                decodedObjectSet(boundedLabel, projected, rule.defaultProperty(), beforeSummary, afterSummary));
    }

    private static Optional<NativeHistoryDomainCatalog.TargetRule> matchDomainRule(
            final VerifiedMemberResolver resolver, final NativeHistoryDomainCatalog catalog, final Object target) {
        for (final NativeHistoryDomainCatalog.TargetRule rule : catalog.targets()) {
            final Set<String> required = NativeHistoryDomainCatalog.requiredAliasesForFeatureGroup(rule.featureGroup());
            if (required.isEmpty() || !NativeHistoryDecoderRegistry.authorized(resolver, required)) {
                continue;
            }
            if (resolver.isExactInstance(rule.classAlias(), target)) {
                return Optional.of(rule);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> summarizeSnapshot(
            final VerifiedMemberResolver resolver,
            final Object snapshot,
            final NativeHistoryDomainCatalog.TargetRule rule) {
        if (snapshot == null
                || rule.summaryFields().isEmpty()
                || !resolver.isExactInstance(rule.classAlias(), snapshot)) {
            return Optional.empty();
        }
        final StringBuilder out = new StringBuilder();
        int visited = 0;
        for (final NativeHistoryDomainCatalog.SummaryField field : rule.summaryFields()) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            visited++;
            if (!resolver.hasAlias(field.alias())) {
                continue;
            }
            final Object raw;
            try {
                raw = resolver.invoke(field.alias(), snapshot);
            } catch (RuntimeException unavailable) {
                continue;
            }
            final String formatted = formatSafeValue(raw);
            if (formatted == null) {
                continue;
            }
            final String part = field.label() + "=" + formatted;
            if (!out.isEmpty()) {
                if (out.length() + 2 + part.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                    break;
                }
                out.append(", ");
            } else if (part.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                out.append(part, 0, NativeHistoryDecodeContext.MAX_STRING_LENGTH);
                break;
            }
            out.append(part);
        }
        return out.isEmpty() ? Optional.empty() : Optional.of(out.toString());
    }

    private static String formatSafeValue(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof String text) {
            final String trimmed = text.trim();
            return trimmed.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH
                    ? trimmed
                    : trimmed.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH);
        }
        if (raw instanceof Boolean bool) {
            return Boolean.toString(bool);
        }
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return Long.toString(((Number) raw).longValue());
        }
        if (raw instanceof Float number) {
            return Float.isFinite(number) ? Float.toString(number) : null;
        }
        if (raw instanceof Double number) {
            return Double.isFinite(number) ? Double.toString(number) : null;
        }
        if (raw instanceof Collection<?> collection) {
            return "size=" + collection.size();
        }
        if (raw instanceof Map<?, ?> map) {
            return "size=" + map.size();
        }
        if (raw.getClass().isArray()) {
            return "len=" + Array.getLength(raw);
        }
        return null;
    }

    private static NativeHistoryDecodeResult decodedObjectSet(
            final String label,
            final HistoryTarget target,
            final String property,
            final Optional<String> before,
            final Optional<String> after) {
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label, HistoryOrigin.hostUnattributed(), target, property, before, after, editContext));
    }

    private static boolean matchesEntry(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final Set<String> requiredAliases,
            final Map<String, String> aliasMap) {
        final String classAlias = aliasMap.get("classAlias");
        return classAlias != null
                && !requiredAliases.isEmpty()
                && NativeHistoryDecoderRegistry.authorized(resolver, requiredAliases)
                && resolver.isExactInstance(classAlias, entry);
    }
}
