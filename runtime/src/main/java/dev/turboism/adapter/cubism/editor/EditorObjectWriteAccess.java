package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.history.decoder.ArtMeshPropertyCapture;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.adapter.cubism.mesh.NativeArtMeshTopologyWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorInspectorDrawableWriteNoAlphaCompositionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorInspectorDrawableWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Exact-version Editor write envelopes and Inspector property writes behind {@link EditorObjectReadAccess}. */
final class EditorObjectWriteAccess {
    private static final String OPACITY_PROPERTY = "opacity";

    private static final String OPERATION_ID = "cubism.object.write-envelope";
    private static final String WARP_HISTORY_TARGET_TYPE = "WARP_DEFORMER";

    private final VerifiedMemberResolver resolver;
    private final EditorObjectReadCore core;
    private final EditorObjectHierarchyEditAccess hierarchyEditAccess;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;
    private final EditorAuthoringWriter authoringWriter;

    EditorObjectWriteAccess(
            final VerifiedMemberResolver resolver,
            final EditorObjectReadCore core,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding,
            final EditorAuthoringWriter authoringWriter) {
        this.resolver = resolver;
        this.core = core;
        this.hierarchyEditAccess = hierarchyEditAccess;
        this.authoringCoordinator = authoringCoordinator;
        this.authoringBinding = authoringBinding;
        this.authoringWriter = authoringWriter;
    }

    void requireWriteAuthorized(final Kind kind) {
        final String capability =
                switch (kind) {
                    case ART_MESH -> EditorObjectWriteSelectorContract.ART_MESH_CAPABILITY_ID;
                    case WARP -> EditorObjectWriteSelectorContract.WARP_CAPABILITY_ID;
                    case ROTATION -> EditorObjectWriteSelectorContract.ROTATION_CAPABILITY_ID;
                };
        final java.util.Set<String> aliases =
                switch (kind) {
                    case ART_MESH -> EditorObjectWriteSelectorContract.ART_MESH_REQUIRED_ALIASES;
                    case WARP -> EditorObjectWriteSelectorContract.WARP_REQUIRED_ALIASES;
                    case ROTATION -> EditorObjectWriteSelectorContract.ROTATION_REQUIRED_ALIASES;
                };
        if (!resolver.authorizesFeature(EditorObjectWriteSelectorContract.ADAPTER_SLICE_ID, capability, aliases)) {
            throw new UnsupportedOperationException(
                    "Editor " + kind.label + " writes require exact verified host evidence.");
        }
    }

    /** Undo envelope family mirrored from the Inspector prepareUndo routing. */
    enum UndoKind {
        ALL_EDIT,
        BASIC_SETTING,
        KEYFORM_EDIT
    }

    /**
     * The ArtMesh alpha-composition write members this path needs.
     *
     * <p>Their presence in a verified record is the reviewed marker for the newer Inspector
     * drawable generation. The remaining alpha-composition constants belong to the Part family
     * and are not required here.</p>
     */
    private static final java.util.Set<String> ART_MESH_ALPHA_COMPOSITION_ALIASES = java.util.Set.of(
            "cubism.editor-model.alpha-composition.values",
            "cubism.editor-model.art-mesh-source.set-alpha-composition");

    /**
     * Returns whether this host's verified record carries the ArtMesh alpha-composition members.
     *
     * <p>The marker is read from the record rather than from a version prefix, so a successor
     * reviewed generation keeps the full contract instead of falling back to the reduced
     * pre-alpha-composition form.</p>
     *
     * @return {@code true} only when both ArtMesh alpha-composition members are verified
     */
    private boolean supportsAlphaComposition() {
        return resolver.authorizesFeature(
                EditorInspectorDrawableWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorInspectorDrawableWriteSelectorContract.CAPABILITY_ID,
                ART_MESH_ALPHA_COMPOSITION_ALIASES);
    }

    private void requireInspectorWriteAuthorized() {
        // Both reviewed alias sets are admissible: the reduced form is the earlier generation's
        // record, whose alias set is the full set minus the alpha-composition members. Accepting
        // either keeps every reviewed record admitted without keying the choice to a version.
        final boolean authorized = resolver.authorizesFeature(
                        EditorInspectorDrawableWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorInspectorDrawableWriteSelectorContract.CAPABILITY_ID,
                        EditorInspectorDrawableWriteSelectorContract.REQUIRED_ALIASES)
                || resolver.authorizesFeature(
                        EditorInspectorDrawableWriteNoAlphaCompositionSelectorContract.ADAPTER_SLICE_ID,
                        EditorInspectorDrawableWriteNoAlphaCompositionSelectorContract.CAPABILITY_ID,
                        EditorInspectorDrawableWriteNoAlphaCompositionSelectorContract.REQUIRED_ALIASES);
        if (!authorized) {
            throw new UnsupportedOperationException(
                    "Editor ArtMesh Inspector writes require exact verified host evidence.");
        }
    }

    void replaceArtMeshGeometry(final Object modelSource, final ObjectRef value, final ArtMeshGeometry geometry) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                replaceArtMeshGeometry(modelSource, value, geometry);
                return null;
            });
            return;
        }
        Objects.requireNonNull(geometry, "geometry");
        requireWriteAuthorized(Kind.ART_MESH);
        if (geometry.equals(core.geometry(value.source(), value.instance()))) return;
        final Object form = core.artMeshForm(value.instance());
        final float[] originalSourcePositions = floats(
                        resolver.invoke("cubism.editor-model.art-mesh-source.positions", value.source()),
                        "Editor ArtMesh source positions")
                .clone();
        final float[] originalFormPositions = floats(
                        resolver.invoke("cubism.editor-model.art-mesh-form.positions", form),
                        "Editor ArtMesh form positions")
                .clone();
        final float[] originalUvs = floats(
                        resolver.invoke("cubism.editor-model.art-mesh-source.uvs", value.source()),
                        "Editor ArtMesh UVs")
                .clone();
        final int[] originalIndices = ints(
                        resolver.invoke("cubism.editor-model.art-mesh-source.indices", value.source()),
                        "Editor ArtMesh indices")
                .clone();
        final float[] positions = flattenArray(geometry.positions());
        final float[] uvs = flattenArray(geometry.uvs());
        final int[] indices = indexArray(geometry.triangleIndices());
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Replace ArtMesh geometry",
                () -> {
                    if (NativeArtMeshTopologyWrite.tryReplaceTopology(
                            resolver, value.source(), positions, uvs, indices)) {
                        return;
                    }
                    try {
                        resolver.invoke(
                                "cubism.editor-model.art-mesh-source.set-positions", value.source(), positions.clone());
                        resolver.invoke("cubism.editor-model.art-mesh-source.set-uvs", value.source(), uvs.clone());
                        resolver.invoke(
                                "cubism.editor-model.art-mesh-source.set-indices", value.source(), indices.clone());
                        resolver.invoke("cubism.editor-model.art-mesh-form.set-positions", form, positions.clone());
                    } catch (RuntimeException failure) {
                        compensate(
                                "ArtMesh geometry",
                                failure,
                                () -> {
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-source.set-positions",
                                            value.source(),
                                            originalSourcePositions.clone());
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-source.set-uvs",
                                            value.source(),
                                            originalUvs.clone());
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-source.set-indices",
                                            value.source(),
                                            originalIndices.clone());
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-form.set-positions",
                                            form,
                                            originalFormPositions.clone());
                                },
                                () -> java.util.Arrays.equals(
                                                originalSourcePositions,
                                                floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.positions",
                                                                value.source()),
                                                        "Editor ArtMesh source positions"))
                                        && java.util.Arrays.equals(
                                                originalUvs,
                                                floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.uvs",
                                                                value.source()),
                                                        "Editor ArtMesh UVs"))
                                        && java.util.Arrays.equals(
                                                originalIndices,
                                                ints(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.indices",
                                                                value.source()),
                                                        "Editor ArtMesh indices"))
                                        && java.util.Arrays.equals(
                                                originalFormPositions,
                                                floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-form.positions", form),
                                                        "Editor ArtMesh form positions")));
                    }
                },
                () -> java.util.Arrays.equals(
                                positions,
                                floats(
                                        resolver.invoke(
                                                "cubism.editor-model.art-mesh-source.positions", value.source()),
                                        "Editor ArtMesh source positions"))
                        && java.util.Arrays.equals(
                                uvs,
                                floats(
                                        resolver.invoke("cubism.editor-model.art-mesh-source.uvs", value.source()),
                                        "Editor ArtMesh UVs"))
                        && java.util.Arrays.equals(
                                indices,
                                ints(
                                        resolver.invoke("cubism.editor-model.art-mesh-source.indices", value.source()),
                                        "Editor ArtMesh indices")));
    }

    boolean autoGenerateArtMesh(final Object modelSource, final ObjectRef value, final String preset) {
        return autoGenerateArtMesh(
                modelSource, value, dev.turboism.sdk.cubism.model.NativeAutoMeshOptions.forPreset(preset));
    }

    boolean autoGenerateArtMesh(
            final Object modelSource,
            final ObjectRef value,
            final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions options) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism native auto-mesh", () -> autoGenerateArtMesh(modelSource, value, options));
        }
        Objects.requireNonNull(options, "options");
        requireWriteAuthorized(Kind.ART_MESH);
        final boolean[] generated = new boolean[1];
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Auto-generate ArtMesh",
                () -> {
                    generated[0] = NativeArtMeshTopologyWrite.autoGenerateNativeMesh(resolver, value.source(), options);
                },
                () -> !generated[0]
                        || (floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.positions",
                                                                value.source()),
                                                        "Editor ArtMesh source positions")
                                                .length
                                        > 0
                                && ints(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.indices",
                                                                value.source()),
                                                        "Editor ArtMesh indices")
                                                .length
                                        > 0));
        return generated[0];
    }

    void setArtMeshSmoothing(
            final Object modelSource,
            final ObjectRef value,
            final dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings settings) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism set ArtMesh smoothing", () -> {
                setArtMeshSmoothing(modelSource, value, settings);
                return null;
            });
            return;
        }
        Objects.requireNonNull(settings, "settings");
        requireWriteAuthorized(Kind.ART_MESH);
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Set ArtMesh smoothing",
                () -> dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.writeSmoothing(
                        resolver, value.source(), settings),
                () -> settings.equals(dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readSmoothing(
                        resolver, value.source())));
    }

    void setArtMeshMeshLocked(final Object modelSource, final ObjectRef value, final boolean locked) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism set ArtMesh mesh lock", () -> {
                setArtMeshMeshLocked(modelSource, value, locked);
                return null;
            });
            return;
        }
        requireWriteAuthorized(Kind.ART_MESH);
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Set ArtMesh mesh lock",
                () -> dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.writeMeshLocked(
                        resolver, value.source(), locked),
                () -> locked
                        == dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readMeshLocked(
                                resolver, value.source()));
    }

    void setArtMeshStoredAutoMeshOptions(
            final Object modelSource,
            final ObjectRef value,
            final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions options) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism set ArtMesh stored auto-mesh options", () -> {
                setArtMeshStoredAutoMeshOptions(modelSource, value, options);
                return null;
            });
            return;
        }
        Objects.requireNonNull(options, "options");
        requireWriteAuthorized(Kind.ART_MESH);
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Set ArtMesh stored auto-mesh options",
                () -> dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.writeStoredAutoMeshOptions(
                        resolver, value.source(), options),
                () -> options.equals(
                        dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readStoredAutoMeshOptions(
                                resolver, value.source())));
    }

    void resizeArtMeshWithScale(
            final Object modelSource,
            final ObjectRef value,
            final float scaleX,
            final float scaleY,
            final dev.turboism.sdk.cubism.model.Point2 anchor) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism resize ArtMesh", () -> {
                resizeArtMeshWithScale(modelSource, value, scaleX, scaleY, anchor);
                return null;
            });
            return;
        }
        Objects.requireNonNull(anchor, "anchor");
        if (!Float.isFinite(scaleX) || scaleX == 0.0f) {
            throw new IllegalArgumentException("scaleX must be finite and non-zero, got " + scaleX);
        }
        if (!Float.isFinite(scaleY) || scaleY == 0.0f) {
            throw new IllegalArgumentException("scaleY must be finite and non-zero, got " + scaleY);
        }
        requireWriteAuthorized(Kind.ART_MESH);
        if (scaleX == 1.0f && scaleY == 1.0f) {
            return;
        }
        final float[] originalSourcePositions = floats(
                        resolver.invoke("cubism.editor-model.art-mesh-source.positions", value.source()),
                        "Editor ArtMesh source positions")
                .clone();
        final float[] scaledSourcePositions = scaleXY(originalSourcePositions, scaleX, scaleY, anchor);

        final java.util.IdentityHashMap<Object, float[]> originalFormPositions = new java.util.IdentityHashMap<>();
        final java.util.ArrayList<Object> orderedForms = new java.util.ArrayList<>();
        final Object rawKeyforms = resolver.invoke("cubism.editor-model.art-mesh-source.keyforms", value.source());
        if (rawKeyforms instanceof Iterable<?> iterable) {
            for (final Object form : iterable) {
                if (form != null && !originalFormPositions.containsKey(form)) {
                    final float[] pos = floats(
                                    resolver.invoke("cubism.editor-model.art-mesh-form.positions", form),
                                    "Editor ArtMesh keyform positions")
                            .clone();
                    originalFormPositions.put(form, pos);
                    orderedForms.add(form);
                }
            }
        }
        final Object currentForm = core.artMeshForm(value.instance());
        if (currentForm != null && !originalFormPositions.containsKey(currentForm)) {
            final float[] pos = floats(
                            resolver.invoke("cubism.editor-model.art-mesh-form.positions", currentForm),
                            "Editor ArtMesh form positions")
                    .clone();
            originalFormPositions.put(currentForm, pos);
            orderedForms.add(currentForm);
        }
        final java.util.ArrayList<float[]> scaledFormPositions = new java.util.ArrayList<>(orderedForms.size());
        for (final Object form : orderedForms) {
            scaledFormPositions.add(scaleXY(originalFormPositions.get(form), scaleX, scaleY, anchor));
        }
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Resize ArtMesh with scale",
                () -> {
                    try {
                        resolver.invoke(
                                "cubism.editor-model.art-mesh-source.set-positions",
                                value.source(),
                                scaledSourcePositions.clone());
                        for (int i = 0; i < orderedForms.size(); i++) {
                            resolver.invoke(
                                    "cubism.editor-model.art-mesh-form.set-positions",
                                    orderedForms.get(i),
                                    scaledFormPositions.get(i).clone());
                        }
                    } catch (RuntimeException failure) {
                        compensate(
                                "ArtMesh resize",
                                failure,
                                () -> {
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-source.set-positions",
                                            value.source(),
                                            originalSourcePositions.clone());
                                    for (final Object form : orderedForms) {
                                        resolver.invoke(
                                                "cubism.editor-model.art-mesh-form.set-positions",
                                                form,
                                                originalFormPositions.get(form).clone());
                                    }
                                },
                                () -> {
                                    if (!java.util.Arrays.equals(
                                            originalSourcePositions,
                                            floats(
                                                    resolver.invoke(
                                                            "cubism.editor-model.art-mesh-source.positions",
                                                            value.source()),
                                                    "Editor ArtMesh source positions"))) {
                                        return false;
                                    }
                                    for (final Object form : orderedForms) {
                                        if (!java.util.Arrays.equals(
                                                originalFormPositions.get(form),
                                                floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-form.positions", form),
                                                        "Editor ArtMesh form positions"))) {
                                            return false;
                                        }
                                    }
                                    return true;
                                });
                    }
                },
                () -> {
                    if (!java.util.Arrays.equals(
                            scaledSourcePositions,
                            floats(
                                    resolver.invoke("cubism.editor-model.art-mesh-source.positions", value.source()),
                                    "Editor ArtMesh source positions"))) {
                        return false;
                    }
                    for (int i = 0; i < orderedForms.size(); i++) {
                        if (!java.util.Arrays.equals(
                                scaledFormPositions.get(i),
                                floats(
                                        resolver.invoke(
                                                "cubism.editor-model.art-mesh-form.positions", orderedForms.get(i)),
                                        "Editor ArtMesh form positions"))) {
                            return false;
                        }
                    }
                    return true;
                });
    }

    private static float[] scaleXY(
            final float[] points,
            final float scaleX,
            final float scaleY,
            final dev.turboism.sdk.cubism.model.Point2 anchor) {
        final float[] result = new float[points.length];
        final float ax = anchor.x();
        final float ay = anchor.y();
        for (int i = 0; i + 1 < points.length; i += 2) {
            result[i] = ax + (points[i] - ax) * scaleX;
            result[i + 1] = ay + (points[i + 1] - ay) * scaleY;
        }
        return result;
    }

    boolean fitArtMeshContour(final Object modelSource, final ObjectRef value) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch("Cubism fit ArtMesh contour", () -> fitArtMeshContour(modelSource, value));
        }
        requireWriteAuthorized(Kind.ART_MESH);
        final boolean[] updated = new boolean[1];
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Fit ArtMesh contour",
                () -> {
                    updated[0] = NativeArtMeshTopologyWrite.fitArtMeshContour(resolver, value.source());
                },
                () -> !updated[0]
                        || (floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.positions",
                                                                value.source()),
                                                        "Editor ArtMesh source positions")
                                                .length
                                        > 0
                                && ints(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.indices",
                                                                value.source()),
                                                        "Editor ArtMesh indices")
                                                .length
                                        > 0));
        return updated[0];
    }

    boolean autoConnectArtMesh(final Object modelSource, final ObjectRef value) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism auto-connect ArtMesh", () -> autoConnectArtMesh(modelSource, value));
        }
        requireWriteAuthorized(Kind.ART_MESH);
        final boolean[] updated = new boolean[1];
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Auto-connect ArtMesh",
                () -> {
                    updated[0] = NativeArtMeshTopologyWrite.autoConnectMesh(resolver, value.source());
                },
                () -> !updated[0]
                        || (floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.positions",
                                                                value.source()),
                                                        "Editor ArtMesh source positions")
                                                .length
                                        > 0
                                && ints(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.indices",
                                                                value.source()),
                                                        "Editor ArtMesh indices")
                                                .length
                                        > 0));
        return updated[0];
    }

    boolean resetArtMesh(final Object modelSource, final ObjectRef value) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch("Cubism reset ArtMesh", () -> resetArtMesh(modelSource, value));
        }
        requireWriteAuthorized(Kind.ART_MESH);
        final NativeArtMeshTopologyWrite.QuadGeometry quad =
                NativeArtMeshTopologyWrite.computeResetQuad(resolver, value.source());
        if (quad == null) {
            return false;
        }
        final Object form = core.artMeshForm(value.instance());
        final float[] originalSourcePositions = floats(
                        resolver.invoke("cubism.editor-model.art-mesh-source.positions", value.source()),
                        "Editor ArtMesh source positions")
                .clone();
        final float[] originalUvs = floats(
                        resolver.invoke("cubism.editor-model.art-mesh-source.uvs", value.source()),
                        "Editor ArtMesh UVs")
                .clone();
        final int[] originalIndices = ints(
                        resolver.invoke("cubism.editor-model.art-mesh-source.indices", value.source()),
                        "Editor ArtMesh indices")
                .clone();
        final float[] originalFormPositions = floats(
                        resolver.invoke("cubism.editor-model.art-mesh-form.positions", form),
                        "Editor ArtMesh form positions")
                .clone();
        write(
                Kind.ART_MESH,
                modelSource,
                value.source(),
                "Reset ArtMesh",
                () -> {
                    if (NativeArtMeshTopologyWrite.tryReplaceTopology(
                            resolver, value.source(), quad.positions(), quad.uvs(), quad.indices())) {
                        return;
                    }
                    try {
                        resolver.invoke(
                                "cubism.editor-model.art-mesh-source.set-positions",
                                value.source(),
                                quad.positions().clone());
                        resolver.invoke(
                                "cubism.editor-model.art-mesh-source.set-uvs",
                                value.source(),
                                quad.uvs().clone());
                        resolver.invoke(
                                "cubism.editor-model.art-mesh-source.set-indices",
                                value.source(),
                                quad.indices().clone());
                        resolver.invoke(
                                "cubism.editor-model.art-mesh-form.set-positions",
                                form,
                                quad.positions().clone());
                    } catch (RuntimeException failure) {
                        compensate(
                                "ArtMesh reset",
                                failure,
                                () -> {
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-source.set-positions",
                                            value.source(),
                                            originalSourcePositions.clone());
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-source.set-uvs",
                                            value.source(),
                                            originalUvs.clone());
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-source.set-indices",
                                            value.source(),
                                            originalIndices.clone());
                                    resolver.invoke(
                                            "cubism.editor-model.art-mesh-form.set-positions",
                                            form,
                                            originalFormPositions.clone());
                                },
                                () -> java.util.Arrays.equals(
                                                originalSourcePositions,
                                                floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.positions",
                                                                value.source()),
                                                        "Editor ArtMesh source positions"))
                                        && java.util.Arrays.equals(
                                                originalUvs,
                                                floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.uvs",
                                                                value.source()),
                                                        "Editor ArtMesh UVs"))
                                        && java.util.Arrays.equals(
                                                originalIndices,
                                                ints(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-source.indices",
                                                                value.source()),
                                                        "Editor ArtMesh indices"))
                                        && java.util.Arrays.equals(
                                                originalFormPositions,
                                                floats(
                                                        resolver.invoke(
                                                                "cubism.editor-model.art-mesh-form.positions", form),
                                                        "Editor ArtMesh form positions")));
                    }
                },
                () -> java.util.Arrays.equals(
                                quad.positions(),
                                floats(
                                        resolver.invoke(
                                                "cubism.editor-model.art-mesh-source.positions", value.source()),
                                        "Editor ArtMesh source positions"))
                        && java.util.Arrays.equals(
                                quad.uvs(),
                                floats(
                                        resolver.invoke("cubism.editor-model.art-mesh-source.uvs", value.source()),
                                        "Editor ArtMesh UVs"))
                        && java.util.Arrays.equals(
                                quad.indices(),
                                ints(
                                        resolver.invoke("cubism.editor-model.art-mesh-source.indices", value.source()),
                                        "Editor ArtMesh indices")));
        return true;
    }

    void replaceWarpGrid(final Object modelSource, final DeformerRef value, final WarpGrid grid) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                replaceWarpGrid(modelSource, value, grid);
                return null;
            });
            return;
        }
        Objects.requireNonNull(grid, "grid");
        requireWriteAuthorized(Kind.WARP);
        if (grid.equals(core.warpGrid(value.source(), value.instance()))) return;
        final Object form = core.deformerForm(value.instance());
        final int originalRows = integer(
                resolver.invoke("cubism.editor-model.warp-source.row", value.source()), "Editor Warp row count");
        final int originalColumns = integer(
                resolver.invoke("cubism.editor-model.warp-source.col", value.source()), "Editor Warp column count");
        final boolean originalQuad = flag(
                resolver.invoke("cubism.editor-model.warp-source.quad-transform", value.source()),
                "Editor Warp quad-transform flag");
        final float[] originalPositions = floats(
                        resolver.invoke("cubism.editor-model.warp-form.positions", form), "Editor Warp control points")
                .clone();
        final float[] positions = flattenArray(grid.controlPoints());
        final boolean resizing = grid.rows() != originalRows || grid.columns() != originalColumns;
        final List<WarpFormResize> formResizes = buildWarpFormResizes(
                value.source(), form, originalRows, originalColumns, originalPositions, grid, positions, resizing);
        if (authoringCoordinator != null
                && resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            final Runnable apply = () -> {
                resolver.invoke(
                        "cubism.editor-model.warp-source.set-row", value.source(), Integer.valueOf(grid.rows()));
                resolver.invoke(
                        "cubism.editor-model.warp-source.set-col", value.source(), Integer.valueOf(grid.columns()));
                resolver.invoke(
                        "cubism.editor-model.warp-source.set-quad-transform",
                        value.source(),
                        Boolean.valueOf(grid.quadTransform()));
                applyWarpFormResizes(value.source(), formResizes, true);
            };
            final Runnable restore = () -> {
                resolver.invoke(
                        "cubism.editor-model.warp-source.set-row", value.source(), Integer.valueOf(originalRows));
                resolver.invoke(
                        "cubism.editor-model.warp-source.set-col", value.source(), Integer.valueOf(originalColumns));
                resolver.invoke(
                        "cubism.editor-model.warp-source.set-quad-transform",
                        value.source(),
                        Boolean.valueOf(originalQuad));
                applyWarpFormResizes(value.source(), formResizes, false);
            };
            writeWarpGrid(
                    modelSource,
                    value.source(),
                    Optional.empty(),
                    apply,
                    () -> matchesWarpGrid(
                            value.source(), grid.rows(), grid.columns(), grid.quadTransform(), formResizes, true),
                    restore,
                    () -> matchesWarpGrid(
                            value.source(), originalRows, originalColumns, originalQuad, formResizes, false));
            return;
        }
        write(
                Kind.WARP,
                modelSource,
                value.source(),
                "Replace Warp grid",
                () -> {
                    try {
                        resolver.invoke(
                                "cubism.editor-model.warp-source.set-row",
                                value.source(),
                                Integer.valueOf(grid.rows()));
                        resolver.invoke(
                                "cubism.editor-model.warp-source.set-col",
                                value.source(),
                                Integer.valueOf(grid.columns()));
                        resolver.invoke(
                                "cubism.editor-model.warp-source.set-quad-transform",
                                value.source(),
                                Boolean.valueOf(grid.quadTransform()));
                        applyWarpFormResizes(value.source(), formResizes, true);
                    } catch (RuntimeException failure) {
                        compensate(
                                "Warp grid",
                                failure,
                                () -> {
                                    resolver.invoke(
                                            "cubism.editor-model.warp-source.set-row",
                                            value.source(),
                                            Integer.valueOf(originalRows));
                                    resolver.invoke(
                                            "cubism.editor-model.warp-source.set-col",
                                            value.source(),
                                            Integer.valueOf(originalColumns));
                                    resolver.invoke(
                                            "cubism.editor-model.warp-source.set-quad-transform",
                                            value.source(),
                                            Boolean.valueOf(originalQuad));
                                    applyWarpFormResizes(value.source(), formResizes, false);
                                },
                                () -> matchesWarpGrid(
                                        value.source(),
                                        originalRows,
                                        originalColumns,
                                        originalQuad,
                                        formResizes,
                                        false));
                    }
                },
                () -> matchesWarpGrid(
                        value.source(), grid.rows(), grid.columns(), grid.quadTransform(), formResizes, true));
    }

    private record WarpFormResize(Object form, float[] originalPositions, float[] nextPositions) {}

    /**
     * Collects every stored Warp keyform (ordinary and BlendShape morphs) plus the live form so
     * changing grid divisions resamples all stored forms atomically without array-length corruption.
     */
    private List<WarpFormResize> buildWarpFormResizes(
            final Object source,
            final Object activeForm,
            final int oldRows,
            final int oldCols,
            final float[] activeOriginal,
            final WarpGrid nextGrid,
            final float[] activeNext,
            final boolean resizing) {
        if (!resizing) {
            return List.of(new WarpFormResize(activeForm, activeOriginal, activeNext));
        }
        final List<Object> storedForms = readStoredWarpForms(source);
        final int expectedOldLength = (oldRows + 1) * (oldCols + 1) * 2;
        final List<WarpFormResize> resizes = new ArrayList<>(storedForms.size() + 1);
        boolean activeIncluded = false;
        for (Object stored : storedForms) {
            final float[] oldPos = floats(
                            resolver.invoke("cubism.editor-model.warp-form.positions", stored), "Warp stored positions")
                    .clone();
            if (oldPos.length != expectedOldLength) {
                throw new IllegalStateException("Stored Warp keyform length does not match source grid dimensions");
            }
            final boolean useCallerNext = stored == activeForm || storedForms.size() == 1;
            final float[] nextPos = useCallerNext
                    ? activeNext
                    : resampleWarpPositions(oldPos, oldRows, oldCols, nextGrid.rows(), nextGrid.columns());
            resizes.add(new WarpFormResize(stored, oldPos, nextPos));
            if (stored == activeForm) {
                activeIncluded = true;
            }
        }
        if (!activeIncluded) {
            resizes.add(new WarpFormResize(activeForm, activeOriginal, activeNext));
        }
        return List.copyOf(resizes);
    }

    private List<Object> readStoredWarpForms(final Object source) {
        try {
            final Object raw = resolver.invoke("cubism.editor-model.warp-source.keyforms", source);
            if (!(raw instanceof List<?> list) || list.isEmpty()) {
                return List.of();
            }
            final List<Object> unique = new ArrayList<>(list.size());
            for (Object candidate : list) {
                if (candidate == null) continue;
                boolean seen = false;
                for (Object existing : unique) {
                    if (existing == candidate) {
                        seen = true;
                        break;
                    }
                }
                if (!seen) {
                    unique.add(candidate);
                }
            }
            return unique;
        } catch (RuntimeException unavailableInMinimalFixture) {
            return List.of();
        }
    }

    private void applyWarpFormResizes(final Object source, final List<WarpFormResize> resizes, final boolean useNext) {
        for (WarpFormResize entry : resizes) {
            final float[] target = useNext ? entry.nextPositions() : entry.originalPositions();
            resolver.invoke("cubism.editor-model.warp-form.set-positions", entry.form(), target.clone());
            try {
                resolver.invoke("cubism.editor-model.form.set-updated", entry.form());
            } catch (RuntimeException ignored) {
                // Optional refresh selector in minimal fixtures.
            }
        }
        try {
            resolver.invoke("cubism.editor-model.deformer-source.set-updated-flag", source);
        } catch (RuntimeException ignored) {
            // Optional refresh selector in minimal fixtures.
        }
    }

    /** Bilinearly resamples row-major Warp control coordinates from one grid resolution to another. */
    static float[] resampleWarpPositions(
            final float[] oldPositions, final int oldRows, final int oldCols, final int newRows, final int newCols) {
        final int oldStride = oldCols + 1;
        final int newStride = newCols + 1;
        final float[] out = new float[(newRows + 1) * newStride * 2];
        for (int r = 0; r <= newRows; r++) {
            final double v = (double) r * oldRows / newRows;
            final int r0 = Math.min(oldRows - 1, Math.max(0, (int) Math.floor(v)));
            final double tv = v - r0;
            for (int c = 0; c <= newCols; c++) {
                final double u = (double) c * oldCols / newCols;
                final int c0 = Math.min(oldCols - 1, Math.max(0, (int) Math.floor(u)));
                final double tu = u - c0;
                final int i00 = (r0 * oldStride + c0) * 2;
                final int i10 = (r0 * oldStride + c0 + 1) * 2;
                final int i01 = ((r0 + 1) * oldStride + c0) * 2;
                final int i11 = ((r0 + 1) * oldStride + c0 + 1) * 2;
                final double x0 = oldPositions[i00] * (1.0 - tu) + oldPositions[i10] * tu;
                final double y0 = oldPositions[i00 + 1] * (1.0 - tu) + oldPositions[i10 + 1] * tu;
                final double x1 = oldPositions[i01] * (1.0 - tu) + oldPositions[i11] * tu;
                final double y1 = oldPositions[i01 + 1] * (1.0 - tu) + oldPositions[i11 + 1] * tu;
                final int dst = (r * newStride + c) * 2;
                out[dst] = (float) (x0 * (1.0 - tv) + x1 * tv);
                out[dst + 1] = (float) (y0 * (1.0 - tv) + y1 * tv);
            }
        }
        return out;
    }

    private boolean matchesWarpGrid(
            final Object source,
            final int rows,
            final int columns,
            final boolean quad,
            final List<WarpFormResize> resizes,
            final boolean useNext) {
        if (rows != integer(resolver.invoke("cubism.editor-model.warp-source.row", source), "Editor Warp row count")
                || columns
                        != integer(
                                resolver.invoke("cubism.editor-model.warp-source.col", source),
                                "Editor Warp column count")
                || quad
                        != flag(
                                resolver.invoke("cubism.editor-model.warp-source.quad-transform", source),
                                "Editor Warp quad-transform flag")) {
            return false;
        }
        for (WarpFormResize entry : resizes) {
            final float[] expected = useNext ? entry.nextPositions() : entry.originalPositions();
            if (!java.util.Arrays.equals(
                    expected,
                    floats(
                            resolver.invoke("cubism.editor-model.warp-form.positions", entry.form()),
                            "Editor Warp control points"))) {
                return false;
            }
        }
        return true;
    }

    Optional<dev.turboism.sdk.cubism.model.WarpDeformer.BezierGrid> bezierGrid(Object source, int level) {
        return NativeWarpBezierBridge.read(resolver, source, level);
    }

    void replaceBezierGrid(
            Object modelSource, Object source, dev.turboism.sdk.cubism.model.WarpDeformer.BezierGrid grid) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch(BEZIER_EDIT, () -> {
                replaceBezierGrid(modelSource, source, grid);
                return null;
            });
            return;
        }
        requireWriteAuthorized(Kind.WARP);
        var before = bezierGrid(source, grid.level()).orElseThrow();
        if (before.equals(grid)) return;
        Objects.requireNonNull(authoringCoordinator);
        writeWarpGrid(
                modelSource,
                source,
                Optional.of(NativeWarpBezierBridge.extension(resolver, source, grid.level())
                        .orElseThrow()),
                () -> NativeWarpBezierBridge.update(resolver, source, grid),
                () -> bezierGrid(source, grid.level()).equals(Optional.of(grid)),
                () -> NativeWarpBezierBridge.update(resolver, source, before),
                () -> bezierGrid(source, before.level()).equals(Optional.of(before)));
    }

    private static final String BEZIER_EDIT = "Replace Warp Bezier divisions";
    private static final String EXTENSION_UNDO = "cubism.editor-model.simple-undo.create";

    /** Cubism stores Bezier divisions outside the Warp handler's Undo snapshot. */
    private void writeWarpGrid(
            final Object modelSource,
            final Object source,
            final Optional<Object> extension,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.warp-deformer.replace-grid";
        final String label = extension.isPresent() ? BEZIER_EDIT : "Replace Warp grid";
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism(binding.pluginId(), operationId),
                List.of(new HistoryTarget("WARP_DEFORMER", Optional.of(core.objectId(source)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("grid"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.warp-grid-summary"));
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.WARP, false);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":warp:" + core.objectId(source),
                        label,
                        (edit, transactionLabel) -> {
                            final Object undo;
                            if (extension.isPresent()) {
                                undo = resolver.construct(EXTENSION_UNDO, transactionLabel, extension.get(), null);
                            } else {
                                final Object handler = resolver.invoke(
                                        "cubism.editor-model.parameter-controllable-source.handler", source);
                                undo = resolver.invoke(undoAlias(UndoKind.ALL_EDIT), handler, transactionLabel);
                            }
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("Warp grid Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                        },
                        () -> {
                            mutation.run();
                            update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, source) || restored.getAsBoolean(),
                        EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    void replaceRotationForm(final Object modelSource, final DeformerRef value, final RotationDeformerForm form) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                replaceRotationForm(modelSource, value, form);
                return null;
            });
            return;
        }
        Objects.requireNonNull(form, "form");
        requireWriteAuthorized(Kind.ROTATION);
        final RotationDeformerForm original = core.rotationForm(value.instance());
        if (form.equals(original)) return;
        final Object current = core.deformerForm(value.instance());
        if (authoringCoordinator == null
                || !resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            write(
                    Kind.ROTATION,
                    modelSource,
                    value.source(),
                    "Replace Rotation form",
                    () -> {
                        try {
                            setRotationForm(current, form);
                        } catch (RuntimeException failure) {
                            compensate(
                                    "Rotation form",
                                    failure,
                                    () -> setRotationForm(current, original),
                                    () -> original.equals(core.rotationForm(value.instance())));
                        }
                    },
                    () -> form.equals(core.rotationForm(value.instance())));
            return;
        }
        writeRotationForm(
                modelSource,
                value.source(),
                () -> setRotationForm(current, form),
                () -> form.equals(core.rotationForm(value.instance())),
                () -> setRotationForm(current, original),
                () -> original.equals(core.rotationForm(value.instance())));
    }

    private void writeRotationForm(
            final Object modelSource,
            final Object source,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.rotation-deformer.replace-form";
        final String label = "Replace Rotation form";
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism(binding.pluginId(), operationId),
                List.of(new HistoryTarget("ROTATION_DEFORMER", Optional.of(core.objectId(source)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("form"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.rotation-form-summary"));
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.ROTATION, false);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":rotation:" + core.objectId(source),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", source);
                            final Object undo =
                                    resolver.invoke(undoAlias(UndoKind.ALL_EDIT), handler, transactionLabel);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("Rotation form Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                        },
                        () -> {
                            mutation.run();
                            update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, source) || restored.getAsBoolean(),
                        EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    private void setRotationForm(final Object current, final RotationDeformerForm form) {
        resolver.invoke("cubism.editor-model.rotation-form.set-angle", current, Float.valueOf(form.angle()));
        resolver.invoke("cubism.editor-model.rotation-form.set-origin-x", current, Float.valueOf(form.originX()));
        resolver.invoke("cubism.editor-model.rotation-form.set-origin-y", current, Float.valueOf(form.originY()));
        resolver.invoke("cubism.editor-model.rotation-form.set-scale", current, Float.valueOf(form.scale()));
        resolver.invoke("cubism.editor-model.rotation-form.set-reflect-x", current, Boolean.valueOf(form.reflectedX()));
        resolver.invoke("cubism.editor-model.rotation-form.set-reflect-y", current, Boolean.valueOf(form.reflectedY()));
    }

    private static void compensate(
            final String label,
            final RuntimeException failure,
            final Runnable restore,
            final java.util.function.BooleanSupplier restored) {
        try {
            restore.run();
            if (!restored.getAsBoolean()) {
                throw new IllegalStateException(label + " rollback verification failed.");
            }
        } catch (RuntimeException rollbackFailure) {
            final IllegalStateException combined =
                    new IllegalStateException(label + " mutation failed and rollback did not complete.", failure);
            combined.addSuppressed(rollbackFailure);
            throw combined;
        }
        throw failure;
    }

    void write(
            final Kind kind,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                write(kind, modelSource, objectSource, action, mutation, verifyApplied);
                return null;
            });
            return;
        }
        requireWriteAuthorized(kind);
        writeEnvelope(
                UndoKind.ALL_EDIT, kind, modelSource, List.of(objectSource), action, mutation, verifyApplied, false);
    }

    /** Clip-mask batch envelope after the caller's dedicated capability admission. */
    void writeClipMaskBatch(
            final Object modelSource,
            final List<Object> undoSources,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                writeClipMaskBatch(modelSource, undoSources, action, mutation, verifyApplied);
                return null;
            });
            return;
        }
        writeEnvelope(
                UndoKind.ALL_EDIT, Kind.ART_MESH, modelSource, undoSources, action, mutation, verifyApplied, false);
    }

    /** Inspector-write envelope: requires the dedicated inspector capability and mirrors the Inspector undo kinds. */
    private void writeInspector(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        requireInspectorWriteAuthorized();
        writeEnvelope(
                undoKind, Kind.ART_MESH, modelSource, List.of(objectSource), action, mutation, verifyApplied, true);
    }

    void writeArtMeshProperty(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final Object form,
            final String property,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism ArtMesh property write");
        if (authoringCoordinator == null
                || !resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            writeEnvelope(
                    undoKind,
                    Kind.ART_MESH,
                    modelSource,
                    List.of(objectSource),
                    label,
                    mutation,
                    applied,
                    undoKind != UndoKind.ALL_EDIT);
            return;
        }
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.art-mesh.set-" + property;
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final Optional<ArtMeshPropertyCapture> before = ArtMeshPropertyCapture.capture(resolver, form, property);
        final HistoryEntryDetail pending = before.map(value -> value.detail(label, origin, Optional.empty()))
                .orElseGet(() -> new HistoryEntryDetail(
                        label,
                        HistoryAction.DetailLevel.PARTIAL,
                        origin,
                        List.of(new HistoryTarget(
                                "ART_MESH", Optional.of(core.objectId(objectSource)), Optional.empty())),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of(property),
                                Optional.empty(),
                                Optional.empty())),
                        Optional.empty(),
                        Optional.of("history.capture.before-unavailable")));
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.ART_MESH, undoKind != UndoKind.ALL_EDIT);
        };
        // Stored batches support immediate source readback. Instance evaluation stays
        // immediate unless an explicit source-only barrier is active; parent conversions
        // and geometry-changing properties retain their ordinary update path. Draw order
        // is also a stored scalar, including the default form, and may share this barrier.
        // Culling is a stored source flag too: a bulk authoring run sets it on every new
        // object, and evaluating each one would rebuild the whole model per flag.
        final boolean deferPanels = "keyformPositionsBatch".equals(property)
                || "keyformDrawOrdersBatch".equals(property)
                || "keyformValuesBatch".equals(property)
                || "drawOrder".equals(property)
                || "culling".equals(property)
                || (OPACITY_PROPERTY.equals(property) && authoringCoordinator.sourceBatchActive());
        final EnumSet<EditorRefreshRequirement> refreshRequirements = EnumSet.of(EditorRefreshRequirement.MARK_DIRTY);
        if (deferPanels) {
            refreshRequirements.add(EditorRefreshRequirement.PART_PALETTE);
            refreshRequirements.add(EditorRefreshRequirement.CANVAS);
            if (undoKind != UndoKind.ALL_EDIT) refreshRequirements.add(EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                                operationId,
                                binding.modelIdentity() + ":artmesh:" + core.objectId(objectSource),
                                label,
                                (edit, transactionLabel) -> {
                                    final Object handler = resolver.invoke(
                                            "cubism.editor-model.parameter-controllable-source.handler", objectSource);
                                    final Object undo = resolver.invoke(undoAlias(undoKind), handler, transactionLabel);
                                    if (!Boolean.TRUE.equals(resolver.invoke(
                                            "cubism.editor-model.undo.add", edit, undo, Boolean.TRUE))) {
                                        throw new IllegalStateException("Artmesh Undo admission failed");
                                    }
                                    final Object listener = resolver.createFunctionalProxy(
                                            "cubism.editor-model.undo-listener.class", ignored -> {
                                                update.run();
                                                return null;
                                            });
                                    resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                                },
                                () -> {
                                    mutation.run();
                                    if (deferPanels)
                                        authoringCoordinator.evaluateStoredSource(
                                                binding,
                                                modelSource,
                                                () -> resolver.invoke(
                                                        "cubism.editor-model.model-source.update-instances",
                                                        modelSource));
                                    else update.run();
                                },
                                applied,
                                () -> {
                                    compensation.run();
                                    update.run();
                                },
                                () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                        || restored.getAsBoolean(),
                                refreshRequirements,
                                pending)
                        .withCaptureAfter(() -> {
                            if (!binding.equals(authoringBinding.get()))
                                throw new IllegalStateException("Artmesh capture binding changed");
                            return before.map(value -> value.detail(
                                            label, origin, ArtMeshPropertyCapture.capture(resolver, form, property)))
                                    .orElse(pending);
                        }));
    }

    void writeArtPathProperty(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final String property,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism ArtPath property write");
        if (authoringCoordinator == null
                || !resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            writeEnvelope(
                    undoKind,
                    Kind.ART_MESH,
                    modelSource,
                    List.of(objectSource),
                    label,
                    mutation,
                    applied,
                    undoKind != UndoKind.ALL_EDIT);
            return;
        }
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.art-path.set-" + property;
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                origin,
                List.of(new HistoryTarget("ART_PATH", Optional.of(core.objectId(objectSource)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.ART_MESH, undoKind != UndoKind.ALL_EDIT);
        };
        final boolean deferPanels = "keyformValuesBatch".equals(property)
                || "keyformControlPoints".equals(property)
                || "drawOrder".equals(property)
                || (("multiplyColor".equals(property) || "screenColor".equals(property))
                        && authoringCoordinator.sourceBatchActive())
                || (OPACITY_PROPERTY.equals(property) && authoringCoordinator.sourceBatchActive());
        final EnumSet<EditorRefreshRequirement> refreshRequirements = EnumSet.of(EditorRefreshRequirement.MARK_DIRTY);
        if (deferPanels) {
            refreshRequirements.add(EditorRefreshRequirement.PART_PALETTE);
            refreshRequirements.add(EditorRefreshRequirement.CANVAS);
            if (undoKind != UndoKind.ALL_EDIT) refreshRequirements.add(EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":artpath:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", objectSource);
                            final Object undo = resolver.invoke(undoAlias(undoKind), handler, transactionLabel);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("ArtPath Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                        },
                        () -> {
                            mutation.run();
                            if (deferPanels)
                                authoringCoordinator.evaluateStoredSource(
                                        binding,
                                        modelSource,
                                        () -> resolver.invoke(
                                                "cubism.editor-model.model-source.update-instances", modelSource));
                            else update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                || restored.getAsBoolean(),
                        refreshRequirements,
                        detail));
    }

    void writeGlueKeyformProperty(
            final UndoKind undoKind,
            final Object modelSource,
            final Object objectSource,
            final String property,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism Glue keyform property write");
        if (authoringCoordinator == null
                || !resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Stored Glue keyform writes require the authoring transaction coordinator.");
        }
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.glue.set-" + property;
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                origin,
                List.of(new HistoryTarget("GLUE", Optional.of(core.objectId(objectSource)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.ART_MESH, undoKind != UndoKind.ALL_EDIT);
        };
        final boolean deferPanels = "keyformValuesBatch".equals(property)
                || ("intensity".equals(property) && authoringCoordinator.sourceBatchActive());
        final EnumSet<EditorRefreshRequirement> refreshRequirements = EnumSet.of(EditorRefreshRequirement.MARK_DIRTY);
        if (deferPanels) {
            refreshRequirements.add(EditorRefreshRequirement.PART_PALETTE);
            refreshRequirements.add(EditorRefreshRequirement.CANVAS);
            if (undoKind != UndoKind.ALL_EDIT) refreshRequirements.add(EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":glue:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", objectSource);
                            final Object undo = resolver.invoke(undoAlias(undoKind), handler, transactionLabel);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("Glue Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                        },
                        () -> {
                            mutation.run();
                            if (deferPanels)
                                authoringCoordinator.evaluateStoredSource(
                                        binding,
                                        modelSource,
                                        () -> resolver.invoke(
                                                "cubism.editor-model.model-source.update-instances", modelSource));
                            else update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                || restored.getAsBoolean(),
                        refreshRequirements,
                        detail));
    }

    void writeWarpKeyforms(
            final Object modelSource,
            final Object objectSource,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism Warp keyform write");
        if (authoringCoordinator == null)
            throw new UnsupportedOperationException("Warp stored edits require authoring coordinator");
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.warp-deformer.keyforms.set-positions";
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                origin,
                List.of(warpHistoryTarget(objectSource)),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("keyformPositionsBatch"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.warp-keyforms-summary"));
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.WARP, true);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":warp:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", objectSource);
                            final Object undo = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
                                    handler,
                                    transactionLabel);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE)))
                                throw new IllegalStateException("Warp Undo admission failed");
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                        },
                        () -> {
                            mutation.run();
                            update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                || restored.getAsBoolean(),
                        EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    /** Captures an optional history name without imposing a new requirement on geometry writes. */
    private HistoryTarget warpHistoryTarget(final Object source) {
        final Optional<String> id = Optional.of(core.objectId(source));
        try {
            return new HistoryTarget(WARP_HISTORY_TARGET_TYPE, id, core.localObjectName(source));
        } catch (RuntimeException unavailable) {
            return new HistoryTarget(WARP_HISTORY_TARGET_TYPE, id, Optional.empty());
        }
    }

    void writeRotationKeyforms(
            final Object modelSource,
            final Object objectSource,
            final String label,
            final Runnable mutation,
            final BooleanSupplier applied,
            final Runnable compensation,
            final BooleanSupplier restored) {
        EditorHostThread.requireHostThread("Cubism Rotation keyform write");
        if (authoringCoordinator == null)
            throw new UnsupportedOperationException("Rotation stored edits require authoring coordinator");
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final String operationId = "cubism.rotation-deformer.keyforms.set-forms";
        final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), operationId);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                origin,
                List.of(new HistoryTarget(
                        "ROTATION_DEFORMER", Optional.of(core.objectId(objectSource)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("keyformFormsBatch"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.rotation-keyforms-summary"));
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.ROTATION, true);
        };
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":rotation:" + core.objectId(objectSource),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", objectSource);
                            final Object undo = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
                                    handler,
                                    transactionLabel);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE)))
                                throw new IllegalStateException("Rotation Undo admission failed");
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                        },
                        () -> {
                            mutation.run();
                            update.run();
                        },
                        applied,
                        () -> {
                            compensation.run();
                            update.run();
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, objectSource)
                                || restored.getAsBoolean(),
                        EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    private void writeEnvelope(
            final UndoKind undoKind,
            final Kind kind,
            final Object modelSource,
            final List<Object> undoObjectSources,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied,
            final boolean inspectorRefresh) {
        EditorHostThread.requireHostThread("Cubism object write");
        core.invalidateReadSnapshot();
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object document = resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        final String sourceId = core.objectId(undoObjectSources.get(0));
        final long trace = EditorObjectValidationTrace.begin(kind.label, action, sourceId, document, modelSource);
        final EnumSet<EditorRefreshRequirement> refreshRequirements = EnumSet.of(
                EditorRefreshRequirement.MODEL_INSTANCES,
                kind == Kind.ART_MESH
                        ? EditorRefreshRequirement.PART_PALETTE
                        : EditorRefreshRequirement.DEFORMER_PALETTE,
                EditorRefreshRequirement.CANVAS,
                EditorRefreshRequirement.MARK_DIRTY);
        if (inspectorRefresh) {
            refreshRequirements.add(EditorRefreshRequirement.DEFORMER_PALETTE);
        }
        EditorObjectValidationTrace.event(trace, "edit-begin", kind.label, action, sourceId, document, modelSource, "");
        boolean completed = false;
        try {
            authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                    .subject("object:" + sourceId + ":" + action)
                    .refusalLabel(action)
                    .admit((edit, transactionLabel) -> {
                        Object objectUndo = null;
                        for (Object undoObjectSource : undoObjectSources) {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", undoObjectSource);
                            if (!resolver.isInstance(
                                    "cubism.editor-model.parameter-controllable-handler.class", handler)) {
                                throw unavailable("Editor object Undo handler is unavailable.");
                            }
                            objectUndo = resolver.invoke(undoAlias(undoKind), handler, action);
                            EditorAuthoringWrite.requireUndoAccepted(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, objectUndo, Boolean.TRUE),
                                    "Editor object");
                            EditorObjectValidationTrace.event(
                                    trace,
                                    "undo-admitted",
                                    kind.label,
                                    action,
                                    core.objectId(undoObjectSource),
                                    document,
                                    modelSource,
                                    "accepted=true kind=" + undoKind.name());
                        }
                        final Object observed = objectUndo;
                        final Object listener =
                                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                                    refresh(app, kind, inspectorRefresh);
                                    return null;
                                });
                        // The refresh listener rides the last admitted snapshot; the whole edit session
                        // undoes as one step.
                        resolver.invoke("cubism.editor-model.undo.add-listener", observed, listener);
                    })
                    .mutate(() -> {
                        mutation.run();
                        EditorObjectValidationTrace.event(
                                trace,
                                "mutation",
                                kind.label,
                                action,
                                sourceId,
                                document,
                                modelSource,
                                "completed=true");
                    })
                    .verifyApplied(verifyApplied)
                    .refresh(refreshRequirements)
                    .build());
            // The coordinator refreshes the palettes and marks the document dirty once for the root.
            EditorObjectValidationTrace.event(
                    trace, "refresh", kind.label, action, sourceId, document, modelSource, "palette=true canvas=true");
            EditorObjectValidationTrace.event(
                    trace, "dirty", kind.label, action, sourceId, document, modelSource, "marked=true");
            completed = true;
        } finally {
            EditorObjectValidationTrace.event(
                    trace,
                    "edit-end",
                    kind.label,
                    action,
                    sourceId,
                    document,
                    modelSource,
                    "completed=" + completed + " aborted=" + !completed);
        }
    }

    private static String undoAlias(final UndoKind kind) {
        return switch (kind) {
            case ALL_EDIT -> "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit";
            case BASIC_SETTING -> "cubism.editor-model.parameter-controllable-handler.create-undo-for-basic-setting";
            case KEYFORM_EDIT -> "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit";
        };
    }

    private void refresh(final Object app, final Kind kind) {
        refresh(app, kind, false);
    }

    void refresh(final Object app, final Kind kind, final boolean inspector) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke(
                kind == Kind.ART_MESH
                        ? "cubism.editor-model.complete-pack.update-part-palette"
                        : "cubism.editor-model.complete-pack.update-deformer-palette",
                completePack,
                Boolean.TRUE);
        if (inspector) {
            resolver.invoke("cubism.editor-model.complete-pack.update-deformer-palette", completePack, Boolean.TRUE);
        }
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    void setSourceFlag(
            final Kind kind,
            final Object modelSource,
            final Object objectSource,
            final String readAlias,
            final String writeAlias,
            final boolean value,
            final String action) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setSourceFlag(kind, modelSource, objectSource, readAlias, writeAlias, value, action);
                return null;
            });
            return;
        }
        requireWriteAuthorized(kind);
        if (core.sourceFlag(readAlias, objectSource, action) == value) return;
        write(
                kind,
                modelSource,
                objectSource,
                action,
                () -> resolver.invoke(writeAlias, objectSource, Boolean.valueOf(value)),
                () -> core.sourceFlag(readAlias, objectSource, action) == value);
    }

    void setOpacity(
            final Kind kind,
            final Object modelSource,
            final Object objectSource,
            final Object form,
            final String readAlias,
            final String writeAlias,
            final float value,
            final String action) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setOpacity(kind, modelSource, objectSource, form, readAlias, writeAlias, value, action);
                return null;
            });
            return;
        }
        if (!Float.isFinite(value)) throw new IllegalArgumentException("opacity must be finite");
        requireWriteAuthorized(kind);
        final float original = number(resolver.invoke(readAlias, form), action);
        if (Float.compare(original, value) == 0) return;
        if (kind == Kind.ART_MESH) {
            writeArtMeshProperty(
                    UndoKind.ALL_EDIT,
                    modelSource,
                    objectSource,
                    form,
                    OPACITY_PROPERTY,
                    action,
                    () -> resolver.invoke(writeAlias, form, Float.valueOf(value)),
                    () -> Float.compare(number(resolver.invoke(readAlias, form), action), value) == 0,
                    () -> resolver.invoke(writeAlias, form, Float.valueOf(original)),
                    () -> Float.compare(number(resolver.invoke(readAlias, form), action), original) == 0);
        } else {
            write(
                    kind,
                    modelSource,
                    objectSource,
                    action,
                    () -> resolver.invoke(writeAlias, form, Float.valueOf(value)),
                    () -> Float.compare(number(resolver.invoke(readAlias, form), action), value) == 0);
        }
    }

    private static final java.util.regex.Pattern ID_FORBIDDEN_START = java.util.regex.Pattern.compile("^[0-9]");

    private static final java.util.regex.Pattern ID_ALLOWED = java.util.regex.Pattern.compile("^[0-9a-zA-Z_@]+$");

    private static final int ID_MAX_LENGTH = 64;

    private static final int TARGET_VERSION_SDK40 = 400_000;

    private static final int TARGET_VERSION_SDK42 = 4_020_000;

    private int targetVersionNumber(final Object modelSource) {
        final Object version = resolver.invoke("cubism.editor-model.model-source.target-version", modelSource);
        return integer(
                resolver.invoke("cubism.editor-model.target-version.number", version), "Editor model target version");
    }

    void setId(final Object modelSource, final Object objectSource, final String id) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setId(modelSource, objectSource, id);
                return null;
            });
            return;
        }
        if (id == null) throw new IllegalArgumentException("id must not be null");
        final String current = core.objectId(objectSource);
        if (id.equals(current)) return;
        if (id.trim().isEmpty()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (ID_FORBIDDEN_START.matcher(id).find()
                || !ID_ALLOWED.matcher(id).matches()
                || id.length() >= ID_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "id must not start with a digit, must match [0-9a-zA-Z_@]+, and must be shorter than 64"
                            + " characters");
        }
        final Object modelHandler = resolver.invoke("cubism.editor-model.model-source.handler", modelSource);
        final Object idMap = resolver.invoke("cubism.editor-model.model-handler.id-map", modelHandler);
        final Object duplicate = resolver.invoke("cubism.editor-model.id-map.contains", idMap, id);
        if (duplicate instanceof Boolean used && used) {
            throw new IllegalArgumentException("id is already used by another model object: " + id);
        }
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh ID",
                () -> {
                    final Object drawableId = resolver.construct("cubism.editor-model.drawable-id.create", id);
                    resolver.invoke("cubism.editor-model.drawable-source.set-id", objectSource, drawableId);
                    resolver.invokeStatic(
                            "cubism.editor-model.model-source.verify",
                            modelSource,
                            Boolean.TRUE,
                            null,
                            Integer.valueOf(2),
                            null);
                    final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
                    final Object completePack =
                            resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
                    final Object updateManager =
                            resolver.invoke("cubism.editor-model.complete-pack.update-manager", completePack);
                    resolver.invoke("cubism.editor-model.update-manager.update-part", updateManager, Boolean.TRUE);
                    resolver.invoke("cubism.editor-model.update-manager.update-deformer", updateManager, Boolean.TRUE);
                },
                () -> id.equals(core.objectId(objectSource)));
    }

    void setTargetDeformer(
            final String identity,
            final Object modelSource,
            final Object model,
            final ObjectRef current,
            final Optional<DeformerId> targetDeformer) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setTargetDeformer(identity, modelSource, model, current, targetDeformer);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final Object target;
        final Object targetSource;
        if (targetDeformer.isPresent()) {
            final DeformerId targetId = targetDeformer.get();
            final Object source = core.deformerSourceById(identity, modelSource, model, targetId);
            if (source == null) {
                throw new NoSuchElementException("No Editor Deformer has id " + targetId.value());
            }
            targetSource = source;
            target = resolver.construct("cubism.editor-model.deformer-id.create", targetId.value());
        } else {
            targetSource = null;
            target = null;
        }
        if (authoringCoordinator != null
                && resolver.authorizesFeature(
                        "adapter.editor-model.readwrite",
                        "cubism.editor-history.read",
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
            if (EditorArtMeshParentSnapshot.available(resolver)) {
                setTargetDeformerCooperatively(modelSource, model, current.source(), target, targetSource);
                return;
            }
            if (targetDeformer.isPresent()
                    && hierarchyEditAccess != null
                    && hierarchyEditAccess.relationCaptureAvailable()) {
                hierarchyEditAccess.setParent(
                        identity, modelSource, model, current.source(), targetSource, true, -1, "ArtMesh");
                return;
            }
            if (authoringCoordinator.ambientScopeActive()) {
                throw new UnsupportedOperationException("ArtMesh parent conversion cannot join this verified root");
            }
        }
        if (targetDeformer.isPresent()
                && hierarchyEditAccess != null
                && hierarchyEditAccess.relationCaptureAvailable()) {
            hierarchyEditAccess.setParent(
                    identity, modelSource, model, current.source(), targetSource, true, -1, "ArtMesh");
            return;
        }
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        authoringWriter.apply(EditorAuthoringWrite.of(
                        "cubism.art-mesh.set-target-deformer", "Set ArtMesh target Deformer")
                .subject("art-mesh:" + core.objectId(current.source()) + ":target-deformer")
                .refusalLabel("ArtMesh.setTargetDeformer")
                .admit((edit, transactionLabel) -> {
                    final Object handler = resolver.invoke(
                            "cubism.editor-model.parameter-controllable-source.handler", current.source());
                    if (!resolver.isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
                        throw unavailable("Editor object Undo handler is unavailable.");
                    }
                    // Construct-and-redo: the factory applies the retarget and returns the Undo.
                    final Object changeUndo;
                    if (target == null) {
                        final Object companion =
                                resolver.readStaticField("cubism.editor-model.deformer-guid.companion");
                        final Object rootGuid = resolver.invoke("cubism.editor-model.deformer-guid.root", companion);
                        changeUndo = resolver.invoke(
                                "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                                handler,
                                model,
                                rootGuid,
                                Boolean.FALSE);
                    } else {
                        changeUndo = resolver.invoke(
                                "cubism.editor-model.parameter-controllable-handler.change-target-deformer",
                                handler,
                                model,
                                target);
                    }
                    EditorAuthoringWrite.requireUndoAccepted(
                            resolver.invoke("cubism.editor-model.undo.add", edit, changeUndo, Boolean.TRUE),
                            "target Deformer");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                                refresh(app, Kind.ART_MESH, true);
                                return null;
                            });
                    resolver.invoke("cubism.editor-model.undo.add-listener", changeUndo, listener);
                })
                .mutate(() -> {})
                .verifyApplied(() -> resolver.invoke(
                                "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                                current.source())
                        == targetSource)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private void setTargetDeformerCooperatively(
            final Object modelSource,
            final Object model,
            final Object source,
            final Object target,
            final Object targetSource) {
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final var before = new EditorArtMeshParentSnapshot(resolver, new ArtMeshId(core.objectId(source)), source);
        final String operationId = "cubism.art-mesh.set-target-deformer";
        final String label = "Set ArtMesh target Deformer";
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Runnable update = () -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, Kind.ART_MESH, true);
        };
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism(binding.pluginId(), operationId),
                List.of(new HistoryTarget("ART_MESH", Optional.of(core.objectId(source)), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("targetDeformer"),
                        Optional.empty(),
                        Optional.empty())),
                Optional.empty(),
                Optional.of("history.capture.parent-summary"));
        authoringCoordinator.mutate(
                binding,
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":artmesh:" + core.objectId(source),
                        label,
                        (edit, transactionLabel) -> {
                            final Object handler = resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.handler", source);
                            if (!resolver.isInstance(
                                    "cubism.editor-model.parameter-controllable-handler.class", handler)) {
                                throw unavailable("Editor object Undo handler is unavailable.");
                            }
                            // These factories eagerly mutate parent and local coordinates. The
                            // coordinator registers compensation before admission, including when
                            // undo.add rejects.
                            final Object undo = target == null
                                    ? resolver.invoke(
                                            "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                                            handler,
                                            model,
                                            resolver.invoke(
                                                    "cubism.editor-model.deformer-guid.root",
                                                    resolver.readStaticField(
                                                            "cubism.editor-model.deformer-guid.companion")),
                                            Boolean.FALSE)
                                    : resolver.invoke(
                                            "cubism.editor-model.parameter-controllable-handler.change-target-deformer",
                                            handler,
                                            model,
                                            target);
                            if (!Boolean.TRUE.equals(
                                    resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE))) {
                                throw new IllegalStateException("ArtMesh parent Undo admission failed");
                            }
                            final Object listener = resolver.createFunctionalProxy(
                                    "cubism.editor-model.undo-listener.class", ignored -> {
                                        update.run();
                                        return null;
                                    });
                            resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
                        },
                        // Parent conversion needs current native instances for the next
                        // write/readback. Palettes and repaint can wait for the root commit.
                        () -> resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource),
                        () -> before.applied(targetSource),
                        () -> {
                            if (!authoringCoordinator.isCreatedTargetRestored(binding, source)) {
                                before.restore();
                                update.run();
                            }
                        },
                        () -> authoringCoordinator.isCreatedTargetRestored(binding, source) || before.restored(),
                        EnumSet.of(
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.DEFORMER_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY),
                        detail));
    }

    void setClippingMaskIds(
            final String identity,
            final Object modelSource,
            final Object model,
            final ObjectRef current,
            final List<ArtMeshId> maskIds) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setClippingMaskIds(identity, modelSource, model, current, maskIds);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final ArrayList<Object> resolved = new ArrayList<>(maskIds.size());
        for (ArtMeshId maskId : maskIds) {
            if (maskId == null) throw new IllegalArgumentException("mask IDs must not contain null");
            final Object object =
                    resolver.invoke("cubism.editor-model.model-source.get-object", modelSource, maskId.value());
            if (object == null
                    || !resolver.isInstance(
                            "cubism.editor-model.drawable-guid.class",
                            resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", object))) {
                throw new IllegalArgumentException(
                        "clipping mask ID does not resolve to a Drawable: " + maskId.value());
            }
            resolved.add(resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", object));
        }
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                current.source(),
                "Set ArtMesh clipping masks",
                () -> {
                    final Object clipList =
                            resolver.invoke("cubism.editor-model.art-mesh-source.clip-guid-list", current.source());
                    resolver.invoke("cubism.editor-model.id-list.clear", clipList);
                    if (!resolved.isEmpty()) {
                        resolver.invoke("cubism.editor-model.id-list.add-all", clipList, resolved);
                    }
                },
                () -> {
                    final Object clipList =
                            resolver.invoke("cubism.editor-model.art-mesh-source.clip-guid-list", current.source());
                    if (!(clipList instanceof List<?> actual) || actual.size() != resolved.size()) {
                        return false;
                    }
                    for (int i = 0; i < resolved.size(); i++) {
                        if (!Objects.equals(actual.get(i), resolved.get(i))) {
                            return false;
                        }
                    }
                    return true;
                });
    }

    void setInvertedMask(final Object modelSource, final Object objectSource, final boolean value) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setInvertedMask(modelSource, objectSource, value);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        if (core.sourceFlag(
                        "cubism.editor-model.art-mesh-source.inverted-mask",
                        objectSource,
                        "ArtMesh inverted-mask state")
                == value) {
            return;
        }
        if (value && targetVersionNumber(modelSource) < TARGET_VERSION_SDK40) {
            throw new UnsupportedOperationException(
                    "Inverted clipping masks require a Cubism 4.0+ model target (CUB3-2528).");
        }
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh inverted mask",
                () -> resolver.invoke(
                        "cubism.editor-model.art-mesh-source.set-invert-clipping-mask",
                        objectSource,
                        Boolean.valueOf(value)),
                () -> core.sourceFlag(
                                "cubism.editor-model.art-mesh-source.inverted-mask",
                                objectSource,
                                "ArtMesh inverted-mask state")
                        == value);
    }

    void setDrawOrder(final Object modelSource, final Object objectSource, final Object form, final int value) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setDrawOrder(modelSource, objectSource, form, value);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final int clamped = Math.max(0, Math.min(1000, value));
        final int original =
                integer(resolver.invoke("cubism.editor-model.drawable-form.draw-order", form), "draw order");
        if (original == clamped) return;
        writeArtMeshProperty(
                UndoKind.KEYFORM_EDIT,
                modelSource,
                objectSource,
                form,
                "drawOrder",
                "Set ArtMesh draw order",
                () -> resolver.invoke(
                        "cubism.editor-model.drawable-form.set-draw-order", form, Integer.valueOf(clamped)),
                () -> integer(resolver.invoke("cubism.editor-model.drawable-form.draw-order", form), "draw order")
                        == clamped,
                () -> resolver.invoke(
                        "cubism.editor-model.drawable-form.set-draw-order", form, Integer.valueOf(original)),
                () -> integer(resolver.invoke("cubism.editor-model.drawable-form.draw-order", form), "draw order")
                        == original);
    }

    record DrawOrderShiftTarget(Object objectSource, Object form, int originalDrawOrder, int targetDrawOrder) {}

    void shiftDrawOrders(final Object modelSource, final List<DrawOrderShiftTarget> targets) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism shift draw orders", () -> {
                shiftDrawOrders(modelSource, targets);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final java.util.ArrayList<DrawOrderShiftTarget> changed = new java.util.ArrayList<>();
        final java.util.ArrayList<Object> undoSources = new java.util.ArrayList<>();
        for (final DrawOrderShiftTarget target : targets) {
            if (target.originalDrawOrder() != target.targetDrawOrder()) {
                changed.add(target);
                undoSources.add(target.objectSource());
            }
        }
        if (changed.isEmpty()) {
            return;
        }
        writeEnvelope(
                UndoKind.KEYFORM_EDIT,
                Kind.ART_MESH,
                modelSource,
                undoSources,
                "Shift ArtMesh draw orders",
                () -> {
                    try {
                        for (final DrawOrderShiftTarget target : changed) {
                            resolver.invoke(
                                    "cubism.editor-model.drawable-form.set-draw-order",
                                    target.form(),
                                    Integer.valueOf(target.targetDrawOrder()));
                        }
                    } catch (RuntimeException failure) {
                        compensate(
                                "ArtMesh batch draw order",
                                failure,
                                () -> {
                                    for (final DrawOrderShiftTarget target : changed) {
                                        resolver.invoke(
                                                "cubism.editor-model.drawable-form.set-draw-order",
                                                target.form(),
                                                Integer.valueOf(target.originalDrawOrder()));
                                    }
                                },
                                () -> {
                                    for (final DrawOrderShiftTarget target : changed) {
                                        if (integer(
                                                        resolver.invoke(
                                                                "cubism.editor-model.drawable-form.draw-order",
                                                                target.form()),
                                                        "draw order")
                                                != target.originalDrawOrder()) {
                                            return false;
                                        }
                                    }
                                    return true;
                                });
                    }
                },
                () -> {
                    for (final DrawOrderShiftTarget target : changed) {
                        if (integer(
                                        resolver.invoke("cubism.editor-model.drawable-form.draw-order", target.form()),
                                        "draw order")
                                != target.targetDrawOrder()) {
                            return false;
                        }
                    }
                    return true;
                },
                true);
    }

    void setColor(
            final Object modelSource,
            final Object objectSource,
            final Object form,
            final String colorAlias,
            final Color color,
            final String action) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setColor(modelSource, objectSource, form, colorAlias, color, action);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        if (targetVersionNumber(modelSource) < TARGET_VERSION_SDK42) {
            throw new UnsupportedOperationException(
                    action + " requires a Cubism 4.2+ model target (CUB3-3264/CUB3-3265).");
        }
        final Object hostColor = resolver.invoke(colorAlias, form);
        if (hostColor == null) {
            throw unavailable("Editor drawable color is unavailable.");
        }
        if (equalsColor(hostColor, color)) return;
        final Color original = core.readColor(hostColor);
        final String property =
                colorAlias.equals("cubism.editor-model.drawable-form.multiply-color") ? "multiplyColor" : "screenColor";
        writeArtMeshProperty(
                UndoKind.KEYFORM_EDIT,
                modelSource,
                objectSource,
                form,
                property,
                action,
                () -> setCapturedHostColor(hostColor, color),
                () -> equalsColor(hostColor, color),
                () -> setCapturedHostColor(hostColor, original),
                () -> equalsColor(hostColor, original));
    }

    private void setCapturedHostColor(final Object hostColor, final Color color) {
        resolver.invoke("cubism.editor-model.float-color.set-red", hostColor, Float.valueOf(color.red()));
        resolver.invoke("cubism.editor-model.float-color.set-green", hostColor, Float.valueOf(color.green()));
        resolver.invoke("cubism.editor-model.float-color.set-blue", hostColor, Float.valueOf(color.blue()));
        resolver.invoke("cubism.editor-model.float-color.set-alpha", hostColor, Float.valueOf(color.alpha()));
    }

    private boolean equalsColor(final Object hostColor, final Color color) {
        final float red =
                number(resolver.invoke("cubism.editor-model.float-color.red", hostColor), "ArtMesh color red");
        final float green =
                number(resolver.invoke("cubism.editor-model.float-color.green", hostColor), "ArtMesh color green");
        final float blue =
                number(resolver.invoke("cubism.editor-model.float-color.blue", hostColor), "ArtMesh color blue");
        final float alpha =
                number(resolver.invoke("cubism.editor-model.float-color.alpha", hostColor), "ArtMesh color alpha");
        return Float.compare(red, color.red()) == 0
                && Float.compare(green, color.green()) == 0
                && Float.compare(blue, color.blue()) == 0
                && Float.compare(alpha, color.alpha()) == 0;
    }

    void setColorComposition(final Object modelSource, final Object objectSource, final ColorComposition composition) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setColorComposition(modelSource, objectSource, composition);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final Object hostValue =
                hostEnumValue("cubism.editor-model.color-composition.values", "Color composition", composition.name());
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh color composition",
                () -> resolver.invoke(
                        "cubism.editor-model.art-mesh-source.set-color-composition", objectSource, hostValue),
                () -> resolver.invoke("cubism.editor-model.art-mesh-source.color-composition", objectSource)
                        == hostValue);
    }

    void setAlphaComposition(final Object modelSource, final Object objectSource, final AlphaComposition composition) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setAlphaComposition(modelSource, objectSource, composition);
                return null;
            });
            return;
        }
        if (!supportsAlphaComposition()) {
            throw new UnsupportedOperationException(
                    "ArtMesh alpha composition is unavailable on this Cubism host (its verified record carries no"
                            + " AlphaComposition member family).");
        }
        requireInspectorWriteAuthorized();
        final Object hostValue =
                hostEnumValue("cubism.editor-model.alpha-composition.values", "Alpha composition", composition.name());
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh alpha composition",
                () -> resolver.invoke(
                        "cubism.editor-model.art-mesh-source.set-alpha-composition", objectSource, hostValue),
                () -> resolver.invoke("cubism.editor-model.art-mesh-source.alpha-composition", objectSource)
                        == hostValue);
    }

    private Object hostEnumValue(final String valuesAlias, final String label, final String name) {
        final Object values = resolver.invokeStatic(valuesAlias);
        if (!(values instanceof Object[] hostValues)) {
            throw unavailable("Editor " + label + " host values are unavailable.");
        }
        for (Object hostValue : hostValues) {
            if (hostValue instanceof Enum<?> mode && name.equals(mode.name())) {
                return hostValue;
            }
        }
        throw new UnsupportedOperationException(label + " " + name + " is not supported by this Cubism host.");
    }

    void setCulling(final Object modelSource, final Object objectSource, final Object artMesh, final boolean value) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setCulling(modelSource, objectSource, artMesh, value);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        final boolean original =
                core.sourceFlag("cubism.editor-model.art-mesh-source.culling", objectSource, "ArtMesh culling state");
        if (original == value) {
            return;
        }
        writeArtMeshProperty(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                objectSource,
                "culling",
                "Set ArtMesh culling",
                () -> {
                    resolver.invoke(
                            "cubism.editor-model.art-mesh-source.set-culling", objectSource, Boolean.valueOf(value));
                    resolver.invoke("cubism.editor-model.art-mesh.setup-shader", artMesh, new Object[] {null});
                },
                () -> core.sourceFlag(
                                "cubism.editor-model.art-mesh-source.culling", objectSource, "ArtMesh culling state")
                        == value,
                () -> {
                    resolver.invoke(
                            "cubism.editor-model.art-mesh-source.set-culling", objectSource, Boolean.valueOf(original));
                    resolver.invoke("cubism.editor-model.art-mesh.setup-shader", artMesh, new Object[] {null});
                },
                () -> (authoringCoordinator != null
                                && authoringBinding.get() != null
                                && authoringCoordinator.isCreatedTargetRestored(authoringBinding.get(), objectSource))
                        || core.sourceFlag(
                                        "cubism.editor-model.art-mesh-source.culling",
                                        objectSource,
                                        "ArtMesh culling state")
                                == original);
    }

    void setUserData(final Object modelSource, final Object objectSource, final String userData) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism object write", () -> {
                setUserData(modelSource, objectSource, userData);
                return null;
            });
            return;
        }
        requireInspectorWriteAuthorized();
        if (userData == null) throw new IllegalArgumentException("userData must not be null");
        writeInspector(
                UndoKind.BASIC_SETTING,
                modelSource,
                objectSource,
                "Set ArtMesh user data",
                () -> resolver.invoke("cubism.editor-model.art-mesh-source.set-user-data", objectSource, userData),
                () -> userData.equals(resolver.invoke("cubism.editor-model.art-mesh-source.user-data", objectSource)));
    }
}
