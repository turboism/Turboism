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

    /**
     * Resolves an exact model or animation source instance into a typed history target.
     *
     * @param resolver the resolver
     * @param source the source
     * @return the resolve
     */
    public static Optional<HistoryTarget> resolve(final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        return HistoryDecoderCallSites.withHandles(resolver, handles -> {
            if (handles.isExactClass(PART_CLASS, source)) {
                return buildTarget(handles, source, TYPE_PART, PART_ID, PART_ID_VALUE, CONTROLLABLE_NAME);
            }
            final String targetType = exactNonPartType(handles, source);
            if (targetType != null) {
                return buildTarget(handles, source, targetType, CONTROLLABLE_ID, ID_VALUE, CONTROLLABLE_NAME);
            }
            if (isExactInstanceIfPresent(handles, ART_PATH_BRUSH_CLASS, source)) {
                return resolveArtPathBrush(handles, source);
            }
            if (isExactInstanceIfPresent(handles, SCENE_CLASS, source)) {
                return resolveScene(handles, source);
            }
            if (isInstanceIfPresent(handles, TRACK_CLASS, source)) {
                return resolveTrack(handles, source);
            }
            return resolveDomain(resolver, source);
        });
    }

    /** Resolves an ArtPath brush source into an {@code ART_PATH_BRUSH} target. */
    static Optional<HistoryTarget> resolveArtPathBrush(final VerifiedMemberResolver resolver, final Object source) {
        return HistoryDecoderCallSites.withHandles(resolver, handles -> resolveArtPathBrush(handles, source));
    }

    private static Optional<HistoryTarget> resolveArtPathBrush(
            final HistoryDecoderCallSites handles, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        final Object rawId = handles.artPathBrushId().invoke(source);
        String id = rawId == null ? "" : semanticString(handles.idValue().invoke(rawId));
        if (id.isEmpty()) {
            final Object rawGuid = handles.artPathBrushGuid().invoke(source);
            id = rawGuid == null ? "" : semanticString(handles.guidValue().invoke(rawGuid));
        }
        final String name = semanticString(handles.artPathBrushName().invoke(source));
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
        return HistoryDecoderCallSites.withHandles(resolver, handles -> resolveScene(handles, source));
    }

    private static Optional<HistoryTarget> resolveScene(final HistoryDecoderCallSites handles, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        return buildTarget(handles, source, TYPE_SCENE, SCENE_GUID, GUID_VALUE, SCENE_NAME);
    }

    /** Resolves a track source into a {@code TRACK} target. */
    static Optional<HistoryTarget> resolveTrack(final VerifiedMemberResolver resolver, final Object source) {
        return HistoryDecoderCallSites.withHandles(resolver, handles -> resolveTrack(handles, source));
    }

    private static Optional<HistoryTarget> resolveTrack(final HistoryDecoderCallSites handles, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        return buildTarget(handles, source, TYPE_TRACK, TRACK_GUID, GUID_VALUE, TRACK_NAME);
    }

    /** Projected domain target paired with the default property declared by its matching rule. */
    record DomainProjection(HistoryTarget target, String defaultProperty) {}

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
        return resolveDomainWithProperty(resolver, source).map(DomainProjection::target);
    }

    /**
     * Resolves an exact verified domain target together with the {@code defaultProperty} declared
     * on the matching {@link NativeHistoryDomainCatalog.TargetRule}.
     */
    static Optional<DomainProjection> resolveDomainWithProperty(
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
            if (!rule.matches(resolver, source)) {
                continue;
            }
            return Optional.of(new DomainProjection(projectDomainRule(resolver, source, rule), rule.defaultProperty()));
        }
        return Optional.empty();
    }

    static HistoryTarget projectDomainRule(
            final VerifiedMemberResolver resolver,
            final Object source,
            final NativeHistoryDomainCatalog.TargetRule rule) {
        return HistoryDecoderCallSites.withHandles(resolver, handles -> {
            String id = "";
            String name = "";
            if (rule.idStrategy() != NativeHistoryDomainCatalog.IdStrategy.DELEGATE_GUID_VALUE
                    && rule.nameAlias().isPresent()
                    && resolver.hasAlias(rule.nameAlias().orElseThrow())) {
                name = semanticString(
                        handles.methodByAlias(rule.nameAlias().orElseThrow()).invoke(source));
            }
            switch (rule.idStrategy()) {
                case ID_VALUE, GUID_VALUE -> {
                    if (rule.idAlias().isPresent() && rule.idValueAlias().isPresent()) {
                        final Object rawId = handles.methodByAlias(
                                        rule.idAlias().orElseThrow())
                                .invoke(source);
                        if (rawId != null) {
                            id = semanticString(
                                    handles.methodByAlias(rule.idValueAlias().orElseThrow())
                                            .invoke(rawId));
                        }
                    }
                }
                case DELEGATE_GUID_VALUE -> {
                    if (rule.ownerAlias().isPresent()) {
                        final Object delegate = handles.methodByAlias(
                                        rule.ownerAlias().orElseThrow())
                                .invoke(source);
                        if (delegate != null) {
                            if (rule.idAlias().isPresent()
                                    && rule.idValueAlias().isPresent()) {
                                final Object rawId = handles.methodByAlias(
                                                rule.idAlias().orElseThrow())
                                        .invoke(delegate);
                                if (rawId != null) {
                                    id = semanticString(handles.methodByAlias(
                                                    rule.idValueAlias().orElseThrow())
                                            .invoke(rawId));
                                }
                            }
                            if (rule.nameAlias().isPresent()
                                    && resolver.hasAlias(rule.nameAlias().orElseThrow())) {
                                name = semanticString(
                                        handles.methodByAlias(rule.nameAlias().orElseThrow())
                                                .invoke(delegate));
                            }
                        }
                    }
                }
                case OWNER_CONTROLLABLE -> {
                    if (rule.ownerAlias().isPresent()) {
                        final Object owner = handles.methodByAlias(
                                        rule.ownerAlias().orElseThrow())
                                .invoke(source);
                        if (owner != null && resolver.hasAlias(CONTROLLABLE_ID) && resolver.hasAlias(ID_VALUE)) {
                            final Object rawId = handles.controllableSourceId().invoke(owner);
                            if (rawId != null) {
                                id = semanticString(handles.idValue().invoke(rawId));
                            }
                            if (name.isEmpty() && resolver.hasAlias(CONTROLLABLE_NAME)) {
                                name = semanticString(
                                        handles.controllableSourceLocalName().invoke(owner));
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
        });
    }

    /** Resolves a known parameter-controllable source using an explicit target type. */
    static HistoryTarget resolveTyped(
            final VerifiedMemberResolver resolver, final Object source, final String targetType) {
        return HistoryDecoderCallSites.withHandles(resolver, handles -> {
            final boolean part = TYPE_PART.equals(targetType);
            final Object rawId =
                    handles.methodByAlias(part ? PART_ID : CONTROLLABLE_ID).invoke(source);
            final Object idValue = rawId == null
                    ? null
                    : handles.methodByAlias(part ? PART_ID_VALUE : ID_VALUE).invoke(rawId);
            final Object nameValue = handles.controllableSourceLocalName().invoke(source);
            final String targetId = semanticString(idValue);
            final String targetName = semanticString(nameValue);
            return new HistoryTarget(
                    targetType,
                    targetId.isEmpty() ? Optional.empty() : Optional.of(targetId),
                    targetName.isEmpty() ? Optional.empty() : Optional.of(targetName));
        });
    }

    /** Strips control characters and caps length for projected strings. */
    static String semanticString(final Object value) {
        if (!(value instanceof String text)) {
            return "";
        }
        final String normalized = text.strip();
        if (normalized.isEmpty() || normalized.codePoints().anyMatch(Character::isISOControl)) {
            return "";
        }
        return normalized
                .codePoints()
                .limit(NativeHistoryDecodeContext.MAX_STRING_LENGTH)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    private static String exactNonPartType(final HistoryDecoderCallSites handles, final Object source) {
        if (handles.isExactClass(ART_MESH_CLASS, source)) {
            return TYPE_ART_MESH;
        }
        if (isExactInstanceIfPresent(handles, ART_PATH_CLASS, source)) {
            return TYPE_ART_PATH;
        }
        if (isExactInstanceIfPresent(handles, ALIAS_CLASS, source)) {
            return TYPE_ALIAS;
        }
        if (handles.isExactClass(WARP_CLASS, source)) {
            return TYPE_WARP_DEFORMER;
        }
        if (handles.isExactClass(ROTATION_CLASS, source)) {
            return TYPE_ROTATION_DEFORMER;
        }
        if (handles.isExactClass(GLUE_CLASS, source)) {
            return TYPE_GLUE;
        }
        return null;
    }

    private static boolean isExactInstanceIfPresent(
            final HistoryDecoderCallSites handles, final String alias, final Object source) {
        try {
            return handles.isExactClass(alias, source);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean isInstanceIfPresent(
            final HistoryDecoderCallSites handles, final String alias, final Object source) {
        try {
            return handles.classCheck(alias).isInstance(source);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static Optional<HistoryTarget> buildTarget(
            final HistoryDecoderCallSites handles,
            final Object source,
            final String targetType,
            final String idAlias,
            final String idValueAlias,
            final String nameAlias) {
        final Object rawId = handles.methodByAlias(idAlias).invoke(source);
        final Object idValue =
                rawId == null ? null : handles.methodByAlias(idValueAlias).invoke(rawId);
        final Object nameValue = handles.methodByAlias(nameAlias).invoke(source);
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
