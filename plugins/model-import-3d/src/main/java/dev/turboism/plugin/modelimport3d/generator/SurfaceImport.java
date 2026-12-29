package dev.turboism.plugin.modelimport3d.generator;

import dev.turboism.plugin.modelimport3d.model.ModelImportDigests;
import dev.turboism.plugin.modelimport3d.model.SurfaceImportRequest;
import dev.turboism.plugin.modelimport3d.planner.ClosedConvexSurfaceProof;
import dev.turboism.plugin.modelimport3d.planner.ParallelSheetOrderPlan;
import dev.turboism.plugin.modelimport3d.planner.PlanarQuadProof;
import dev.turboism.plugin.modelimport3d.planner.SurfaceAutoCamera;
import dev.turboism.plugin.modelimport3d.planner.SurfaceBaseColorPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceImportAppearance;
import dev.turboism.plugin.modelimport3d.planner.SurfaceImportGeometry;
import dev.turboism.plugin.modelimport3d.planner.SurfaceImportPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceKeyformBake;
import dev.turboism.plugin.modelimport3d.reader.GlbSurfaceReader;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/** SDK-only prepared import. Preparation is pure; apply owns exactly one authoring root.
 * Native rollback/Undo/Redo correctness remains the runtime's responsibility. */
public final class SurfaceImport {
    private SurfaceImport() {}

    /** Ideal tolerance pixels value. */
    public static final double IDEAL_TOLERANCE_PIXELS = .05;

    /** VisibilityKind for 3D model import. */
    public enum VisibilityKind {
        /** Closed convex option. */
        CLOSED_CONVEX,
        /** Planar quad option. */
        PLANAR_QUAD,
        /** Parallel sheets option. */
        PARALLEL_SHEETS
    }

    /** Visibility for 3D model import. */
    public record Visibility(VisibilityKind kind, int sourceSlots, int triangles) {}

    /** Prepared for 3D model import. */
    public static final class Prepared {
        /** Request value. */
        public final SurfaceImportRequest request;
        /** Input sha256 value. */
        public final String inputSha256;
        /** Visibility value. */
        public final Visibility visibility;
        /** Geometry value. */
        public final SurfaceImportPlan.Plan geometry;
        /** Appearance value. */
        public final SurfaceBaseColorPlan.Plan appearance;
        /** Sheet orders value. */
        public final ParallelSheetOrderPlan.Plan sheetOrders;

        private Prepared(
                SurfaceImportRequest request,
                String digest,
                Visibility visibility,
                SurfaceImportPlan.Plan geometry,
                SurfaceBaseColorPlan.Plan appearance,
                ParallelSheetOrderPlan.Plan sheetOrders) {
            this.request = request;
            this.inputSha256 = digest;
            this.visibility = visibility;
            this.geometry = geometry;
            this.appearance = appearance;
            this.sheetOrders = sheetOrders;
        }
    }

    /** Imported for 3D model import. */
    public record Imported(
            String inputSha256,
            PartId partId,
            ParameterId yaw,
            ParameterId pitch,
            SurfaceImportGeometry.Created geometry,
            List<SurfaceImportAppearance.BoundMaterial> materials) {
        /**
         * Creates a new {@code Imported} instance.
         *
         * @param inputSha256 the input sha256
         * @param partId the part id
         * @param yaw the yaw
         * @param pitch the pitch
         * @param geometry the geometry
         * @param materials the materials
         */
        public Imported {
            materials = List.copyOf(materials);
        }
    }

    /** Stage for 3D model import. */
    public enum Stage {
        /** Axes option. */
        AXES,
        /** Group option. */
        GROUP,
        /** Geometry option. */
        GEOMETRY,
        /** Bake option. */
        BAKE,
        /** Material option. */
        MATERIAL,
        /** Visibility option. */
        VISIBILITY
    }

    /** Observer for 3D model import. */
    @FunctionalInterface
    public interface Observer {
        /**
         * Returns or handles completed.
         *
         * @param stage the stage
         */
        void completed(Stage stage);
    }

    /**
     * Returns or handles prepare.
     *
     * @param glb the glb
     * @param request the request
     * @return the prepare result
     * @throws IOException if encoding material PNGs fails
     */
    public static Prepared prepare(byte[] glb, SurfaceImportRequest request) throws IOException {
        return prepare(glb, request, SurfaceBaseColorPlan.Appearance.SOURCE_MATERIAL);
    }

    /**
     * Explicit face colors aid inspection; source materials remain the default.
     *
     * @param glb the glb
     * @param request the request
     * @param appearanceMode the appearance mode
     * @return the prepare result
     * @throws IOException if encoding material PNGs fails
     */
    public static Prepared prepare(
            byte[] glb, SurfaceImportRequest request, SurfaceBaseColorPlan.Appearance appearanceMode)
            throws IOException {
        Objects.requireNonNull(request, "request");
        byte[] frozen = Objects.requireNonNull(glb, "glb").clone();
        var surfaces = GlbSurfaceReader.read(frozen);
        return prepareDecoded(frozen, surfaces, request, appearanceMode);
    }

    /**
     * User-entry framing is fitted once; direct probes can retain their explicit camera.
     *
     * @param glb the glb
     * @param request the request
     * @param appearanceMode the appearance mode
     * @return the prepare framed result
     * @throws IOException if encoding material PNGs fails
     */
    public static Prepared prepareFramed(
            byte[] glb, SurfaceImportRequest request, SurfaceBaseColorPlan.Appearance appearanceMode)
            throws IOException {
        Objects.requireNonNull(request, "request");
        byte[] frozen = Objects.requireNonNull(glb, "glb").clone();
        var surfaces = GlbSurfaceReader.read(frozen);
        var camera = SurfaceAutoCamera.fit(
                surfaces, request.camera().centerX(), request.camera().centerY(), 400);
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
        return prepareDecoded(frozen, surfaces, framed, appearanceMode);
    }

    private static Prepared prepareDecoded(
            byte[] frozen,
            List<GlbSurfaceReader.Surface> surfaces,
            SurfaceImportRequest request,
            SurfaceBaseColorPlan.Appearance appearanceMode)
            throws IOException {
        Visibility visibility;
        boolean sheets = surfaces.size() == 2 && surfaces.stream().allMatch(GlbSurfaceReader.Surface::doubleSided);
        if (sheets) {
            visibility = new Visibility(VisibilityKind.PARALLEL_SHEETS, 8, 4);
        } else if (surfaces.size() == 1 && surfaces.get(0).indices().size() == 6) {
            var proof = PlanarQuadProof.verify(surfaces);
            visibility = new Visibility(VisibilityKind.PLANAR_QUAD, proof.sourceSlots(), proof.triangles());
        } else {
            var proof = ClosedConvexSurfaceProof.verify(surfaces);
            visibility = new Visibility(VisibilityKind.CLOSED_CONVEX, proof.sourceSlots(), proof.triangles());
        }
        var geometry = SurfaceImportPlan.compile(
                surfaces,
                request.camera(),
                request.yawLimit(),
                request.pitchLimit(),
                IDEAL_TOLERANCE_PIXELS,
                request.maxProjectedVertices());
        ParallelSheetOrderPlan.Plan sheetOrders = null;
        if (sheets) {
            var keys = SurfaceKeyformBake.bindingKeys(geometry.grid().yawKeys());
            double transition = Math.max(
                    keys.stream()
                            .filter(k -> k > 0)
                            .mapToDouble(Float::doubleValue)
                            .min()
                            .orElseThrow(),
                    -keys.stream()
                            .filter(k -> k < 0)
                            .mapToDouble(Float::doubleValue)
                            .max()
                            .orElseThrow());
            sheetOrders = ParallelSheetOrderPlan.compile(
                    surfaces, request.camera(), request.yawLimit(), request.pitchLimit(), transition);
            if (geometry.patches().size() != 2
                    || geometry.patches().get(0).surfaceIndex() != 0
                    || geometry.patches().get(1).surfaceIndex() != 1)
                throw new IllegalArgumentException("parallel sheets require one patch per source primitive");
            ParallelSheetOrderPlan.verifyStoredTransition(sheetOrders, geometry);
        }
        var appearance = SurfaceBaseColorPlan.compile(surfaces, geometry, appearanceMode);
        return new Prepared(
                request, ModelImportDigests.sha256Hex(frozen), visibility, geometry, appearance, sheetOrders);
    }

    /**
     * Returns or handles apply.
     *
     * @param prepared the prepared
     * @param current the current
     * @param transactions the transactions
     * @return the apply result
     */
    public static AuthoringTransactionResult<Imported> apply(
            Prepared prepared, Supplier<CubismModel> current, AuthoringTransactionService transactions) {
        return apply(prepared, current, transactions, stage -> {});
    }

    /**
     * Returns or handles assemble.
     *
     * @param model the model
     * @param prepared the prepared
     * @param observer the observer
     * @return the assemble result
     */
    public static Imported assemble(CubismModel model, Prepared prepared, Observer observer) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(prepared, "prepared");
        Objects.requireNonNull(observer, "observer");
        var request = prepared.request;
        // Check both identities before the first write; never replace existing user parameters.
        if (model.parameters().all().stream()
                .anyMatch(p -> p.id().equals(request.yaw()) || p.id().equals(request.pitch()))) {
            throw new IllegalArgumentException("import parameter ID already exists");
        }
        var yaw = SurfaceKeyformBake.bindingKeys(prepared.geometry.grid().yawKeys());
        var pitch = SurfaceKeyformBake.bindingKeys(prepared.geometry.grid().pitchKeys());
        model.parameters()
                .createMany(List.of(
                        new ParameterDefinition(
                                request.yaw(),
                                request.rotationName("Y"),
                                yaw.get(0),
                                0,
                                yaw.get(yaw.size() - 1),
                                ParameterType.NORMAL,
                                false),
                        new ParameterDefinition(
                                request.pitch(),
                                request.rotationName("X"),
                                pitch.get(0),
                                0,
                                pitch.get(pitch.size() - 1),
                                ParameterType.NORMAL,
                                false)));
        observer.completed(Stage.AXES);
        var part = model.parts().create(request.name(), null, -1);
        observer.completed(Stage.GROUP);
        var geometry = SurfaceImportGeometry.create(
                model,
                prepared.geometry,
                request.yaw(),
                request.pitch(),
                part,
                request.name(),
                index -> request.simpleMeshName(index + 1),
                prepared.appearance.patches().stream()
                        .map(p -> p.material().textured()
                                ? SurfaceImportGeometry.UvMode.EDGE_PADDED_IMAGE_PIXELS
                                : SurfaceImportGeometry.UvMode.FLAT_COLOR_INTERIOR)
                        .toList());
        observer.completed(Stage.GEOMETRY);
        geometry.bake(model);
        observer.completed(Stage.BAKE);
        var materials = SurfaceImportAppearance.bind(model, geometry, prepared.appearance);
        observer.completed(Stage.MATERIAL);
        boolean culling = prepared.sheetOrders == null;
        for (var patch : geometry.patches())
            model.drawables().find(patch.meshId()).setCulling(culling);
        for (var patch : geometry.patches()) {
            var mesh = model.drawables().find(patch.meshId());
            if (mesh.culling() != culling) throw new IllegalStateException("native culling state was not retained");
            patch.bake().verify(mesh);
        }
        if (prepared.sheetOrders != null)
            for (int i = 0; i < geometry.patches().size(); i++)
                SurfaceSheetOrderBake.write(
                        model.drawables().find(geometry.patches().get(i).meshId()),
                        prepared.sheetOrders,
                        prepared.geometry.patches().get(i).surfaceIndex(),
                        request.yaw());
        observer.completed(Stage.VISIBILITY);
        return new Imported(prepared.inputSha256, part.id(), request.yaw(), request.pitch(), geometry, materials);
    }

    /**
     * Package-only observation points allow the native probe to inject failures in the actual importer.
     *
     * @param prepared the prepared
     * @param current the current
     * @param transactions the transactions
     * @param observer the observer
     * @return the apply result
     */
    public static AuthoringTransactionResult<Imported> apply(
            Prepared prepared,
            Supplier<CubismModel> current,
            AuthoringTransactionService transactions,
            Observer observer) {
        Objects.requireNonNull(prepared, "prepared");
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(transactions, "transactions");
        Objects.requireNonNull(observer, "observer");
        return transactions.execute(AuthoringTransactionOptions.of("Import 3D " + prepared.request.name()), () -> {
            return assemble(Objects.requireNonNull(current.get(), "current model"), prepared, observer);
        });
    }
}
