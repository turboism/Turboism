package dev.turboism.plugin.modelimport3d.generator;

import dev.turboism.plugin.modelimport3d.model.ModelObjectNames;
import dev.turboism.plugin.modelimport3d.model.ModelPreset;
import dev.turboism.plugin.modelimport3d.model.SurfaceImportRequest;
import dev.turboism.plugin.modelimport3d.planner.ModelTextureAtlasPlanner;
import dev.turboism.plugin.modelimport3d.planner.NativeCharacterPlan;
import dev.turboism.plugin.modelimport3d.planner.NativeCharacterVisibility;
import dev.turboism.plugin.modelimport3d.planner.NativeMaterialPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceBaseColorPlan;
import dev.turboism.plugin.modelimport3d.viewer.GlbViewerLoader;
import dev.turboism.plugin.modelimport3d.viewer.ViewerScene;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

/** Complete default-pose GLB import. The caller owns the document transaction. */
public final class NativeModelImport {
    /** Max bytes value. */
    public static final int MAX_BYTES = 128 * 1024 * 1024;

    private NativeModelImport() {}

    /** Prepared for 3D model import. */
    public record Prepared(
            NativeCharacterPlan.Plan geometry,
            NativeMaterialPlan materials,
            NativeControlWarpPlan.Plan controls,
            boolean faceColors) {
        /**
         * Creates a new {@code Prepared} instance.
         *
         * @param geometry the geometry
         * @param materials the materials
         * @param controls the controls
         */
        public Prepared(
                NativeCharacterPlan.Plan geometry, NativeMaterialPlan materials, NativeControlWarpPlan.Plan controls) {
            this(geometry, materials, controls, false);
        }
    }

    /**
     * Returns or handles is glb.
     *
     * @param bytes the bytes
     * @return the is glb result
     */
    public static boolean isGlb(byte[] bytes) {
        return bytes != null
                && bytes.length >= 4
                && bytes[0] == 'g'
                && bytes[1] == 'l'
                && bytes[2] == 'T'
                && bytes[3] == 'F';
    }

    /**
     * Returns or handles prepare preset.
     *
     * @param preset the preset
     * @param request the request
     * @param cancelled the cancelled
     * @return the prepare preset result
     * @throws IOException if reading the preset or encoding textures fails
     */
    public static Prepared preparePreset(ModelPreset preset, SurfaceImportRequest request, BooleanSupplier cancelled)
            throws IOException {
        byte[] bytes = preset.read();
        if (!isGlb(bytes) || bytes.length > MAX_BYTES)
            throw new IllegalArgumentException("Native character import requires a GLB within 128 MiB");
        var rawScene = GlbViewerLoader.loadWithSourceControls(bytes, cancelled);
        var localizedScene = ModelObjectNames.localizePresetScene(rawScene, preset.id(), request);
        return prepareScene(localizedScene, request, SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL, cancelled);
    }

    /**
     * Returns or handles prepare.
     *
     * @param bytes the bytes
     * @param request the request
     * @param cancelled the cancelled
     * @return the prepare result
     * @throws IOException if decoding model data or encoding textures fails
     */
    public static Prepared prepare(byte[] bytes, SurfaceImportRequest request, BooleanSupplier cancelled)
            throws IOException {
        return prepare(bytes, request, SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL, cancelled);
    }

    /**
     * Returns or handles prepare.
     *
     * @param bytes the bytes
     * @param request the request
     * @param appearance the appearance
     * @param cancelled the cancelled
     * @return the prepare result
     * @throws IOException if decoding model data or encoding textures fails
     */
    public static Prepared prepare(
            byte[] bytes,
            SurfaceImportRequest request,
            SurfaceBaseColorPlan.Appearance appearance,
            BooleanSupplier cancelled)
            throws IOException {
        if (!isGlb(bytes) || bytes.length > MAX_BYTES)
            throw new IllegalArgumentException("Native character import requires a GLB within 128 MiB");
        var scene = GlbViewerLoader.loadWithSourceControls(bytes, cancelled);
        return prepareScene(scene, request, appearance, cancelled);
    }

    private static Prepared prepareScene(
            ViewerScene scene,
            SurfaceImportRequest request,
            SurfaceBaseColorPlan.Appearance appearance,
            BooleanSupplier cancelled) {
        boolean faceColors = appearance == SurfaceBaseColorPlan.Appearance.FACE_COLORS;
        var materials =
                faceColors ? NativeMaterialPlan.faceColors(scene) : NativeMaterialPlan.prepare(scene, cancelled);
        if (cancelled.getAsBoolean()) throw new CancellationException();
        var limits = new java.util.HashMap<Integer, java.util.Set<java.util.List<Integer>>>();
        var fits = new NativeControlWarpPlan.FitCache();
        int visibilityRetries = 0;
        for (int retry = 0; retry < 512; retry++) {
            var candidate = NativeCharacterPlan.prepareCandidate(materials.scene(), request, limits);
            var geometry = candidate.geometry();
            if (cancelled.getAsBoolean()) throw new CancellationException();
            try {
                var controls = NativeControlWarpPlan.prepare(materials.scene(), geometry, fits);
                if (cancelled.getAsBoolean()) throw new CancellationException();
                return new Prepared(candidate.finish(), materials, controls, faceColors);
            } catch (NativeCharacterVisibility.RefinementRequired failure) {
                if (++visibilityRetries > 32)
                    throw new IllegalArgumentException("Native visibility refinement budget exceeded", failure);
                if (!limits.computeIfAbsent(failure.sourceMesh, ignored -> new java.util.HashSet<>())
                        .add(failure.triangles)) throw failure;
            } catch (NativeControlWarpPlan.FitFailure failure) {
                var failures = new ArrayList<NativeControlWarpPlan.FitFailure>();
                failures.add(failure);
                for (var suppressed : failure.getSuppressed())
                    if (suppressed instanceof NativeControlWarpPlan.FitFailure fit) failures.add(fit);
                for (var fit : failures) {
                    if (fit.triangles.size() <= 1) throw fit;
                    limits.computeIfAbsent(fit.sourceMesh, ignored -> new java.util.HashSet<>())
                            .add(fit.triangles);
                }
            }
        }
        throw new IllegalArgumentException("Native control refinement did not converge");
    }

    /**
     * Returns or handles plan atlas.
     *
     * @param prepared the prepared
     * @param pageNames the page names
     * @return the plan atlas result
     */
    public static ModelTextureAtlasPlanner.PlannedAtlas planAtlas(Prepared prepared, IntFunction<String> pageNames) {
        var items = new ArrayList<TextureAtlasLayoutItem>();
        var images = prepared.materials().images();
        for (int i = 0; i < images.size(); i++) {
            var image = images.get(i);
            items.add(new TextureAtlasLayoutItem("native-img-" + i, image.width(), image.height()));
        }
        return ModelTextureAtlasPlanner.plan(items, ModelTextureAtlasPlanner.Options.DEFAULT, pageNames);
    }

    /**
     * Returns or handles assemble.
     *
     * @param model the model
     * @param prepared the prepared
     * @param atlas the atlas
     * @return the assemble result
     */
    public static NativeCharacterAuthoring.Created assemble(
            CubismModel model, Prepared prepared, ModelTextureAtlasPlanner.PlannedAtlas atlas) {
        return assemble(model, prepared, atlas, stage -> {});
    }

    /**
     * Returns or handles assemble.
     *
     * @param model the model
     * @param prepared the prepared
     * @param atlas the atlas
     * @param progress the progress
     * @return the assemble result
     */
    public static NativeCharacterAuthoring.Created assemble(
            CubismModel model,
            Prepared prepared,
            ModelTextureAtlasPlanner.PlannedAtlas atlas,
            java.util.function.Consumer<String> progress) {
        return assemble(model, prepared, atlas, progress, Runnable::run);
    }

    /**
     * Returns or handles assemble.
     *
     * @param model the model
     * @param prepared the prepared
     * @param atlas the atlas
     * @param progress the progress
     * @param sourceBatch the source batch
     * @return the assemble result
     */
    public static NativeCharacterAuthoring.Created assemble(
            CubismModel model,
            Prepared prepared,
            ModelTextureAtlasPlanner.PlannedAtlas atlas,
            java.util.function.Consumer<String> progress,
            java.util.function.Consumer<Runnable> sourceBatch) {
        return assemble(model, prepared, atlas, progress, sourceBatch, (done, count) -> {});
    }

    /**
     * Returns or handles assemble.
     *
     * @param model the model
     * @param prepared the prepared
     * @param atlas the atlas
     * @param progress the progress
     * @param sourceBatch the source batch
     * @param meshProgress the mesh progress
     * @return the assemble result
     */
    public static NativeCharacterAuthoring.Created assemble(
            CubismModel model,
            Prepared prepared,
            ModelTextureAtlasPlanner.PlannedAtlas atlas,
            java.util.function.Consumer<String> progress,
            java.util.function.Consumer<Runnable> sourceBatch,
            java.util.function.ObjIntConsumer<Integer> meshProgress) {
        var parameterGroup = java.util.Optional.of(model.parameterGroups()
                .addGroup(prepared.geometry().request().name())
                .id());
        progress.accept("source-geometry");
        Map<String, ModelImageBinding> sources = new LinkedHashMap<>();
        Map<ArtMeshId, ModelImageBinding> meshes = new LinkedHashMap<>();
        var materials = prepared.materials();
        var request = prepared.geometry().request();
        boolean singleSourceMesh = materials.scene().meshes().size() == 1;
        var finishSourceControls = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        var materialOrdinal = new java.util.concurrent.atomic.AtomicInteger();
        return NativeCharacterAuthoring.assemble(
                model,
                prepared.geometry(),
                (meshId, sourceIndex) -> {
                    int imageIndex = prepared.faceColors()
                            ? materialOrdinal.getAndIncrement()
                                    % materials.images().size()
                            : materials.imageIndexForMesh(sourceIndex);
                    if (imageIndex < 0 || imageIndex >= materials.images().size())
                        throw new IllegalStateException("Native mesh has no material image");
                    String key = "native-img-" + imageIndex;
                    var existing = sources.get(key);
                    var binding = existing == null
                            ? model.textures()
                                    .registerImageAndBind(
                                            materials.images().get(imageIndex).newGrant(), meshId)
                            : model.textures().bindModelImage(existing.modelImageId(), meshId);
                    sources.putIfAbsent(key, binding);
                    meshes.put(meshId, binding);
                },
                sourceIndex -> {
                    var image = materials.imageForMesh(sourceIndex);
                    return new NativeCharacterAuthoring.ImageDimensions(image.width(), image.height());
                },
                sourceIndex -> request.appearanceGroupName(
                        materials.scene().meshes().get(sourceIndex).appearanceGroup(), singleSourceMesh),
                sourceIndex -> request.bodyPartName(
                        materials.scene().meshes().get(sourceIndex).bodyPart()),
                created -> {
                    progress.accept("texture-atlas");
                    ModelTextureAtlasAuthoring.apply(model, created.meshIds(), sources, meshes, atlas);
                    progress.accept("source-controls");
                    java.util.Objects.requireNonNull(finishSourceControls.get(), "source hierarchy not prepared")
                            .run();
                    progress.accept("rotation-interpolation-cache");
                },
                parameterGroup,
                created -> {
                    created.maxNeutralConversionErrorPixels()
                            .ifPresent(error -> progress.accept("neutral-parent-error-pixels " + error));
                    progress.accept("rotation-keyforms");
                },
                NativeControlAuthoring.rotationLocalizer(prepared.controls()),
                sourceBatch,
                hierarchy -> {
                    progress.accept("source-control-hierarchy");
                    var controls = NativeControlAuthoring.prepareHierarchy(
                            model,
                            hierarchy,
                            materials.scene(),
                            prepared.controls(),
                            progress,
                            parameterGroup,
                            prepared.geometry().request().yaw().value() + "_Control_",
                            prepared.geometry().request()::localActionName);
                    finishSourceControls.set(controls.finish());
                    progress.accept("source-geometry");
                    return controls.parents();
                },
                NativeControlAuthoring.rotationRestorer(prepared.controls()),
                meshProgress);
    }
}
