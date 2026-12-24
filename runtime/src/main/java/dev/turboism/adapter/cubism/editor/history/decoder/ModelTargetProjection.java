package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.Optional;

/** Projects verified Cubism model source objects into bounded {@link HistoryTarget} values. */
public final class ModelTargetProjection {

    private static final String ART_MESH_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String ART_PATH_CLASS = "cubism.editor-model.art-path-source.class";
    private static final String WARP_CLASS = "cubism.editor-model.warp-source.class";
    private static final String ROTATION_CLASS = "cubism.editor-model.rotation-source.class";
    private static final String PART_CLASS = "cubism.editor-model.part-source.class";
    private static final String GLUE_CLASS = "cubism.editor-model.glue-source.class";
    private static final String CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String CONTROLLABLE_NAME = "cubism.editor-model.parameter-controllable-source.local-name";
    private static final String PART_ID = "cubism.editor-model.part-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String PART_ID_VALUE = "cubism.editor-model.part-id.value";

    static final String TYPE_ART_MESH = "ART_MESH";
    static final String TYPE_ART_PATH = "ART_PATH";
    static final String TYPE_WARP_DEFORMER = "WARP_DEFORMER";
    static final String TYPE_ROTATION_DEFORMER = "ROTATION_DEFORMER";
    static final String TYPE_PART = "PART";
    static final String TYPE_GLUE = "GLUE";

    private ModelTargetProjection() {}

    /** Resolves an exact model source instance into a typed history target. */
    public static Optional<HistoryTarget> resolve(final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        if (resolver.isExactInstance(PART_CLASS, source)) {
            return buildTarget(resolver, source, TYPE_PART, PART_ID, PART_ID_VALUE, CONTROLLABLE_NAME);
        }
        final String targetType = exactNonPartType(resolver, source);
        if (targetType == null) {
            return Optional.empty();
        }
        return buildTarget(resolver, source, targetType, CONTROLLABLE_ID, ID_VALUE, CONTROLLABLE_NAME);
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
        if (resolver.isExactInstance(ART_MESH_CLASS, source)) {
            return TYPE_ART_MESH;
        }
        if (resolver.hasAlias(ART_PATH_CLASS) && resolver.isExactInstance(ART_PATH_CLASS, source)) {
            return TYPE_ART_PATH;
        }
        if (resolver.isExactInstance(WARP_CLASS, source)) {
            return TYPE_WARP_DEFORMER;
        }
        if (resolver.isExactInstance(ROTATION_CLASS, source)) {
            return TYPE_ROTATION_DEFORMER;
        }
        if (resolver.isExactInstance(GLUE_CLASS, source)) {
            return TYPE_GLUE;
        }
        return null;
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
