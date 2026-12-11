package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.Map;
import java.util.Optional;

/** Projects verified object identity into a history target without retaining the native source. */
public final class NativeHistoryTargets {
    private static final String SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String SOURCE_NAME = "cubism.editor-model.parameter-controllable-source.local-name";
    private static final String ARTMESH = "ART_MESH";
    private static final String WARP = "WARP_DEFORMER";
    private static final String ROTATION = "ROTATION_DEFORMER";
    private static final Map<String, String> TYPES = Map.of(
            "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource", ARTMESH,
            "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource", WARP,
            "com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource", ROTATION);

    private NativeHistoryTargets() {}

    /** Returns the identity of a supported editor object when the host confirms its ID. */
    public static Optional<HistoryTarget> fromSource(final VerifiedMemberResolver resolver, final Object source) {
        final String type = source == null ? null : TYPES.get(source.getClass().getName());
        if (type == null) return Optional.empty();
        final var id = resolver.invoke(SOURCE_ID, source);
        final var value = id == null ? null : resolver.invoke(ID_VALUE, id);
        if (!(value instanceof String text) || text.isBlank()) return Optional.empty();
        final var name = resolver.invoke(SOURCE_NAME, source);
        return Optional.of(new HistoryTarget(
                type,
                Optional.of(text),
                name instanceof String displayName
                        ? Optional.of(displayName).filter(label -> !label.isBlank())
                        : Optional.empty()));
    }
}
