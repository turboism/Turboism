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
 * Decodes Cubism 5 and Animation exact domain undo entries whose selectors are declared in JSON
 * and verified per feature family via {@link VerifiedMemberResolver#authorizesFeature}.
 *
 * <p>Every family fails closed when its selectors are absent or unauthorized on the connected
 * Cubism version (for example, AutoYure or Rotate3D on Cubism 5.0.x). Never invokes
 * {@link Object#toString()} on untrusted host objects.</p>
 */
final class DomainUndoDecoder implements NativeHistoryDecoder {

    private static final String CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        registerCatalogRoute(
                registrar,
                EditorHistorySemanticSelectorContract.ADD_REMOVE_EXTENSION_REQUIRED_ALIASES,
                catalog.undoEntry("addRemoveExtension"),
                (entry, label, context, depth, registry) -> decodeAddRemoveExtension(
                        context.resolver(),
                        entry,
                        context.boundedLabel(label),
                        catalog.undoEntry("addRemoveExtension")));
        registerCatalogRoute(
                registrar,
                EditorHistorySemanticSelectorContract.BLEND_SHAPE_UNDO_REQUIRED_ALIASES,
                catalog.undoEntry("addMorphTarget"),
                (entry, label, context, depth, registry) -> decodeAddMorphTarget(
                        context.resolver(), entry, context.boundedLabel(label), catalog.undoEntry("addMorphTarget")));
        registerCatalogRoute(
                registrar,
                EditorHistorySemanticSelectorContract.BLEND_SHAPE_UNDO_REQUIRED_ALIASES,
                catalog.undoEntry("changeMorphTargetParam"),
                (entry, label, context, depth, registry) -> decodeChangeMorphTargetParam(
                        context.resolver(),
                        entry,
                        context.boundedLabel(label),
                        catalog.undoEntry("changeMorphTargetParam")));
        registerCatalogRoute(
                registrar,
                EditorHistorySemanticSelectorContract.AUTO_YURE_UNDOABLE_REQUIRED_ALIASES,
                catalog.undoEntry("autoYureUndoable"),
                (entry, label, context, depth, registry) -> decodeAutoYureUndoable(
                        context.resolver(), entry, context.boundedLabel(label), catalog.undoEntry("autoYureUndoable")));
        registerCatalogRoute(
                registrar,
                EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES,
                catalog.undoEntry("addRemoveTrack"),
                (entry, label, context, depth, registry) -> decodeAddRemoveTrack(
                        context.resolver(), entry, context.boundedLabel(label), catalog.undoEntry("addRemoveTrack")));
        registerCatalogRoute(
                registrar,
                EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES,
                catalog.undoEntry("formAnimationUndo"),
                (entry, label, context, depth, registry) -> decodeFormAnimationUndo(
                        context.resolver(),
                        entry,
                        context.boundedLabel(label),
                        catalog.undoEntry("formAnimationUndo")));
        registerCatalogRoute(
                registrar,
                EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES,
                catalog.undoEntry("formAnimationUndoAll"),
                (entry, label, context, depth, registry) -> decodedObjectSet(
                        context.boundedLabel(label),
                        new HistoryTarget("ANIMATION_ATTRIBUTE", Optional.of("form-animation"), Optional.empty()),
                        "attribute"));
    }

    private static void registerCatalogRoute(
            final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar,
            final java.util.Set<String> requiredAliases,
            final Map<String, String> aliasMap,
            final NativeHistoryDecoder handler) {
        final String classAlias = aliasMap.get("classAlias");
        if (classAlias != null && !requiredAliases.isEmpty()) {
            registrar.register(classAlias, requiredAliases, handler);
        }
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        return matchesEntry(
                        resolver,
                        entry,
                        EditorHistorySemanticSelectorContract.ADD_REMOVE_EXTENSION_REQUIRED_ALIASES,
                        catalog.undoEntry("addRemoveExtension"))
                || matchesEntry(
                        resolver,
                        entry,
                        EditorHistorySemanticSelectorContract.BLEND_SHAPE_UNDO_REQUIRED_ALIASES,
                        catalog.undoEntry("addMorphTarget"))
                || matchesEntry(
                        resolver,
                        entry,
                        EditorHistorySemanticSelectorContract.BLEND_SHAPE_UNDO_REQUIRED_ALIASES,
                        catalog.undoEntry("changeMorphTargetParam"))
                || matchesEntry(
                        resolver,
                        entry,
                        EditorHistorySemanticSelectorContract.AUTO_YURE_UNDOABLE_REQUIRED_ALIASES,
                        catalog.undoEntry("autoYureUndoable"))
                || matchesEntry(
                        resolver,
                        entry,
                        EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES,
                        catalog.undoEntry("addRemoveTrack"))
                || matchesEntry(
                        resolver,
                        entry,
                        EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES,
                        catalog.undoEntry("formAnimationUndo"))
                || matchesEntry(
                        resolver,
                        entry,
                        EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES,
                        catalog.undoEntry("formAnimationUndoAll"));
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        final String boundedLabel = context.boundedLabel(label);

        final Map<String, String> addRemoveExt = catalog.undoEntry("addRemoveExtension");
        if (matchesEntry(
                resolver,
                entry,
                EditorHistorySemanticSelectorContract.ADD_REMOVE_EXTENSION_REQUIRED_ALIASES,
                addRemoveExt)) {
            return decodeAddRemoveExtension(resolver, entry, boundedLabel, addRemoveExt);
        }

        final Map<String, String> addMorph = catalog.undoEntry("addMorphTarget");
        if (matchesEntry(
                resolver, entry, EditorHistorySemanticSelectorContract.BLEND_SHAPE_UNDO_REQUIRED_ALIASES, addMorph)) {
            return decodeAddMorphTarget(resolver, entry, boundedLabel, addMorph);
        }

        final Map<String, String> changeMorphParam = catalog.undoEntry("changeMorphTargetParam");
        if (matchesEntry(
                resolver,
                entry,
                EditorHistorySemanticSelectorContract.BLEND_SHAPE_UNDO_REQUIRED_ALIASES,
                changeMorphParam)) {
            return decodeChangeMorphTargetParam(resolver, entry, boundedLabel, changeMorphParam);
        }

        final Map<String, String> autoYure = catalog.undoEntry("autoYureUndoable");
        if (matchesEntry(
                resolver, entry, EditorHistorySemanticSelectorContract.AUTO_YURE_UNDOABLE_REQUIRED_ALIASES, autoYure)) {
            return decodeAutoYureUndoable(resolver, entry, boundedLabel, autoYure);
        }

        final Map<String, String> addRemoveTrack = catalog.undoEntry("addRemoveTrack");
        if (matchesEntry(
                resolver,
                entry,
                EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES,
                addRemoveTrack)) {
            return decodeAddRemoveTrack(resolver, entry, boundedLabel, addRemoveTrack);
        }

        final Map<String, String> formAnim = catalog.undoEntry("formAnimationUndo");
        if (matchesEntry(
                resolver, entry, EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES, formAnim)) {
            return decodeFormAnimationUndo(resolver, entry, boundedLabel, formAnim);
        }

        final Map<String, String> formAnimAll = catalog.undoEntry("formAnimationUndoAll");
        if (matchesEntry(
                resolver, entry, EditorHistorySemanticSelectorContract.ANIMATION_UNDO_REQUIRED_ALIASES, formAnimAll)) {
            return decodedObjectSet(
                    boundedLabel,
                    new HistoryTarget("ANIMATION_ATTRIBUTE", Optional.of("form-animation"), Optional.empty()),
                    "attribute");
        }

        return NativeHistoryDecodeResult.unsupported("history.detail.class-unsupported");
    }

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

    private static NativeHistoryDecodeResult decodeAddRemoveExtension(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Map<String, String> aliases) {
        final Object item = resolver.readField(aliases.get("itemAlias"), entry);
        final Optional<HistoryTarget> itemTarget = ModelTargetProjection.resolveDomain(resolver, item);
        if (itemTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported("history.semantic-operation-unmapped");
        }
        final HistoryTarget projected = itemTarget.orElseThrow();
        final Object source = resolver.readField(aliases.get("sourceAlias"), entry);
        final String ownerId = controllableId(resolver, source);
        final HistoryTarget effectiveTarget = ownerId.isEmpty()
                ? projected
                : new HistoryTarget(projected.type(), Optional.of(ownerId), projected.displayName());
        final Optional<String> property = NativeHistoryDomainCatalog.instance().defaultPropertyFor(projected.type());
        if (property.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported("history.semantic-operation-unmapped");
        }
        return decodedObjectSet(label, effectiveTarget, property.orElseThrow());
    }

    private static NativeHistoryDecodeResult decodeAddMorphTarget(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Map<String, String> aliases) {
        final Object obj = resolver.readField(aliases.get("objAlias"), entry);
        final String id = controllableId(resolver, obj);
        final String subjectId = id.isEmpty() ? "blend-shape" : id;
        return decodedObjectSet(
                label, new HistoryTarget("BLEND_SHAPE_BINDING", Optional.of(subjectId), Optional.empty()), "binding");
    }

    private static NativeHistoryDecodeResult decodeChangeMorphTargetParam(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Map<String, String> aliases) {
        final Object morphTarget = resolver.readField(aliases.get("morphTargetAlias"), entry);
        final Object owner = morphTarget == null ? null : resolver.invoke(aliases.get("ownerAlias"), morphTarget);
        final String id = controllableId(resolver, owner);
        final String subjectId = id.isEmpty() ? "blend-shape" : id;
        return decodedObjectSet(
                label, new HistoryTarget("BLEND_SHAPE_BINDING", Optional.of(subjectId), Optional.empty()), "binding");
    }

    private static NativeHistoryDecodeResult decodeAutoYureUndoable(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Map<String, String> aliases) {
        final Object rawExtensions = resolver.readField(aliases.get("targetExtensionsAlias"), entry);
        String subjectId = "auto-yure";
        if (rawExtensions instanceof List<?> list) {
            for (final Object ext : list) {
                if (ext != null && resolver.isExactInstance(aliases.get("extensionClassAlias"), ext)) {
                    final Object owner = resolver.invoke(aliases.get("ownerAlias"), ext);
                    final String ownerId = controllableId(resolver, owner);
                    if (!ownerId.isEmpty()) {
                        subjectId = ownerId;
                        break;
                    }
                }
            }
        }
        return decodedObjectSet(
                label, new HistoryTarget("AUTO_YURE", Optional.of(subjectId), Optional.empty()), "binding");
    }

    private static NativeHistoryDecodeResult decodeAddRemoveTrack(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Map<String, String> aliases) {
        final Object child = resolver.readField(aliases.get("childAlias"), entry);
        final Optional<HistoryTarget> projected = ModelTargetProjection.resolveDomain(resolver, child);
        final HistoryTarget target = projected.orElseGet(
                () -> new HistoryTarget("ANIMATION_TRACK", Optional.of("animation-track"), Optional.empty()));
        return decodedObjectSet(label, target, "track");
    }

    private static NativeHistoryDecodeResult decodeFormAnimationUndo(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Map<String, String> aliases) {
        final Object selected = resolver.readField(aliases.get("selectedObjectsAlias"), entry);
        String subjectId = "form-animation";
        if (selected instanceof List<?> list) {
            for (final Object obj : list) {
                final String id = controllableId(resolver, obj);
                if (!id.isEmpty()) {
                    subjectId = id;
                    break;
                }
            }
        }
        return decodedObjectSet(
                label, new HistoryTarget("ANIMATION_ATTRIBUTE", Optional.of(subjectId), Optional.empty()), "attribute");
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

    private static String controllableId(final VerifiedMemberResolver resolver, final Object source) {
        if (source == null || !resolver.hasAlias(CONTROLLABLE_ID) || !resolver.hasAlias(ID_VALUE)) {
            return "";
        }
        final Object rawId = resolver.invoke(CONTROLLABLE_ID, source);
        if (rawId == null) {
            return "";
        }
        return ModelTargetProjection.semanticString(resolver.invoke(ID_VALUE, rawId));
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
