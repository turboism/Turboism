package dev.turboism.adapter.cubism.optimization.modelupdate;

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
import org.objectweb.asm.Type;

/**
 * One reviewed model-update entry point per admitted Cubism Editor artifact.
 *
 * <p>Each exact version names its own obfuscated owner of {@code CModelUpdateSystem}'s full
 * update entry — the overload that the repaint path ({@code view/context/K.a}, DrawImpl)
 * actually calls — together with the obfuscated helper types the skip predicate reads.
 * Method names are version-stable; owning and context class names are not. Compatible
 * artifacts bind through reviewed target-class evidence; the legacy digest lookup
 * remains an exact-sample helper.</p>
 *
 * @param digest the digest
 * @param version the version
 * @param owner the owner
 * @param methodDescriptor the method descriptor
 * @param updateContext the update context
 * @param developSetting the develop setting
 * @param appearanceSetting the appearance setting
 * @param conflictPolygonFlag whether conflict polygon flag is enabled
 * @param extendedUpdateContext whether extended update context is enabled
 * @param appearanceAuxSettings whether appearance aux settings is enabled
 * @param hasExternalApp whether has external app
 */
public record ModelUpdateSkipTarget(
        HostArtifactDigest digest,
        String version,
        String owner,
        String methodDescriptor,
        String updateContext,
        String developSetting,
        String appearanceSetting,
        boolean conflictPolygonFlag,
        boolean extendedUpdateContext,
        boolean appearanceAuxSettings,
        boolean hasExternalApp)
        implements EquivalentContract<ModelUpdateSkipTarget> {

    /** Target class table resource base name. */
    private static final String TARGET_TABLE_NAME = "model-update-skip";

    /** Table value id stating whether the modeling view exposes the external-app flag. */
    private static final String HAS_EXTERNAL_APP = "hasExternalApp";

    @Override
    public boolean sameContract(final ModelUpdateSkipTarget other) {
        return other != null
                && hasExternalApp == other.hasExternalApp
                && Objects.equals(owner, other.owner)
                && Objects.equals(methodDescriptor, other.methodDescriptor)
                && Objects.equals(updateContext, other.updateContext)
                && Objects.equals(developSetting, other.developSetting)
                && Objects.equals(appearanceSetting, other.appearanceSetting)
                && conflictPolygonFlag == other.conflictPolygonFlag
                && extendedUpdateContext == other.extendedUpdateContext
                && appearanceAuxSettings == other.appearanceAuxSettings;
    }

    /** The reviewed entry method name, identical across versions. */
    public static final String METHOD = OptimizationModelHostNames.MODEL_UPDATE_SKIP_METHOD;

    /** Reviewed color chooser owner whose live preview mutates keyform colors without bumping document timestamps. */
    public static final String COLOR_CHOOSER_OWNER = OptimizationModelHostNames.COLOR_CHOOSER_OWNER;

    /** Reviewed color chooser listener dispatch method name. */
    public static final String COLOR_CHOOSER_NOTIFY_METHOD = OptimizationModelHostNames.COLOR_CHOOSER_NOTIFY_METHOD;

    /** Reviewed color chooser listener dispatch descriptor. */
    public static final String COLOR_CHOOSER_NOTIFY_DESCRIPTOR =
            OptimizationModelHostNames.COLOR_CHOOSER_NOTIFY_DESCRIPTOR;

    private static final int CONTEXT_PARAM_INDEX = 5;

    /**
     * Descriptor of the direct model-update overload bypassed by non-modeling views.
     *
     * <p>Offscreen viewers such as the Physics preview invoke this overload directly without
     * passing through {@link #methodDescriptor()}, so the transformer clears the global
     * skipped-frame flag at its entry to prevent stale background-view state from leaking into
     * downstream sorting and upload caches.</p>
     *
     * @return the direct update descriptor
     */
    public String directUpdateDescriptor() {
        final Type[] args = Type.getArgumentTypes(methodDescriptor);
        final String contextParam = args[CONTEXT_PARAM_INDEX].getDescriptor();
        final String tail = conflictPolygonFlag ? "Z)V" : ")V";
        return "(Lcom/live2d/cubism/doc/model/CModel;L"
                + updateContext.replace('.', '/')
                + ";Lcom/live2d/cubism/doc/modeling/CModelingDocument;"
                + "Lcom/live2d/cubism/view/context/CEViewContext;"
                + contextParam
                + tail;
    }

    /**
     * A reviewed dependency method used by the predicate or the probe digest.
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
    private static final String MV = "com.live2d.cubism.view.context.CEViewContext_ModelingView";
    private static final String AS = "com.live2d.cubism.setting.AppSetting";
    private static final String DS = "com.live2d.cubism.setting.AppSetting$DrawSetting";
    private static final String GS = "com.live2d.cubism.setting.AppSetting$GuiSetting";
    private static final String WARN = OptimizationModelHostNames.appSettingWarningClassDefault();
    private static final String CS = "com.live2d.cubism.setting.AppSetting$CanvasSetting";
    private static final String DEVSET = "com.live2d.cubism.setting.AppSetting$DeveloperSetting";
    private static final String FT = OptimizationModelHostNames.MODEL_UPDATE_SKIP_FT2;
    private static final String MS = "com.live2d.cubism.doc.model.CModelSource";
    private static final String DR = "com.live2d.cubism.doc.model.drawable.ACDrawable";
    private static final String MF = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm";
    private static final String PF = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm";
    private static final String PP = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint";
    private static final String SP = "com.live2d.graphics.splineCurve.CSplineCurvePoint";
    private static final String GV = "com.live2d.graphics3d.type.GVector2";

    private static final List<ModelUpdateSkipTarget> TARGETS = ModelUpdateTargetTable.all().stream()
            .map(row -> new ModelUpdateSkipTarget(
                    row.digest(),
                    row.version(),
                    row.updater(),
                    row.entryDescriptor(),
                    row.updateContext().replace('/', '.'),
                    row.developSetting(),
                    row.appearanceSetting(),
                    row.conflictPolygonFlag(),
                    row.extendedUpdateContext(),
                    row.appearanceAuxSettings(),
                    TargetClassTable.flag(TARGET_TABLE_NAME, row.version(), HAS_EXTERNAL_APP)))
            .toList();

    /**
     * The reviewed target for a host artifact digest, or empty when unsupported.
     *
     * @param digest the digest
     * @return the resulting optional
     */
    public static Optional<ModelUpdateSkipTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        for (final ModelUpdateSkipTarget target : all()) {
            if (target.digest().equals(digest)) return Optional.of(target);
        }
        return Optional.empty();
    }

    /**
     * Every reviewed target, oldest supported version first.
     *
     * @return the all
     */
    public static List<ModelUpdateSkipTarget> all() {
        return TARGETS;
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<ModelUpdateSkipTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.artifactOf(cubismVersion).flatMap(ModelUpdateSkipTarget::of);
    }

    /**
     * Target classes the entry rewrite or the dependency verification touches,
     * keyed by internal name, per reviewed generation. A repackaged or
     * differently-declared artifact binds only when exactly one generation's class
     * list matches every entry.
     *
     * @return the target classes
     */
    public static Map<String, List<String>> targetClasses() {
        return REVIEWED_CLASSES;
    }

    private static final Map<String, List<String>> REVIEWED_CLASSES = TargetClassTable.load(TARGET_TABLE_NAME);

    /**
     * The dependency methods the bridge resolves and the installer verifies against the
     * official artifact. Owners are binary class names; every entry must exist with this
     * exact name and descriptor on the admitted host or installation fails closed.
     *
     * @return the dependencies
     */
    public List<Dep> dependencies() {
        final List<Dep> deps = new ArrayList<>(64);
        deps.add(new Dep(CM, "getParameterSet", "()Lcom/live2d/cubism/doc/model/param/CParameterSet;"));
        deps.add(new Dep(CM, "getLastUpdatedParameterSet", "()Lcom/live2d/cubism/doc/model/param/CParameterSet;"));
        deps.add(new Dep(CM, "getAllDrawables", "()Ljava/util/List;"));
        deps.add(new Dep(CM, "getSource", "()Lcom/live2d/cubism/doc/model/CModelSource;"));
        deps.add(new Dep(PS, "getParameters", "()Ljava/util/List;"));
        deps.add(new Dep(PS, "getUpdateVersion", "()I"));
        deps.add(new Dep(CP, "getValue", "()F"));
        deps.add(new Dep(CP, "getId", "()Lcom/live2d/cubism/doc/model/id/CParameterId;"));
        deps.add(new Dep(DOC, "getLastModifiedTime", "()J"));
        deps.add(new Dep(CX, "getDoc", "()Lcom/live2d/cubism/doc/IDocument;"));
        deps.add(new Dep(CX, "getDevelopSetting", "()L" + developSetting().replace('.', '/') + ";"));
        deps.add(new Dep(CX, "getAppearanceSetting", "()L" + appearanceSetting().replace('.', '/') + ";"));
        deps.add(new Dep(CX, "getCurrentEditMode", "()Lcom/live2d/doc/IEditMode;"));
        deps.add(new Dep(EM, "isEditing", "()Z"));
        deps.add(new Dep(MV, "isRandomPoseAnimation", "()Z"));
        if (hasExternalApp) {
            deps.add(new Dep(MV, "isExternalAppAnimation", "()Z"));
        }
        deps.add(new Dep(MV, "isRecording", "()Z"));
        deps.add(new Dep(MV, "getCurrentViewMode", OptimizationModelHostNames.MV_MEMBER_FRAGMENT));
        deps.add(new Dep(developSetting(), OptimizationModelHostNames.DEVELOP_SETTING_METHOD_H, "()Z"));
        deps.add(new Dep(developSetting(), OptimizationModelHostNames.DEVELOP_SETTING_METHOD_K, "()Z"));
        deps.add(new Dep(appearanceSetting(), OptimizationModelHostNames.APPEARANCE_SETTING_METHOD_D, "()F"));
        deps.add(new Dep(AS, "getDraw", "()Lcom/live2d/cubism/setting/AppSetting$DrawSetting;"));
        deps.add(new Dep(DS, "getOptimizeArtMesh", "()Z"));
        deps.add(new Dep(DS, "getOptimizeDeformer", "()Z"));
        deps.add(new Dep(DS, "getOptimizeDrawOrder", "()Z"));
        deps.add(new Dep(DS, "getOptimizeHierarchy", "()Z"));
        deps.add(new Dep(
                FT, OptimizationModelHostNames.FT_METHOD_A, "(Lcom/live2d/cubism/view/context/CEViewContext;)Z"));
        deps.add(new Dep(MS, "isModelEditing", "()Z"));
        deps.add(new Dep(updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_A, "()Z"));
        deps.add(new Dep(updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_B, "()Z"));
        deps.add(new Dep(updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_C, "()F"));
        deps.add(new Dep(updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_D, "()Z"));
        deps.add(new Dep(updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_E, "()Z"));
        deps.add(new Dep(updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_F, "()Z"));
        deps.add(new Dep(
                updateContext(),
                OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_G,
                "()Lcom/live2d/cubism/view/context/CEViewContext_ModelingView;"));
        deps.add(new Dep(
                updateContext(),
                OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_H,
                "()Lcom/live2d/cubism/doc/modeling/CModelingEditMode_Main;"));
        deps.add(new Dep(updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_I, "()Ljava/util/List;"));
        if (extendedUpdateContext()) {
            deps.add(new Dep(
                    updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_L, "()Ljava/util/ArrayList;"));
            deps.add(new Dep(
                    updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_M, "()Ljava/lang/Integer;"));
            deps.add(new Dep(
                    updateContext(), OptimizationModelHostNames.UPDATE_CONTEXT_METHOD_N, "()Ljava/util/ArrayList;"));
        }
        deps.add(new Dep(DR, "getDeformedForm", "()Lcom/live2d/cubism/doc/model/drawable/ACDrawableForm;"));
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
        deps.add(new Dep(owner().replace('/', '.'), OptimizationModelHostNames.OWNER_METHOD_A, "()Z"));
        deps.add(new Dep(owner().replace('/', '.'), OptimizationModelHostNames.OWNER_METHOD_B, "()Z"));
        deps.add(new Dep(AS, "getDeveloper", "()Lcom/live2d/cubism/setting/AppSetting$DeveloperSetting;"));
        deps.add(new Dep(DEVSET, "getHighLightDeformerChild", "()Z"));
        if (appearanceAuxSettings()) {
            deps.add(new Dep(AS, "getGui", "()Lcom/live2d/cubism/setting/AppSetting$GuiSetting;"));
            deps.add(new Dep(GS, "getWarning", OptimizationModelHostNames.appSettingWarningGetterDescriptorDefault()));
            deps.add(new Dep(WARN, "isVisibleMaskWarning", "()Z"));
            deps.add(new Dep(WARN, "isBlendModeAppearanceWarning", "()Z"));
            deps.add(new Dep(AS, "getCanvas", "()Lcom/live2d/cubism/setting/AppSetting$CanvasSetting;"));
            deps.add(new Dep(CS, "getHideSelectedState", "()Z"));
        }
        return List.copyOf(deps);
    }
}
