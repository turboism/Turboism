package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
            final String label, final Object target, final NativeHistoryDecodeContext context) {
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
                    "scene"));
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
                    "track"));
        }

        final Optional<HistoryTarget> domainTarget = ModelTargetProjection.resolveDomain(resolver, target);
        if (domainTarget.isEmpty()) {
            return Optional.empty();
        }
        final HistoryTarget projected = domainTarget.orElseThrow();
        final Optional<String> property = catalog.defaultPropertyFor(projected.type());
        if (property.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(decodedObjectSet(boundedLabel, projected, property.orElseThrow()));
    }

    private static NativeHistoryDecodeResult decodedObjectSet(
            final String label, final HistoryTarget target, final String property) {
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label,
                HistoryOrigin.hostUnattributed(),
                target,
                property,
                Optional.empty(),
                Optional.empty(),
                editContext));
    }

    private static boolean matchesEntry(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final java.util.Set<String> requiredAliases,
            final Map<String, String> aliasMap) {
        final String classAlias = aliasMap.get("classAlias");
        return classAlias != null
                && !requiredAliases.isEmpty()
                && NativeHistoryDecoderRegistry.authorized(resolver, requiredAliases)
                && resolver.isExactInstance(classAlias, entry);
    }
}
