package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.mesh.NativeArtMeshTopologyWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorInspectorDrawableWriteNoAlphaCompositionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorInspectorDrawableWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Exact-version Editor write envelopes and Inspector property writes behind {@code EditorObjectReadAccess}. */
public final class EditorObjectWriteAccess extends EditorObjectGeometryWriteSupport {

    static final String OPERATION_ID = "cubism.object.write-envelope";

    /**
     * Creates a new editor object write access instance.
     *
     * @param resolver resolver
     * @param core core
     * @param hierarchyEditAccess hierarchy edit access
     * @param authoringCoordinator authoring coordinator
     * @param authoringBinding authoring binding
     * @param authoringWriter authoring writer
     */
    public EditorObjectWriteAccess(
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

    @Override
    public void requireWriteAuthorized(final Kind kind) {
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

    /**
     * Returns whether this host's verified record carries the ArtMesh alpha-composition members.
     *
     * <p>The marker is read from the record rather than from a version prefix, so a successor
     * reviewed generation keeps the full contract instead of falling back to the reduced
     * pre-alpha-composition form.</p>
     *
     * @return {@code true} only when both ArtMesh alpha-composition members are verified
     */
    @Override
    boolean supportsAlphaComposition() {
        return resolver.authorizesFeature(
                EditorInspectorDrawableWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorInspectorDrawableWriteSelectorContract.CAPABILITY_ID,
                ART_MESH_ALPHA_COMPOSITION_ALIASES);
    }

    @Override
    void requireInspectorWriteAuthorized() {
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

    /**
     * Performs replace art mesh geometry on the active editor adapter.
     *
     * @param modelSource model source
     * @param value value
     * @param geometry geometry
     */
    public void replaceArtMeshGeometry(
            final Object modelSource, final ObjectRef value, final ArtMeshGeometry geometry) {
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

    @Override
    public boolean autoGenerateArtMesh(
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

    /**
     * Performs set art mesh smoothing on the active editor adapter.
     *
     * @param modelSource model source
     * @param value value
     * @param settings settings
     */
    public void setArtMeshSmoothing(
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

    /**
     * Performs set art mesh mesh locked on the active editor adapter.
     *
     * @param modelSource model source
     * @param value value
     * @param locked locked
     */
    public void setArtMeshMeshLocked(final Object modelSource, final ObjectRef value, final boolean locked) {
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

    /**
     * Performs set art mesh stored auto mesh options on the active editor adapter.
     *
     * @param modelSource model source
     * @param value value
     * @param options options
     */
    public void setArtMeshStoredAutoMeshOptions(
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

    /**
     * Performs resize art mesh with scale on the active editor adapter.
     *
     * @param modelSource model source
     * @param value value
     * @param scaleX scale x
     * @param scaleY scale y
     * @param anchor anchor
     */
    public void resizeArtMeshWithScale(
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

    /**
     * Performs reset art mesh on the active editor adapter.
     *
     * @param modelSource model source
     * @param value value
     * @return reset art mesh result
     */
    public boolean resetArtMesh(final Object modelSource, final ObjectRef value) {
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

    /**
     * Performs set target deformer on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param current current
     * @param targetDeformer target deformer
     */
    public void setTargetDeformer(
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

    @Override
    void writeEnvelope(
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
}
