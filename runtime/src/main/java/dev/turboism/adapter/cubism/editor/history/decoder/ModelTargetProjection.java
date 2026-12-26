package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.Optional;
import java.util.Set;

/** Projects verified Cubism model source objects into bounded {@link HistoryTarget} values. */
public final class ModelTargetProjection {

    private static final String ART_MESH_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String ART_PATH_CLASS = "cubism.editor-model.art-path-source.class";
    private static final String ART_PATH_BRUSH_CLASS = "cubism.editor-model.art-path-brush.class";
    private static final String ALIAS_CLASS = "cubism.editor-model.alias-source.class";
    private static final String WARP_CLASS = "cubism.editor-model.warp-source.class";
    private static final String ROTATION_CLASS = "cubism.editor-model.rotation-source.class";
    private static final String PART_CLASS = "cubism.editor-model.part-source.class";
    private static final String GLUE_CLASS = "cubism.editor-model.glue-source.class";
    private static final String SCENE_CLASS = "cubism.editor-model.scene-source.class";
    private static final String TRACK_CLASS = "cubism.editor-model.track-source.class";
    private static final String CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String CONTROLLABLE_NAME = "cubism.editor-model.parameter-controllable-source.local-name";
    private static final String PART_ID = "cubism.editor-model.part-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String PART_ID_VALUE = "cubism.editor-model.part-id.value";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String BRUSH_ID = "cubism.editor-model.art-path-brush.id";
    private static final String BRUSH_GUID = "cubism.editor-model.art-path-brush.guid";
    private static final String BRUSH_NAME = "cubism.editor-model.art-path-brush.name";
    private static final String SCENE_GUID = "cubism.editor-model.scene-source.guid";
    private static final String SCENE_NAME = "cubism.editor-model.scene-source.scene-name";
    private static final String TRACK_GUID = "cubism.editor-model.track-source.guid";
    private static final String TRACK_NAME = "cubism.editor-model.track-source.name";

    static final String TYPE_ART_MESH = "ART_MESH";
    static final String TYPE_ART_PATH = "ART_PATH";
    static final String TYPE_ART_PATH_BRUSH = "ART_PATH_BRUSH";
    static final String TYPE_ALIAS = "ALIAS";
    static final String TYPE_WARP_DEFORMER = "WARP_DEFORMER";
    static final String TYPE_ROTATION_DEFORMER = "ROTATION_DEFORMER";
    static final String TYPE_PART = "PART";
    static final String TYPE_GLUE = "GLUE";
    static final String TYPE_SCENE = "SCENE";
    static final String TYPE_TRACK = "TRACK";

    private ModelTargetProjection() {}

    /** Resolves an exact model or animation source instance into a typed history target. */
    public static Optional<HistoryTarget> resolve(final VerifiedMemberResolver resolver, final Object source) {
        return resolveWithDefaultProperty(resolver, source).map(ProjectedTarget::target);
    }

    /**
     * Resolves an exact model, animation, or domain source instance together with its declared
     * domain {@code defaultProperty} when matched via {@link NativeHistoryDomainCatalog}.
     */
    static Optional<ProjectedTarget> resolveWithDefaultProperty(
            final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        if (isExactInstanceIfPresent(resolver, PART_CLASS, source)) {
            return buildTarget(resolver, source, TYPE_PART, PART_ID, PART_ID_VALUE, CONTROLLABLE_NAME)
                    .map(target -> new ProjectedTarget(target, Optional.empty()));
        }
        final String targetType = exactNonPartType(resolver, source);
        if (targetType != null) {
            return buildTarget(resolver, source, targetType, CONTROLLABLE_ID, ID_VALUE, CONTROLLABLE_NAME)
                    .map(target -> new ProjectedTarget(target, Optional.empty()));
        }
        if (isExactInstanceIfPresent(resolver, ART_PATH_BRUSH_CLASS, source)) {
            return resolveArtPathBrush(resolver, source).map(target -> new ProjectedTarget(target, Optional.empty()));
        }
        if (isExactInstanceIfPresent(resolver, SCENE_CLASS, source)) {
            return resolveScene(resolver, source).map(target -> new ProjectedTarget(target, Optional.empty()));
        }
        if (isInstanceIfPresent(resolver, TRACK_CLASS, source)) {
            return resolveTrack(resolver, source).map(target -> new ProjectedTarget(target, Optional.empty()));
        }
        return resolveDomainWithDefaultProperty(resolver, source);
    }

    /** Resolves an ArtPath brush source into an {@code ART_PATH_BRUSH} target. */
    static Optional<HistoryTarget> resolveArtPathBrush(final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        final Object rawId = resolver.invoke(BRUSH_ID, source);
        String id = rawId == null ? "" : semanticString(resolver.invoke(ID_VALUE, rawId));
        if (id.isEmpty()) {
            final Object rawGuid = resolver.invoke(BRUSH_GUID, source);
            id = rawGuid == null ? "" : semanticString(resolver.invoke(GUID_VALUE, rawGuid));
        }
        final String name = semanticString(resolver.invoke(BRUSH_NAME, source));
        if (id.isEmpty() && name.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new HistoryTarget(
                TYPE_ART_PATH_BRUSH,
                id.isEmpty() ? Optional.empty() : Optional.of(id),
                name.isEmpty() ? Optional.empty() : Optional.of(name)));
    }

    /** Resolves a scene source into a {@code SCENE} target. */
    static Optional<HistoryTarget> resolveScene(final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        return buildTarget(resolver, source, TYPE_SCENE, SCENE_GUID, GUID_VALUE, SCENE_NAME);
    }

    /** Resolves a track source into a {@code TRACK} target. */
    static Optional<HistoryTarget> resolveTrack(final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        return buildTarget(resolver, source, TYPE_TRACK, TRACK_GUID, GUID_VALUE, TRACK_NAME);
    }

    /**
     * Resolves an exact verified Cubism 5 or Animation domain target using the JSON-driven catalog,
     * gating each feature family on {@link VerifiedMemberResolver#authorizesFeature}.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param source host object to inspect and project
     * @return the projected domain target, or empty when the source is not an authorized domain
     *     target
     */
    public static Optional<HistoryTarget> resolveDomain(final VerifiedMemberResolver resolver, final Object source) {
        return resolveDomainWithDefaultProperty(resolver, source).map(ProjectedTarget::target);
    }

    static Optional<ProjectedTarget> resolveDomainWithDefaultProperty(
            final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        for (final NativeHistoryDomainCatalog.TargetRule rule :
                NativeHistoryDomainCatalog.instance().targets()) {
            final Set<String> required = NativeHistoryDomainCatalog.requiredAliasesForFeatureGroup(rule.featureGroup());
            if (required.isEmpty() || !NativeHistoryDecoderRegistry.authorized(resolver, required)) {
                continue;
            }
            if (!resolver.isExactInstance(rule.classAlias(), source)) {
                continue;
            }
            return Optional.of(new ProjectedTarget(
                    projectDomainRule(resolver, source, rule), Optional.of(rule.defaultProperty())));
        }
        return Optional.empty();
    }

    /** Projected target together with the matched domain rule's default property when present. */
    record ProjectedTarget(HistoryTarget target, Optional<String> defaultProperty) {}

    private static HistoryTarget projectDomainRule(
            final VerifiedMemberResolver resolver,
            final Object source,
            final NativeHistoryDomainCatalog.TargetRule rule) {
        String id = "";
        String name = "";
        if (rule.idStrategy() != NativeHistoryDomainCatalog.IdStrategy.UNWRAPPED_GUID_VALUE
                && rule.nameAlias().isPresent()
                && resolver.hasAlias(rule.nameAlias().orElseThrow())) {
            name = semanticString(resolver.invoke(rule.nameAlias().orElseThrow(), source));
        }
        switch (rule.idStrategy()) {
            case ID_VALUE, GUID_VALUE -> {
                if (rule.idAlias().isPresent() && rule.idValueAlias().isPresent()) {
                    final Object rawId = resolver.invoke(rule.idAlias().orElseThrow(), source);
                    if (rawId != null) {
                        id = semanticString(resolver.invoke(rule.idValueAlias().orElseThrow(), rawId));
                    }
                }
            }
            case UNWRAPPED_GUID_VALUE -> {
                if (rule.ownerAlias().isPresent()) {
                    final Object unwrapped = resolver.invoke(rule.ownerAlias().orElseThrow(), source);
                    if (unwrapped != null) {
                        if (rule.idAlias().isPresent() && rule.idValueAlias().isPresent()) {
                            final Object rawId = resolver.invoke(rule.idAlias().orElseThrow(), unwrapped);
                            if (rawId != null) {
                                id = semanticString(
                                        resolver.invoke(rule.idValueAlias().orElseThrow(), rawId));
                            }
                        }
                        if (rule.nameAlias().isPresent()
                                && resolver.hasAlias(rule.nameAlias().orElseThrow())) {
                            name = semanticString(
                                    resolver.invoke(rule.nameAlias().orElseThrow(), unwrapped));
                        }
                    }
                }
            }
            case OWNER_CONTROLLABLE -> {
                if (rule.ownerAlias().isPresent()) {
                    final Object owner = resolver.invoke(rule.ownerAlias().orElseThrow(), source);
                    if (owner != null && resolver.hasAlias(CONTROLLABLE_ID) && resolver.hasAlias(ID_VALUE)) {
                        final Object rawId = resolver.invoke(CONTROLLABLE_ID, owner);
                        if (rawId != null) {
                            id = semanticString(resolver.invoke(ID_VALUE, rawId));
                        }
                        if (name.isEmpty() && resolver.hasAlias(CONTROLLABLE_NAME)) {
                            name = semanticString(resolver.invoke(CONTROLLABLE_NAME, owner));
                        }
                    }
                }
            }
            case NAME_OR_FALLBACK -> id = name;
            case SINGLETON -> id = rule.fallbackId();
        }
        if (id.isEmpty()) {
            id = !name.isEmpty() ? name : rule.fallbackId();
        }
        return new HistoryTarget(
                rule.targetType(), Optional.of(id), name.isEmpty() ? Optional.empty() : Optional.of(name));
    }

    /** Resolves a known parameter-controllable source using an explicit target type. */
    static HistoryTarget resolveTyped(
            final VerifiedMemberResolver resolver, final Object source, final String targetType) {
        final boolean part = TYPE_PART.equals(targetType);
        final Object rawId = resolver.invoke(part ? PART_ID : CONTROLLABLE_ID, source);
        final Object idValue = rawId == null ? null : resolver.invoke(part ? PART_ID_VALUE : ID_VALUE, rawId);
        final Object nameValue = resolver.invoke(CONTROLLABLE_NAME, source);
        final String targetId = semanticString(idValue);
        final String targetName = semanticString(nameValue);
        return new HistoryTarget(
                targetType,
                targetId.isEmpty() ? Optional.empty() : Optional.of(targetId),
                targetName.isEmpty() ? Optional.empty() : Optional.of(targetName));
    }

    /** Strips control characters and caps length for projected strings. */
    static String semanticString(final Object value) {
        if (!(value instanceof String text)) {
            return "";
        }
        final String normalized = text.strip();
        if (normalized.isEmpty()
                || normalized
                        .codePoints()
                        .anyMatch(codePoint -> Character.isISOControl(codePoint) && codePoint != '\t')) {
            return "";
        }
        return normalized
                .codePoints()
                .limit(NativeHistoryDecodeContext.MAX_STRING_LENGTH)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    private static String exactNonPartType(final VerifiedMemberResolver resolver, final Object source) {
        if (isExactInstanceIfPresent(resolver, ART_MESH_CLASS, source)) {
            return TYPE_ART_MESH;
        }
        if (isExactInstanceIfPresent(resolver, ART_PATH_CLASS, source)) {
            return TYPE_ART_PATH;
        }
        if (isExactInstanceIfPresent(resolver, ALIAS_CLASS, source)) {
            return TYPE_ALIAS;
        }
        if (isExactInstanceIfPresent(resolver, WARP_CLASS, source)) {
            return TYPE_WARP_DEFORMER;
        }
        if (isExactInstanceIfPresent(resolver, ROTATION_CLASS, source)) {
            return TYPE_ROTATION_DEFORMER;
        }
        if (isExactInstanceIfPresent(resolver, GLUE_CLASS, source)) {
            return TYPE_GLUE;
        }
        return null;
    }

    private static boolean isExactInstanceIfPresent(
            final VerifiedMemberResolver resolver, final String alias, final Object source) {
        try {
            return resolver.isExactInstance(alias, source);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean isInstanceIfPresent(
            final VerifiedMemberResolver resolver, final String alias, final Object source) {
        try {
            return resolver.isInstance(alias, source);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static Optional<HistoryTarget> buildTarget(
            final VerifiedMemberResolver resolver,
            final Object source,
            final String targetType,
            final String idAlias,
            final String idValueAlias,
            final String nameAlias) {
        final Object rawId = resolver.invoke(idAlias, source);
        final Object idValue = rawId == null ? null : resolver.invoke(idValueAlias, rawId);
        final Object nameValue = resolver.invoke(nameAlias, source);
        final String id = semanticString(idValue);
        final String name = semanticString(nameValue);
        if (id.isEmpty() && name.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new HistoryTarget(
                targetType,
                id.isEmpty() ? Optional.empty() : Optional.of(id),
                name.isEmpty() ? Optional.empty() : Optional.of(name)));
    }
}
