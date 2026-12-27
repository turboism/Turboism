package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpMorphSnapshot;
import java.util.ArrayList;
import java.util.List;

/** A separate neutral-Warp morph domain. Ordinary Warp and root-ArtMesh guards stay unchanged. */
final class EditorWarpMorphState extends EditorDeformerMorphState<WarpMorphSnapshot.Form, List<Point2>> {
    private static final Contract CONTRACT = new Contract(
            "Warp morph requires EDT",
            EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
            EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
            EditorObjectWriteSelectorContract.WARP_REQUIRED_ALIASES,
            EditorWarpAuthoringSelectorContract.CAPABILITY_IDS,
            EditorWarpAuthoringSelectorContract.READ_ALIASES,
            "cubism.editor-model.warp-source.keyforms",
            EditorWarpMorphState::unsupported);

    private record Geometry(int rows, int columns, boolean quad, long count) {}

    final int rows, columns;
    final boolean quad;

    static void authorize(VerifiedMemberResolver r) {
        EditorDeformerMorphState.authorize(r, CONTRACT);
    }

    EditorWarpMorphState(VerifiedMemberResolver r, Object source, Object modelSource, Object model) {
        super(
                r,
                source,
                modelSource,
                model,
                CONTRACT,
                EditorWarpMorphState::readGeometry,
                Geometry::count,
                EditorWarpMorphState::parseForm);
        Geometry geometry = metadata(Geometry.class);
        this.rows = geometry.rows();
        this.columns = geometry.columns();
        this.quad = geometry.quad();
    }

    private static Geometry readGeometry(VerifiedMemberResolver r, Object source) {
        int rows = integer(call(r, "cubism.editor-model.warp-source.row", source), EditorWarpMorphState::unsupported);
        int columns =
                integer(call(r, "cubism.editor-model.warp-source.col", source), EditorWarpMorphState::unsupported);
        boolean quad = bool(
                call(r, "cubism.editor-model.warp-source.quad-transform", source), EditorWarpMorphState::unsupported);
        long count = ((long) rows + 1) * ((long) columns + 1);
        if (rows < 1 || columns < 1 || count > 1_000_000) throw unsupported();
        return new Geometry(rows, columns, quad, count);
    }

    private static WarpMorphSnapshot.Form parseForm(
            VerifiedMemberResolver r, Object form, String id, Geometry geometry) {
        Object raw = call(r, "cubism.editor-model.warp-form.positions", form);
        if (!(raw instanceof float[] values) || values.length != geometry.count() * 2) throw unsupported();
        var points = new ArrayList<Point2>();
        for (int i = 0; i < values.length; i += 2) points.add(new Point2(values[i], values[i + 1]));
        return new WarpMorphSnapshot.Form(
                id,
                points,
                number(call(r, "cubism.editor-model.deformer-form.opacity", form), EditorWarpMorphState::unsupported));
    }

    WarpMorphSnapshot snapshot(DeformerId id) {
        validate();
        return new WarpMorphSnapshot(
                id,
                sourceGuid,
                stored.get(baseGuid).form(),
                keys.stream()
                        .map(k -> new WarpMorphSnapshot.Key(
                                k.parameterGuid(),
                                k.value(),
                                stored.get(k.formGuid()).form()))
                        .toList());
    }

    @Override
    float formOpacity(WarpMorphSnapshot.Form form) {
        return form.opacity();
    }

    @Override
    List<Point2> formPayload(WarpMorphSnapshot.Form form) {
        return form.controlPoints();
    }

    static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException("unsupported neutral Warp opacity morph domain");
    }
}
