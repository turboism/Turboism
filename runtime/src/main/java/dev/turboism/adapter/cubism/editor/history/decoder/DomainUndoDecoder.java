package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Projects {@code SimpleUndo} payloads targeting verified Cubism 5 and Animation domain objects
 * whose selectors are declared in JSON and verified per feature family via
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
     * Animation domain object.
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
            if (rule.matches(resolver, target)) {
                return Optional.of(rule);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> summarizeSnapshot(
            final VerifiedMemberResolver resolver,
            final Object snapshot,
            final NativeHistoryDomainCatalog.TargetRule rule) {
        if (snapshot == null || rule.summaryFields().isEmpty() || !rule.matches(resolver, snapshot)) {
            return Optional.empty();
        }
        final List<String> parts = new ArrayList<>();
        String encodedSummary = null;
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
            final String part;
            try {
                part = HistoryVocabulary.encodeValueToken(field.valueToken(), formatted);
            } catch (IllegalArgumentException undeclared) {
                continue;
            }
            parts.add(part);
            final String candidate = HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
            if (candidate.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                encodedSummary = candidate;
                continue;
            }
            parts.remove(parts.size() - 1);
            if (parts.isEmpty() && raw instanceof String) {
                final String fitted = fitFirstStringField(field.valueToken(), formatted);
                if (fitted != null) {
                    encodedSummary = fitted;
                }
            }
            break;
        }
        return Optional.ofNullable(encodedSummary);
    }

    private static String fitFirstStringField(final String valueToken, final String text) {
        int limit = text.length();
        while (limit > 0) {
            final int overflow = HistoryVocabulary.encodeValueToken(
                                    "SUMMARY_LIST",
                                    List.of(HistoryVocabulary.encodeValueToken(valueToken, text.substring(0, limit))))
                            .length()
                    - NativeHistoryDecodeContext.MAX_STRING_LENGTH;
            if (overflow <= 0) {
                return HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(HistoryVocabulary.encodeValueToken(valueToken, text.substring(0, limit))));
            }
            limit -= Math.max(1, (overflow + 1) / 2);
            if (limit > 0 && Character.isHighSurrogate(text.charAt(limit - 1))) {
                limit--;
            }
        }
        return null;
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
            return HistoryVocabulary.encodeBoolean(bool);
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
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(collection.size()));
        }
        if (raw instanceof Map<?, ?> map) {
            return HistoryVocabulary.encodeValueToken("ENTRY_COUNT", Integer.toString(map.size()));
        }
        if (raw.getClass().isArray()) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(Array.getLength(raw)));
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
}
