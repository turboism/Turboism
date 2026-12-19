package dev.turboism.adapter.cubism.guide;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.EquivalentContract;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Exact reviewed selectors for the native modeling-guide draw, snap and drag hooks. */
public record ModelingGuideHostProfile(
        String editorVersion,
        String guideOwner,
        String snapOwner,
        String dragDeltaOwner,
        String dragDeltaMethod,
        String actionViewMethod,
        String guidePassMethod,
        String guideDrawMethod,
        String contextAttachMethod,
        String snapMethod)
        implements EquivalentContract<ModelingGuideHostProfile> {

    private static final String TABLE = "modeling-guide";
    private static final String GUIDE_OWNER = "guideOwner";
    private static final String SNAP_OWNER = "snapOwner";
    private static final String DRAG_DELTA_METHOD = "dragDeltaMethod";
    private static final String ACTION_VIEW_METHOD = "actionViewMethod";

    private static final String GUIDE_MODELING_CLASS = hostSymbol("modelingGuide.guideModelingClass");
    private static final String GUIDE_TYPE_CLASS = hostSymbol("modelingGuide.guideTypeClass");
    private static final String GUIDES_SETTING_CLASS = hostSymbol("modelingGuide.guidesSettingClass");
    private static final String GUIDE_GUID_CLASS = hostSymbol("modelingGuide.guideGuidClass");
    private static final String GUIDE_COLOR_CLASS = hostSymbol("modelingGuide.colorClass");
    private static final String MODEL_SOURCE_CLASS = hostSymbol("modelingGuide.modelSourceClass");
    private static final String MODELING_VIEW_CLASS = hostSymbol("modelingGuide.modelingViewClass");
    private static final String MODELING_DOCUMENT_CLASS = hostSymbol("modelingGuide.modelingDocumentClass");
    private static final String COMPLETE_PACK_CLASS = hostSymbol("modelingGuide.completePackClass");
    private static final String C_MODEL_CLASS = hostSymbol("modelingGuide.cModelClass");
    private static final String C_MODEL_GUID_CLASS = hostSymbol("modelingGuide.cModelGuidClass");
    private static final String C_ARRAY_LIST_CLASS = hostSymbol("modelingGuide.cArrayListClass");
    private static final String CANVAS_CLASS = hostSymbol("modelingGuide.canvasClass");
    private static final String DRAWER_CLASS = hostSymbol("modelingGuide.drawerClass");
    private static final String DRAW_LINE_METHOD = hostSymbol("modelingGuide.drawLineMethod");
    private static final String DRAW_LINE_DESCRIPTOR = hostSymbol("modelingGuide.drawLineDescriptor");
    private static final String GUIDE_GUID_GETTER = hostSymbol("modelingGuide.guideGuidGetter");
    private static final String GUIDE_TYPE_GETTER = hostSymbol("modelingGuide.guideTypeGetter");
    private static final String GUIDE_POSITION_GETTER = hostSymbol("modelingGuide.guidePositionGetter");
    private static final String GUIDE_COLOR_GETTER = hostSymbol("modelingGuide.guideColorGetter");
    private static final String GUIDES_GETTER = hostSymbol("modelingGuide.guidesGetter");
    private static final String GUIDE_LIST_GETTER = hostSymbol("modelingGuide.guideListGetter");
    private static final String MODEL_SOURCE_GETTER = hostSymbol("modelingGuide.modelSourceGetter");
    private static final String MODEL_GETTER = hostSymbol("modelingGuide.modelGetter");
    private static final String MODEL_SOURCE_GUID_GETTER = hostSymbol("modelingGuide.modelSourceGuidGetter");
    private static final String CANVAS_GETTER = hostSymbol("modelingGuide.canvasGetter");
    private static final String CANVAS_WIDTH_GETTER = hostSymbol("modelingGuide.canvasWidthGetter");
    private static final String CANVAS_HEIGHT_GETTER = hostSymbol("modelingGuide.canvasHeightGetter");
    private static final String SNAP_GUIDES_GETTER = hostSymbol("modelingGuide.snapGuideGuidsGetter");
    private static final String VECTOR_CLASS = hostSymbol("modelingGuide.vectorClass");
    private static final String INPUT_OWNER = hostSymbol("modelingGuide.inputOwner");
    private static final String INPUT_METHOD = hostSymbol("modelingGuide.inputMethod");
    private static final String INPUT_DESCRIPTOR = hostSymbol("inputDescriptor");
    private static final String SELECTED_GUIDES_GETTER = hostSymbol("modelingGuide.selectedGuideGuidsGetter");

    private static final String VOID_DESCRIPTOR = "()V";
    private static final String FLOAT_DESCRIPTOR = "()F";
    private static final String HASH_SET_CLASS = "java/util/HashSet";
    private static final String ARRAY_LIST_CLASS = "java/util/ArrayList";

    /** Validates the profile and that its obfuscated owners stay inside the reviewed table. */
    public ModelingGuideHostProfile {
        Objects.requireNonNull(editorVersion, "editorVersion");
        Objects.requireNonNull(guideOwner, "guideOwner");
        Objects.requireNonNull(snapOwner, "snapOwner");
        Objects.requireNonNull(dragDeltaOwner, "dragDeltaOwner");
        Objects.requireNonNull(dragDeltaMethod, "dragDeltaMethod");
        Objects.requireNonNull(actionViewMethod, "actionViewMethod");
        Objects.requireNonNull(guidePassMethod, "guidePassMethod");
        Objects.requireNonNull(guideDrawMethod, "guideDrawMethod");
        Objects.requireNonNull(contextAttachMethod, "contextAttachMethod");
        Objects.requireNonNull(snapMethod, "snapMethod");
    }

    @Override
    public boolean sameContract(final ModelingGuideHostProfile other) {
        return other != null
                && guideOwner.equals(other.guideOwner)
                && snapOwner.equals(other.snapOwner)
                && dragDeltaOwner.equals(other.dragDeltaOwner)
                && dragDeltaMethod.equals(other.dragDeltaMethod)
                && actionViewMethod.equals(other.actionViewMethod)
                && guidePassMethod.equals(other.guidePassMethod)
                && guideDrawMethod.equals(other.guideDrawMethod)
                && contextAttachMethod.equals(other.contextAttachMethod)
                && snapMethod.equals(other.snapMethod);
    }

    /** Returns the reviewed profile for a reviewed Cubism version. */
    public static Optional<ModelingGuideHostProfile> forReviewedVersion(final String version) {
        Objects.requireNonNull(version, "version");
        if (!TargetClassTable.load(TABLE).containsKey(version)) {
            return Optional.empty();
        }
        return Optional.of(new ModelingGuideHostProfile(
                version,
                TargetClassTable.value(TABLE, version, GUIDE_OWNER),
                TargetClassTable.value(TABLE, version, SNAP_OWNER),
                hostSymbol("modelingGuide.dragDeltaOwner"),
                TargetClassTable.value(TABLE, version, DRAG_DELTA_METHOD),
                TargetClassTable.value(TABLE, version, ACTION_VIEW_METHOD),
                hostSymbol("modelingGuide.guidePassMethod"),
                hostSymbol("modelingGuide.guideDrawMethod"),
                hostSymbol("modelingGuide.contextAttachMethod"),
                hostSymbol("modelingGuide.snapMethod")));
    }

    /** Returns the reviewed profile for an exact host artifact. */
    public static Optional<ModelingGuideHostProfile> forArtifact(final HostArtifactDigest artifact) {
        return ReviewedHostArtifacts.cubismVersionOf(artifact).flatMap(ModelingGuideHostProfile::forReviewedVersion);
    }

    /** Returns the target-class map for every reviewed generation. */
    public static Map<String, List<String>> targetClasses() {
        return TargetClassTable.load(TABLE);
    }

    /** Returns the required host method signatures for structural admission. */
    public static List<ReviewedHostContract.MethodSignatureSpec> requiredMethodsForVersion(final String version) {
        return forReviewedVersion(version)
                .map(ModelingGuideHostProfile::requiredMethods)
                .orElse(List.of());
    }

    /** Returns the required host method signatures for this profile. */
    public List<ReviewedHostContract.MethodSignatureSpec> requiredMethods() {
        final List<ReviewedHostContract.MethodSignatureSpec> methods = new ArrayList<>();
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                guideOwner, contextAttachMethod, contextAttachDescriptor()));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(guideOwner, guidePassMethod, VOID_DESCRIPTOR));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(guideOwner, guideDrawMethod, guideDrawDescriptor()));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(snapOwner, snapMethod, snapDescriptor()));
        methods.add(
                new ReviewedHostContract.MethodSignatureSpec(dragDeltaOwner, dragDeltaMethod, dragDeltaDescriptor()));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                guideModelingClass(), GUIDE_GUID_GETTER, "()" + objectDescriptor(GUIDE_GUID_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                guideModelingClass(), GUIDE_TYPE_GETTER, "()" + objectDescriptor(GUIDE_TYPE_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                guideModelingClass(), GUIDE_POSITION_GETTER, FLOAT_DESCRIPTOR));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                guideModelingClass(), GUIDE_COLOR_GETTER, "()" + objectDescriptor(GUIDE_COLOR_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                guidesSettingClass(), GUIDE_LIST_GETTER, "()" + objectDescriptor(C_ARRAY_LIST_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                modelSourceClass(), GUIDES_GETTER, "()" + objectDescriptor(GUIDES_SETTING_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                modelSourceClass(), CANVAS_GETTER, "()" + objectDescriptor(CANVAS_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                modelSourceClass(), MODEL_SOURCE_GUID_GETTER, "()" + objectDescriptor(C_MODEL_GUID_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                modelingViewClass(), MODEL_GETTER, "()" + objectDescriptor(C_MODEL_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                modelingViewClass(), SNAP_GUIDES_GETTER, "()" + objectDescriptor(HASH_SET_CLASS)));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(canvasClass(), CANVAS_WIDTH_GETTER, "()I"));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(canvasClass(), CANVAS_HEIGHT_GETTER, "()I"));
        methods.add(
                new ReviewedHostContract.MethodSignatureSpec(drawerClass(), DRAW_LINE_METHOD, DRAW_LINE_DESCRIPTOR));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(INPUT_OWNER, INPUT_METHOD, INPUT_DESCRIPTOR));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                modelingViewClass(), SELECTED_GUIDES_GETTER, "()" + objectDescriptor(ARRAY_LIST_CLASS)));
        return List.copyOf(methods);
    }

    /** Descriptor of the private static guide draw helper. */
    public String guideDrawDescriptor() {
        return "(" + objectDescriptor(guideOwner) + objectDescriptor(DRAWER_CLASS)
                + objectDescriptor(GUIDE_MODELING_CLASS) + "Z)V";
    }

    /** Descriptor of the native snap helper. */
    public String snapDescriptor() {
        return "(" + objectDescriptor(dragDeltaOwner) + objectDescriptor(VECTOR_CLASS) + "Z)V";
    }

    /** Descriptor of the native drag-delta accessor. */
    public String dragDeltaDescriptor() {
        return "()" + objectDescriptor(VECTOR_CLASS);
    }

    /** Descriptor of the modeling-view initialization method. */
    public String contextAttachDescriptor() {
        return "(" + objectDescriptor(MODELING_DOCUMENT_CLASS) + objectDescriptor(C_MODEL_CLASS)
                + objectDescriptor(COMPLETE_PACK_CLASS) + ")V";
    }

    private static String objectDescriptor(final String internalName) {
        return "L" + internalName + ";";
    }

    /** Returns the guide modeling class internal name. */
    public String guideModelingClass() {
        return GUIDE_MODELING_CLASS;
    }

    /** Returns the guides setting class internal name. */
    public String guidesSettingClass() {
        return GUIDES_SETTING_CLASS;
    }

    /** Returns the model source class internal name. */
    public String modelSourceClass() {
        return MODEL_SOURCE_CLASS;
    }

    /** Returns the modeling view context class internal name. */
    public String modelingViewClass() {
        return MODELING_VIEW_CLASS;
    }

    /** Returns the canvas class internal name. */
    public String canvasClass() {
        return CANVAS_CLASS;
    }

    /** Returns the draw helper class internal name. */
    public String drawerClass() {
        return DRAWER_CLASS;
    }

    /** Returns the draw helper method name. */
    public String drawLineMethod() {
        return DRAW_LINE_METHOD;
    }

    /** Returns the draw helper descriptor. */
    public String drawLineDescriptor() {
        return DRAW_LINE_DESCRIPTOR;
    }

    /** Returns the guide type enum internal name. */
    public String guideTypeClass() {
        return GUIDE_TYPE_CLASS;
    }

    /** Returns the guide GUID class internal name. */
    public String guideGuidClass() {
        return GUIDE_GUID_CLASS;
    }

    /** Returns the modeling view input event owner internal name. */
    public static String inputOwner() {
        return INPUT_OWNER;
    }

    /** Returns the modeling view input event method name. */
    public static String inputMethod() {
        return INPUT_METHOD;
    }

    /** Returns the modeling view input event method descriptor. */
    public static String inputDescriptor() {
        return INPUT_DESCRIPTOR;
    }
}
