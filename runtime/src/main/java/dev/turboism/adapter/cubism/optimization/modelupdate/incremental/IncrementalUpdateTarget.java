package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.weaving.EquivalentContract;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.ModelUpdateTargetTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One reviewed incremental-update target per admitted Cubism Editor artifact.
 *
 * <p>Slice B narrows the full update instead of skipping it: the updater singleton's
 * {@code optimize_skipInterpolationIfParameterNotUpdated} flag (obfuscated static field
 * {@code e}, written by {@code b(Z)}) gates each object's interpolation on the host's own
 * per-keyform parameter diff, while two rewritten call sites make deformer dirty marking
 * conditional and let unchanged ArtMeshes keep their previous {@code deformedForm}. The
 * method and call-site shapes below were reviewed against the official artifacts; a digest
 * outside {@link ReviewedHostArtifacts} is not a target and fails closed.</p>
 *
 * @param digest the digest
 * @param version the version
 * @param updater the updater
 * @param updateContext the update context
 * @param contextParam the context param
 * @param legacyUpdateArity whether legacy update arity is enabled
 */
public record IncrementalUpdateTarget(
        HostArtifactDigest digest,
        String version,
        String updater,
        String updateContext,
        String contextParam,
        boolean legacyUpdateArity)
        implements EquivalentContract<IncrementalUpdateTarget> {

    /** Target class table resource base name. */
    private static final String TARGET_TABLE_NAME = "incremental-update";

    /**
     * Table value id stating whether the updater takes the narrower per-object signature.
     *
     * <p>The older generation omits the shared deformer work list and the parameter set from the
     * per-object update methods, so both descriptors and the equivalent-contract check read this
     * one flag.</p>
     */
    private static final String LEGACY_UPDATE_ARITY = "legacyUpdateArity";

    @Override
    public boolean sameContract(final IncrementalUpdateTarget other) {
        return other != null
                && legacyUpdateArity == other.legacyUpdateArity
                && Objects.equals(updater, other.updater)
                && Objects.equals(updateContext, other.updateContext)
                && Objects.equals(contextParam, other.contextParam);
    }

    /**
     * Reviewed dependency method identity, identical to the slice-A dep record.
     *
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     */
    public record Dep(String owner, String name, String descriptor) {
        /**
         * Canonical dependency method identity.
         *
         * @param owner the owner
         * @param name the name
         * @param descriptor the descriptor
         */
        public Dep {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    private static final String CM = "com.live2d.cubism.doc.model.CModel";
    private static final String PS = "com.live2d.cubism.doc.model.param.CParameterSet";
    private static final String CP = "com.live2d.cubism.doc.model.param.CParameter";
    private static final String DOC = "com.live2d.cubism.doc.modeling.CModelingDocument";
    private static final String EM = "com.live2d.cubism.doc.ACEditMode";
    private static final String CX = "com.live2d.cubism.view.context.CEViewContext";
    private static final String ACD = "com.live2d.cubism.doc.model.deformer.ACDeformer";
    private static final String CAM = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh";
    private static final String MF = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm";
    private static final String DR = "com.live2d.cubism.doc.model.drawable.ACDrawable";
    private static final String PF = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm";
    private static final String PP = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint";
    private static final String SP = "com.live2d.graphics.splineCurve.CSplineCurvePoint";
    private static final String GV = "com.live2d.graphics3d.type.GVector2";

    /** Concrete {@code ACDeformerForm} subclass owning rotation interpolation. */
    public static final String ROTATION_FORM = "com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerForm";
    /** Concrete {@code ACDeformerForm} subclass owning warp interpolation. */
    public static final String WARP_FORM = "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerForm";
    /** Obfuscated {@code CArtMeshForm} owner of the mesh interpolation body. */
    public static final String MESH_FORM = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm";

    /** Common source rebuild entry reached by Undo/Redo for parameter-controlled objects. */
    public static final String REINIT_SOURCE = "com.live2d.cubism.doc.model.ACParameterControllableSource";
    /** Stable source rebuild descriptor, verified separately for every admitted artifact. */
    public static final String REINIT_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/ACParameterControllable;)V";

    private static final List<IncrementalUpdateTarget> TARGETS = ModelUpdateTargetTable.all().stream()
            .map(row -> new IncrementalUpdateTarget(
                    row.digest(),
                    row.version(),
                    row.updater(),
                    row.updateContext(),
                    row.contextParam(),
                    TargetClassTable.flag(TARGET_TABLE_NAME, row.version(), LEGACY_UPDATE_ARITY)))
            .toList();

    /**
     * The reviewed target for a host artifact digest, or empty when unsupported.
     *
     * @param digest the digest
     * @return the resulting optional
     */
    public static Optional<IncrementalUpdateTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        for (final IncrementalUpdateTarget target : all()) {
            if (target.digest().equals(digest)) return Optional.of(target);
        }
        return Optional.empty();
    }

    /**
     * Every reviewed target, oldest supported version first.
     *
     * @return the all
     */
    public static List<IncrementalUpdateTarget> all() {
        return TARGETS;
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<IncrementalUpdateTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.artifactOf(cubismVersion).flatMap(IncrementalUpdateTarget::of);
    }

    /**
     * Target classes the updater/form rewrite or the dependency verification
     * touches, keyed by internal name, per reviewed generation. A repackaged or
     * differently-declared artifact binds only when exactly one generation's class
     * list matches every entry.
     *
     * @return the target classes
     */
    public static Map<String, List<String>> targetClasses() {
        return REVIEWED_CLASSES;
    }

    private static final Map<String, List<String>> REVIEWED_CLASSES = TargetClassTable.load(TARGET_TABLE_NAME);

    private String t(final String dotted) {
        return "L" + dotted.replace('.', '/') + ";";
    }

    /**
     * {@code a(CModel, List, UC, CEViewContext, bL|bK)V} — per-update frame boundary.
     *
     * @return the core descriptor
     */
    public String coreDescriptor() {
        return "(" + t(CM) + "Ljava/util/List;" + t(updateContext) + t(CX) + t(contextParam) + ")V";
    }

    /**
     * {@code a(CModel, CParameterSet, [List<ACDeformer>,] UC, CEViewContext, bL|bK)V}.
     *
     * @return the deformer update descriptor
     */
    public String deformerUpdateDescriptor() {
        return legacyUpdateArity
                ? "(" + t(CM) + t(PS) + t(updateContext) + t(CX) + t(contextParam) + ")V"
                : "(" + t(CM) + t(PS) + "Ljava/util/List;" + t(updateContext) + t(CX) + t(contextParam) + ")V";
    }

    /**
     * {@code a(CModel, [CParameterSet,] CArtMesh, UC, CEViewContext, bL|bK)V}.
     *
     * @return the art mesh update descriptor
     */
    public String artMeshUpdateDescriptor() {
        return legacyUpdateArity
                ? "(" + t(CM) + t(CAM) + t(updateContext) + t(CX) + t(contextParam) + ")V"
                : "(" + t(CM) + t(PS) + t(CAM) + t(updateContext) + t(CX) + t(contextParam) + ")V";
    }

    /**
     * {@code ACDeformerForm.interpolate__testImpl(KeyformGridSource, CParameterSet, UC)V}.
     *
     * @return the deformer interpolate descriptor
     */
    public String deformerInterpolateDescriptor() {
        return "(Lcom/live2d/cubism/doc/model/interpolator/KeyformGridSource;" + t(PS) + t(updateContext) + ")V";
    }

    /**
     * {@code CArtMeshForm.interpolate__testImpl(UC, KeyformGridSource, CParameterSet)V}.
     *
     * @return the mesh interpolate descriptor
     */
    public String meshInterpolateDescriptor() {
        return "(" + t(updateContext) + "Lcom/live2d/cubism/doc/model/interpolator/KeyformGridSource;" + t(PS) + ")V";
    }

    /**
     * Binary {@code ACDeformer} name used to recognise the dirty-mark call site.
     *
     * @return the deformer binary
     */
    public String deformerBinary() {
        return ACD.replace('.', '/');
    }

    /**
     * Binary {@code CArtMeshForm} name used to recognise the deform call site.
     *
     * @return the mesh form binary
     */
    public String meshFormBinary() {
        return MF.replace('.', '/');
    }

    /**
     * The dependency methods the bridge resolves and the installer verifies against the
     * official artifact. Every entry must exist with this exact name and descriptor on the
     * admitted host or installation fails closed.
     *
     * @return the dependencies
     */
    public List<Dep> dependencies() {
        final String up = updater().replace('/', '.');
        final List<Dep> deps = new ArrayList<>(48);
        deps.add(new Dep(up, OptimizationModelHostNames.UP_METHOD_B, "()Z"));
        deps.add(new Dep(up, OptimizationModelHostNames.UP_METHOD_B2, "(Z)V"));
        deps.add(new Dep(CM, "getSource", "()Lcom/live2d/cubism/doc/model/CModelSource;"));
        deps.add(new Dep("com.live2d.cubism.doc.model.CModelSource", "isModelEditing", "()Z"));
        deps.add(new Dep(CM, "getAllDeformers", "()Ljava/util/List;"));
        deps.add(new Dep(CM, "getAllArtPaths", "()Ljava/util/List;"));
        deps.add(new Dep(CM, "getAllAffecters", "()Ljava/util/List;"));
        deps.add(new Dep(
                CM,
                "getDeformer",
                "(Lcom/live2d/type/CDeformerGuid;)Lcom/live2d/cubism/doc/model/deformer/ACDeformer;"));
        deps.add(new Dep(CM, "getParameterSet", "()Lcom/live2d/cubism/doc/model/param/CParameterSet;"));
        deps.add(new Dep(CM, "getAllDrawables", "()Ljava/util/List;"));
        deps.add(new Dep(PS, "getParameters", "()Ljava/util/List;"));
        deps.add(new Dep(PS, "getUpdateVersion", "()I"));
        deps.add(new Dep(CP, "getValue", "()F"));
        deps.add(new Dep(DOC, "getLastModifiedTime", "()J"));
        deps.add(new Dep(CX, "getDoc", "()Lcom/live2d/cubism/doc/IDocument;"));
        deps.add(new Dep(CX, "getCurrentEditMode", "()Lcom/live2d/doc/IEditMode;"));
        deps.add(new Dep(EM, "isEditing", "()Z"));
        deps.add(new Dep(ACD, "getDirtyDeformedForm", "()Z"));
        deps.add(new Dep(ACD, "setDirtyDeformedForm", "(Z)V"));
        deps.add(new Dep(ACD, "getInterpolatedForm", "()Lcom/live2d/cubism/doc/model/deformer/ACDeformerForm;"));
        deps.add(new Dep(ACD, "getLocalAnimatedForm", "()Lcom/live2d/cubism/doc/model/deformer/ACDeformerForm;"));
        deps.add(new Dep(ACD, "getTargetDeformerGuid", "()Lcom/live2d/type/CDeformerGuid;"));
        deps.add(new Dep(ACD, "getGuid", "()Lcom/live2d/type/CDeformerGuid;"));
        deps.add(new Dep(ACD, "getCreateLocalToCanvasTransform", OptimizationModelHostNames.ACD_HOST_DESCRIPTOR));
        deps.add(new Dep(CAM, "getInterpolatedForm", "()Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm;"));
        deps.add(new Dep(CAM, "getLocalAnimatedForm", "()Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm;"));
        deps.add(new Dep(
                MF,
                "transform",
                OptimizationModelHostNames.MF_HOST_DESCRIPTOR
                        + "Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm;"));
        deps.add(new Dep(DR, "getDeformedForm", "()Lcom/live2d/cubism/doc/model/drawable/ACDrawableForm;"));
        deps.add(new Dep(DR, "getAffectedForm", "()Lcom/live2d/cubism/doc/model/drawable/ACDrawableForm;"));
        deps.add(new Dep(DR, "getDrawOrder", "()I"));
        deps.add(new Dep(MF, "getPositions", "()[F"));
        deps.add(new Dep(PF, "getPositions", "()Lcom/live2d/type/CArrayList;"));
        deps.add(new Dep(PP, "getCurvePointPosition", "()Lcom/live2d/graphics/splineCurve/CSplineCurvePoint;"));
        deps.add(new Dep(PP, "getWidth", "()F"));
        deps.add(new Dep(PP, "getOpacity", "()F"));
        deps.add(new Dep(SP, "getPoint", "()Lcom/live2d/graphics3d/type/GVector2;"));
        deps.add(new Dep(SP, "getStartVelocity", "()Lcom/live2d/graphics3d/type/GVector2;"));
        deps.add(new Dep(SP, "getEndVelocity", "()Lcom/live2d/graphics3d/type/GVector2;"));
        deps.add(new Dep(GV, "getX", "()F"));
        deps.add(new Dep(GV, "getY", "()F"));
        return List.copyOf(deps);
    }
}
