package dev.turboism.plugin.modelimport3d.generator;

import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.LocalizedIllegalArgumentException;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.OptimizationSummary;
import dev.turboism.plugin.modelimport3d.model.SurfaceImportRequest;
import dev.turboism.plugin.modelimport3d.planner.ClosedConvexSurfaceProof;
import dev.turboism.plugin.modelimport3d.planner.ModelTextureAtlasPlanner;
import dev.turboism.plugin.modelimport3d.planner.SurfaceAutoCamera;
import dev.turboism.plugin.modelimport3d.planner.SurfaceBaseColorPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceEditableTopologyPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceWarpImagePlan;
import dev.turboism.plugin.modelimport3d.reader.GlbSurfaceReader;
import dev.turboism.plugin.modelimport3d.reader.ModelInputNormalizer;
import dev.turboism.plugin.modelimport3d.viewer.GlbViewerLoader;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshSourceTriangulation;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntFunction;

/** Planning and preparation helpers for 3D model imports extracted from {@code ModelImportPlugin}. */
public final class ModelImportPreparation {

    private static final int MAX_PARAMETER_STEM_LENGTH = 20;
    private static final int DEFAULT_PREVIEW_FIT_PIXELS = 400;
    private static final int EDITABLE_COST_MAX_IMAGE_SIZE = 512;
    private static final int EDITABLE_COST_MAX_VERTICES = 1001;
    private static final int MAX_COMBINED_ERROR_PIXELS = 5;
    private static final int MAX_EDITABLE_PIXELS = 8192;
    private static final int MAX_EDITABLE_TRIANGLES = 100_000;

    private ModelImportPreparation() {}

    /**
     * Derives a file-specific import request with sanitized parameter identifiers.
     *
     * @param base the base
     * @param displayName the display name
     * @param suffix the suffix
     * @return the request for file result
     */
    public static SurfaceImportRequest requestForFile(
            final SurfaceImportRequest base, final String displayName, final String suffix) {
        String name = displayName == null ? "Model" : displayName.strip();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        if (name.isBlank()) name = "Model";
        String stem = name.replaceAll("[^A-Za-z0-9_]", "_").replaceAll("_+", "_");
        if (stem.isBlank() || stem.equals("_")) stem = "Model_" + Integer.toUnsignedString(name.hashCode(), 16);
        if (stem.length() > MAX_PARAMETER_STEM_LENGTH) stem = stem.substring(0, MAX_PARAMETER_STEM_LENGTH);
        String prefix = "Param3D_" + stem + "_" + suffix;
        return new SurfaceImportRequest(
                name,
                new ParameterId(prefix + "_Yaw"),
                new ParameterId(prefix + "_Pitch"),
                base.camera(),
                base.yawLimit(),
                base.pitchLimit(),
                base.maxProjectedVertices(),
                base.roll().map(ignored -> new ParameterId(prefix + "_Roll")),
                base.labels());
    }

    /**
     * Retains the frozen small-convex path only when its exact proof succeeds; concave, open, rigged,
     * and larger sources use the generic native visibility compiler.
     *
     * @param bytes the bytes
     * @return the needs native source import result
     */
    public static boolean needsNativeSourceImport(final byte[] bytes) {
        if (!NativeModelImport.isGlb(bytes)) return false;
        if (bytes.length > GlbSurfaceReader.MAX_BYTES || GlbViewerLoader.requiresNativeRigImport(bytes)) return true;
        try {
            ClosedConvexSurfaceProof.verify(GlbSurfaceReader.read(bytes));
            return false;
        } catch (IllegalArgumentException unsupportedLegacySolid) {
            return true;
        }
    }

    /**
     * Prepares an import plan from normalized or raw model bytes.
     *
     * @param bytes the bytes
     * @param request the request
     * @param appearance the appearance
     * @return the prepare result
     * @throws IOException if model input normalization or image encoding fails
     */
    public static PreparedImport prepare(
            byte[] bytes, final SurfaceImportRequest request, final SurfaceBaseColorPlan.Appearance appearance)
            throws IOException {
        if (appearance == SurfaceBaseColorPlan.Appearance.FACE_COLORS
                && request.roll().isPresent()) {
            if (NativeModelImport.isGlb(bytes) && needsNativeSourceImport(bytes))
                return new PreparedImport(
                        null, null, null, null, NativeModelImport.prepare(bytes, request, appearance, () -> false));
            bytes = ModelInputNormalizer.normalize(bytes);
            if (needsNativeSourceImport(bytes))
                return new PreparedImport(
                        null, null, null, null, NativeModelImport.prepare(bytes, request, appearance, () -> false));
            var prepared = prepare(bytes, request, SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL);
            if (prepared.layered() != null) {
                var layer = prepared.layered();
                return new PreparedImport(
                        null,
                        new SurfaceWarpLayerAuthoring.Prepared(
                                SurfaceWarpAuthoring.faceColors(layer.surface()),
                                layer.orders(),
                                layer.layerYawKeys(),
                                layer.layerPitchKeys()));
            }
            var vertex = prepared.vertices();
            return new PreparedImport(
                    null,
                    null,
                    new SurfaceVertexAuthoring.Prepared(
                            vertex.request(),
                            vertex.geometry(),
                            SurfaceWarpImagePlan.faceColors(vertex.images()),
                            vertex.orders(),
                            vertex.interpolationErrorBoundPixels(),
                            vertex.sampling()),
                    prepared.optimization());
        }
        boolean originalGlb = NativeModelImport.isGlb(bytes);
        if (request.roll().isPresent()
                && appearance == SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL
                && needsNativeSourceImport(bytes)) {
            return new PreparedImport(null, null, null, null, NativeModelImport.prepare(bytes, request, () -> false));
        }
        bytes = ModelInputNormalizer.normalize(bytes);
        if (!originalGlb
                && request.roll().isPresent()
                && appearance == SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL
                && needsNativeSourceImport(bytes))
            return new PreparedImport(null, null, null, null, NativeModelImport.prepare(bytes, request, () -> false));
        if (request.roll().isPresent()) {
            if (appearance != SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL)
                throw new LocalizedIllegalArgumentException(
                        "error.source-material-required",
                        "XYZ 360° import requires source model materials and textures.");
            try {
                var candidate = SurfaceWarpImportCandidate.prepareFramed(
                        bytes, request, SurfaceWarpImportCandidate.FULL_CIRCLE);
                return new PreparedImport(null, SurfaceWarpLayerAuthoring.prepareStorageBoundedDerived(candidate));
            } catch (IllegalArgumentException warpFailure) {
                try {
                    var sources = GlbSurfaceReader.read(bytes);
                    var camera = SurfaceAutoCamera.fit(
                            sources,
                            request.camera().centerX(),
                            request.camera().centerY(),
                            DEFAULT_PREVIEW_FIT_PIXELS);
                    var framed = new SurfaceImportRequest(
                            request.name(),
                            request.yaw(),
                            request.pitch(),
                            camera,
                            request.yawLimit(),
                            request.pitchLimit(),
                            request.maxProjectedVertices(),
                            request.roll(),
                            request.labels());
                    var choice = SurfaceImportCostPlan.chooseEditable(
                            sources, framed, EDITABLE_COST_MAX_IMAGE_SIZE, EDITABLE_COST_MAX_VERTICES);
                    var optimized = choice.simplified();
                    var editable = SurfaceWarpImagePlan.compileEditableVertex(
                            choice.geometry(), camera, EDITABLE_COST_MAX_VERTICES);
                    var vertices = SurfaceVertexAuthoring.prepareGeometry(
                            framed, editable.geometry(), editable.images(), choice.interpolationAllowance());
                    double combined = vertices.interpolationErrorBoundPixels() + optimized.maximumGeometryErrorPixels();
                    if (combined > MAX_COMBINED_ERROR_PIXELS)
                        throw new IllegalArgumentException("combined geometry/interpolation bound exceeds 5px");
                    return new PreparedImport(
                            null,
                            null,
                            vertices,
                            new OptimizationSummary(
                                    optimized.sourceTriangles(),
                                    optimized.outputTriangles(),
                                    optimized.maximumGeometryErrorPixels(),
                                    combined));
                } catch (IOException | IllegalArgumentException vertexFailure) {
                    vertexFailure.addSuppressed(warpFailure);
                    throw vertexFailure;
                }
            }
        }
        try {
            return new PreparedImport(SurfaceImport.prepareFramed(bytes, request, appearance), null);
        } catch (IllegalArgumentException simpleFailure) {
            if (appearance != SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL) throw simpleFailure;
            try {
                var candidate =
                        SurfaceWarpImportCandidate.prepareFramed(bytes, request, SurfaceWarpImportCandidate.DEFAULT);
                return new PreparedImport(null, SurfaceWarpLayerAuthoring.prepareStorageBoundedDerived(candidate));
            } catch (IOException | IllegalArgumentException layerFailure) {
                layerFailure.addSuppressed(simpleFailure);
                throw layerFailure;
            }
        }
    }

    /**
     * Plans the texture atlas layout for a prepared import.
     *
     * @param target the target
     * @param prepared the prepared
     * @param pageNameProvider the page name provider
     * @return the plan atlas result
     */
    public static ModelTextureAtlasPlanner.PlannedAtlas planAtlas(
            final CubismModel target, final PreparedImport prepared, final IntFunction<String> pageNameProvider) {
        if (prepared.character() != null) return NativeModelImport.planAtlas(prepared.character(), pageNameProvider);
        var items = new ArrayList<TextureAtlasLayoutItem>();
        if (prepared.simple() != null) {
            var materials = prepared.simple().appearance.materials();
            for (int i = 0; i < materials.size(); i++) {
                var m = materials.get(i);
                items.add(new TextureAtlasLayoutItem("mat-" + i, m.width(), m.height()));
            }
        } else if (prepared.layered() != null) {
            var images = prepared.layered().surface().images;
            for (int i = 0; i < images.imageCount(); i++) {
                items.add(new TextureAtlasLayoutItem("layer-img-" + i, images.width, images.height));
            }
        } else {
            var images = prepared.vertices().images();
            for (int i = 0; i < images.imageCount(); i++) {
                items.add(new TextureAtlasLayoutItem("vert-img-" + i, images.width, images.height));
            }
        }
        return ModelTextureAtlasPlanner.plan(items, ModelTextureAtlasPlanner.Options.DEFAULT, pageNameProvider);
    }

    /**
     * Refines editable vertex meshes against host triangulation preview before commit.
     *
     * @param prepared the prepared
     * @param preview the preview
     * @return the finalize editable vertices result
     */
    public static PreparedImport finalizeEditableVertices(
            final PreparedImport prepared, final Function<ArtMeshGeometry, ArtMeshSourceTriangulation> preview) {
        var p = Objects.requireNonNull(prepared.vertices(), "direct vertex plan required");
        var refined = SurfaceWarpImagePlan.refineEditableVertex(
                p.geometry(),
                p.images(),
                new SurfaceEditableTopologyPlan.Limits(
                        EDITABLE_COST_MAX_VERTICES, MAX_EDITABLE_PIXELS, MAX_EDITABLE_TRIANGLES),
                preview);
        double geometryError =
                prepared.optimization() == null ? 0 : prepared.optimization().geometryErrorPixels();
        var vertices = SurfaceVertexAuthoring.prepareGeometry(
                p.request(),
                refined.geometry(),
                refined.images(),
                SurfaceImportCostPlan.TOTAL_ERROR_PIXELS - geometryError);
        var optimization = prepared.optimization() == null
                ? null
                : new OptimizationSummary(
                        prepared.optimization().sourceTriangles(),
                        prepared.optimization().outputTriangles(),
                        geometryError,
                        geometryError + vertices.interpolationErrorBoundPixels());
        return new PreparedImport(null, null, vertices, optimization, null, prepared.previewScene());
    }
}
