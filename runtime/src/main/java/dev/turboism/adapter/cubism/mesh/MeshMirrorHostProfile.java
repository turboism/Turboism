package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact selector tuple recovered from the reviewed legacy 5.2/5.3 path.
 *
 * @param meshEditorOwner the mesh editor owner
 * @param mirrorPointMethod the mirror point method
 * @param mirrorAxisPointMethod the mirror axis point method
 * @param mirrorPointDescriptor the mirror point descriptor
 * @param mirrorHitMethod the mirror hit method
 * @param mirrorHitDescriptor the mirror hit descriptor
 * @param mirrorWidgetOwner the mirror widget owner
 * @param mirrorWidgetMethod the mirror widget method
 * @param mirrorWidgetDescriptor the mirror widget descriptor
 * @param mirrorAxisDrawOwner the mirror axis draw owner
 * @param mirrorAxisDrawMethod the mirror axis draw method
 * @param mirrorAxisDrawDescriptor the mirror axis draw descriptor
 * @param legacyAxisDraw the legacy axis draw
 * @param toolEligibility the tool eligibility
 * @param selectedPointMove the selected point move
 * @param linkedDeletion the linked deletion
 */
public record MeshMirrorHostProfile(
        String meshEditorOwner,
        String mirrorPointMethod,
        String mirrorAxisPointMethod,
        String mirrorPointDescriptor,
        String mirrorHitMethod,
        String mirrorHitDescriptor,
        String mirrorWidgetOwner,
        String mirrorWidgetMethod,
        String mirrorWidgetDescriptor,
        String mirrorAxisDrawOwner,
        String mirrorAxisDrawMethod,
        String mirrorAxisDrawDescriptor,
        LegacyAxisDraw legacyAxisDraw,
        ToolEligibility toolEligibility,
        SelectedPointMove selectedPointMove,
        LinkedDeletion linkedDeletion) {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_LEGACY_AXIS_DRAW_CALL_DESCRIPTOR = hostSymbol("legacyAxisDrawCallDescriptor");

    private static final String HOST_LEGACY_AXIS_DRAW_CALL_METHOD = hostSymbol("legacyAxisDrawCallMethod");
    private static final String HOST_LEGACY_AXIS_DRAW_CALL_OWNER = hostSymbol("legacyAxisDrawCallOwner");
    private static final String HOST_LEGACY_AXIS_DRAW_ENCLOSING_METHOD = hostSymbol("legacyAxisDrawEnclosingMethod");
    /** Names the reviewed view event dispatcher that can capture axis gestures. */
    public static final String INPUT_OWNER = "com/live2d/cubism/view/context/CEViewContext";

    static final String INPUT_METHOD = "onInputEvent";
    static final String INPUT_DESCRIPTOR = hostSymbol("inputDescriptor");

    /**
     * Exact 5.2.x selector for the native mirror/subtool eligibility predicate.
     *
     * @param method the method
     * @param descriptor the descriptor
     */
    public record ToolEligibility(String method, String descriptor) {}

    /**
     * Exact 5.2.x selected-point movement loop that 5.3.x extends with counterparts.
     *
     * @param owner the owner
     * @param method the method
     * @param descriptor the descriptor
     */
    public record SelectedPointMove(String owner, String method, String descriptor) {}

    /**
     * Selectors for the 5.0/5.1 axis-draw weave. These generations inline the
     * mirror-axis draw inside the guide-rendering pass {@code C()} instead of a
     * dedicated {@code a(F,Z,F,CColor)V} method, so the transformer intercepts
     * the {@code callOrdinal}-th matching draw-line call inside that pass.
     *
     * @param enclosingOwner the enclosing owner
     * @param enclosingMethod the enclosing method
     * @param enclosingDescriptor the enclosing descriptor
     * @param callOwner the call owner
     * @param callMethod the call method
     * @param callDescriptor the call descriptor
     * @param callOrdinal the call ordinal
     */
    public record LegacyAxisDraw(
            String enclosingOwner,
            String enclosingMethod,
            String enclosingDescriptor,
            String callOwner,
            String callMethod,
            String callDescriptor,
            int callOrdinal) {}

    /**
     * Selectors for mirror-linked deletion, which Cubism ships natively on 5.3.x.
     * Null on hosts that already have it, so the transformer never double-applies.
     *
     * <p>Each action names the enclosing method to transform plus the inner call to
     * intercept inside it. Interception is used rather than a fixed offset so the
     * injected step lands exactly where the host is about to delete.
     *
     * @param pointActionOwner the point action owner
     * @param pointActionMethod the point action method
     * @param pointActionDescriptor the point action descriptor
     * @param pointDeleteOwner the point delete owner
     * @param pointDeleteMethod the point delete method
     * @param pointDeleteDescriptor the point delete descriptor
     * @param edgeActionOwner the edge action owner
     * @param edgeActionMethod the edge action method
     * @param edgeActionDescriptor the edge action descriptor
     * @param edgeUndoOwner the edge undo owner
     * @param edgeUndoMethod the edge undo method
     * @param edgeUndoDescriptor the edge undo descriptor
     * @param edgeRemoveOwner the edge remove owner
     * @param edgeRemoveMethod the edge remove method
     * @param edgeRemoveDescriptor the edge remove descriptor
     * @param eraserActionOwner the eraser action owner
     * @param eraserActionMethod the eraser action method
     * @param eraserActionDescriptor the eraser action descriptor
     * @param eraserRemoveOwner the eraser remove owner
     * @param eraserRemoveMethod the eraser remove method
     * @param eraserRemoveDescriptor the eraser remove descriptor
     * @param eraserPointRemoveOwner the eraser point remove owner
     * @param eraserPointRemoveMethod the eraser point remove method
     * @param eraserPointRemoveDescriptor the eraser point remove descriptor
     */
    public record LinkedDeletion(
            String pointActionOwner,
            String pointActionMethod,
            String pointActionDescriptor,
            String pointDeleteOwner,
            String pointDeleteMethod,
            String pointDeleteDescriptor,
            String edgeActionOwner,
            String edgeActionMethod,
            String edgeActionDescriptor,
            String edgeUndoOwner,
            String edgeUndoMethod,
            String edgeUndoDescriptor,
            String edgeRemoveOwner,
            String edgeRemoveMethod,
            String edgeRemoveDescriptor,
            String eraserActionOwner,
            String eraserActionMethod,
            String eraserActionDescriptor,
            String eraserRemoveOwner,
            String eraserRemoveMethod,
            String eraserRemoveDescriptor,
            String eraserPointRemoveOwner,
            String eraserPointRemoveMethod,
            String eraserPointRemoveDescriptor) {}

    /**
     * Keeps the twelve-argument shape used by hosts that need no linked-deletion backport.
     *
     * @param meshEditorOwner the mesh editor owner
     * @param mirrorPointMethod the mirror point method
     * @param mirrorAxisPointMethod the mirror axis point method
     * @param mirrorPointDescriptor the mirror point descriptor
     * @param mirrorHitMethod the mirror hit method
     * @param mirrorHitDescriptor the mirror hit descriptor
     * @param mirrorWidgetOwner the mirror widget owner
     * @param mirrorWidgetMethod the mirror widget method
     * @param mirrorWidgetDescriptor the mirror widget descriptor
     * @param mirrorAxisDrawOwner the mirror axis draw owner
     * @param mirrorAxisDrawMethod the mirror axis draw method
     * @param mirrorAxisDrawDescriptor the mirror axis draw descriptor
     */
    public MeshMirrorHostProfile(
            final String meshEditorOwner,
            final String mirrorPointMethod,
            final String mirrorAxisPointMethod,
            final String mirrorPointDescriptor,
            final String mirrorHitMethod,
            final String mirrorHitDescriptor,
            final String mirrorWidgetOwner,
            final String mirrorWidgetMethod,
            final String mirrorWidgetDescriptor,
            final String mirrorAxisDrawOwner,
            final String mirrorAxisDrawMethod,
            final String mirrorAxisDrawDescriptor) {
        this(
                meshEditorOwner,
                mirrorPointMethod,
                mirrorAxisPointMethod,
                mirrorPointDescriptor,
                mirrorHitMethod,
                mirrorHitDescriptor,
                mirrorWidgetOwner,
                mirrorWidgetMethod,
                mirrorWidgetDescriptor,
                mirrorAxisDrawOwner,
                mirrorAxisDrawMethod,
                mirrorAxisDrawDescriptor,
                null,
                null,
                null,
                null);
    }

    /**
     * Reviewed generations sharing one obfuscation family. The mirror selectors are identical
     * across all of them; the {@code mesh-mirror} target-class table states the guide context and
     * whether the generation needs the axis-draw or linked-deletion weave.
     */
    private static final String TABLE = "mesh-mirror";

    /** Table value id naming the guide-rendering view context of the generation. */
    private static final String GUIDE_CONTEXT_OWNER_VALUE = "guideContextOwner";

    /** Table flag id reporting whether the guide pass inlines the mirror-axis draw. */
    private static final String LEGACY_AXIS_DRAW_FLAG = "legacyAxisDraw";

    /** Table flag id reporting whether the generation needs the linked-deletion backport. */
    private static final String LINKED_DELETION_BACKPORT_FLAG = "linkedDeletion";

    /** Table value id naming the native 5.3.x discriminator method on {@link #MIRROR_WIDGET_OWNER}. */
    private static final String NATIVE_DISCRIMINATOR_METHOD_VALUE = "nativeDiscriminatorMethod";

    /** Table value id naming the descriptor of {@link #NATIVE_DISCRIMINATOR_METHOD_VALUE}. */
    private static final String NATIVE_DISCRIMINATOR_DESCRIPTOR_VALUE = "nativeDiscriminatorDescriptor";

    /**
     * Returns the exact reviewed selector profile for the artifact, if it is supported.
     *
     * @param artifact the artifact
     * @return the for artifact
     */
    public static Optional<MeshMirrorHostProfile> forArtifact(final HostArtifactDigest artifact) {
        return ReviewedHostArtifacts.cubismVersionOf(artifact).flatMap(MeshMirrorHostProfile::forReviewedVersion);
    }

    /**
     * Returns the reviewed selector profile for a declared reviewed version,
     * independently of the whole-artifact digest. Callers must still verify the
     * pinned class digests in {@link #targetClasses()} against the actual
     * artifact — the version alone is never proof.
     *
     * @param version the version
     * @return the for reviewed version
     */
    public static Optional<MeshMirrorHostProfile> forReviewedVersion(final String version) {
        Objects.requireNonNull(version, "version");
        if (!TargetClassTable.load(TABLE).containsKey(version)) {
            return Optional.empty();
        }
        return Optional.of(reviewedProfile(version));
    }

    /**
     * Target classes this hook transforms or calls into, keyed by internal name,
     * for every reviewed generation. The 5.2.x generations additionally name the
     * linked-deletion action and edit-mode classes their backport weaves.
     *
     * @return the target classes
     */
    public static Map<String, List<String>> targetClasses() {
        return REVIEWED_CLASSES;
    }

    /**
     * Returns required host method signatures for structural admission of a reviewed version.
     *
     * @param version the version
     * @return the required methods for version
     */
    public static List<ReviewedHostContract.MethodSignatureSpec> requiredMethodsForVersion(final String version) {
        return forReviewedVersion(version)
                .map(profile -> profile.requiredMethods(version))
                .orElse(List.of());
    }

    /**
     * Returns required host method signatures that distinguish this profile across generations.
     *
     * @return the required methods
     */
    public List<ReviewedHostContract.MethodSignatureSpec> requiredMethods() {
        return requiredMethods(null);
    }

    private List<ReviewedHostContract.MethodSignatureSpec> requiredMethods(final String version) {
        final List<ReviewedHostContract.MethodSignatureSpec> methods = new ArrayList<>();
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                meshEditorOwner, mirrorPointMethod, mirrorPointDescriptor));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                meshEditorOwner, mirrorAxisPointMethod, mirrorPointDescriptor));
        methods.add(
                new ReviewedHostContract.MethodSignatureSpec(meshEditorOwner, mirrorHitMethod, mirrorHitDescriptor));
        methods.add(new ReviewedHostContract.MethodSignatureSpec(
                mirrorWidgetOwner, mirrorWidgetMethod, mirrorWidgetDescriptor));
        if (legacyAxisDraw != null) {
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    legacyAxisDraw.enclosingOwner(),
                    legacyAxisDraw.enclosingMethod(),
                    legacyAxisDraw.enclosingDescriptor()));
            if (LEGACY_51_GUIDE_CONTEXT_OWNER.equals(legacyAxisDraw.enclosingOwner())) {
                methods.add(new ReviewedHostContract.MethodSignatureSpec(
                        legacyAxisDraw.enclosingOwner(), LEGACY_51_GUIDE_PREDICATE_METHOD, BOOLEAN_GETTER_DESCRIPTOR));
            }
        } else if (mirrorAxisDrawOwner != null) {
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    mirrorAxisDrawOwner, mirrorAxisDrawMethod, mirrorAxisDrawDescriptor));
        }
        if (toolEligibility != null) {
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    meshEditorOwner, toolEligibility.method(), toolEligibility.descriptor()));
        }
        if (selectedPointMove != null) {
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    selectedPointMove.owner(), selectedPointMove.method(), selectedPointMove.descriptor()));
        }
        if (linkedDeletion != null) {
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    linkedDeletion.pointActionOwner(),
                    linkedDeletion.pointActionMethod(),
                    linkedDeletion.pointActionDescriptor()));
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    linkedDeletion.edgeActionOwner(),
                    linkedDeletion.edgeActionMethod(),
                    linkedDeletion.edgeActionDescriptor()));
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    linkedDeletion.eraserActionOwner(),
                    linkedDeletion.eraserActionMethod(),
                    linkedDeletion.eraserActionDescriptor()));
        } else {
            final String discriminatorMethod = version != null
                    ? TargetClassTable.value(TABLE, version, NATIVE_DISCRIMINATOR_METHOD_VALUE)
                    : TargetClassTable.baselineValue(TABLE, NATIVE_DISCRIMINATOR_METHOD_VALUE);
            final String discriminatorDescriptor = version != null
                    ? TargetClassTable.value(TABLE, version, NATIVE_DISCRIMINATOR_DESCRIPTOR_VALUE)
                    : TargetClassTable.baselineValue(TABLE, NATIVE_DISCRIMINATOR_DESCRIPTOR_VALUE);
            methods.add(new ReviewedHostContract.MethodSignatureSpec(
                    mirrorWidgetOwner, discriminatorMethod, discriminatorDescriptor));
        }
        return List.copyOf(methods);
    }

    private static final Map<String, List<String>> REVIEWED_CLASSES = TargetClassTable.load(TABLE);
    private static final String LEGACY_51_GUIDE_CONTEXT_OWNER = hostSymbol("legacy51GuideContextOwner");
    private static final String LEGACY_51_GUIDE_PREDICATE_METHOD = hostSymbol("legacy51GuidePredicateMethod");
    private static final String BOOLEAN_GETTER_DESCRIPTOR = "()Z";

    /** Palette mirror-edit target of the reviewed mesh-editor tool mode. */
    private static final String MIRROR_POINT_OWNER = hostSymbol("mirrorPointOwner");

    /** Mirror-point write entry point on {@link #MIRROR_POINT_OWNER}. */
    private static final String MIRROR_POINT_METHOD = hostSymbol("mirrorPointMethod");

    /** Mirror-axis point accessor on {@link #MIRROR_POINT_OWNER}. */
    private static final String MIRROR_AXIS_POINT_METHOD = hostSymbol("mirrorAxisPointMethod");

    /** Descriptor of {@link #MIRROR_POINT_METHOD}: reflects one point across the mirror axis. */
    private static final String MIRROR_POINT_DESCRIPTOR =
            "(Lcom/live2d/graphics3d/type/GVector2;)Lcom/live2d/graphics3d/type/GVector2;";

    /** Mirror hit test on {@link #MIRROR_POINT_OWNER}. */
    private static final String MIRROR_HIT_METHOD = hostSymbol("mirrorHitMethod");

    /** Descriptor of {@link #MIRROR_HIT_METHOD}. */
    private static final String MIRROR_HIT_DESCRIPTOR = "(Lcom/live2d/graphics3d/type/GVector2;F)Z";

    /** Mesh-edit tool panel that owns the mirror checkbox. */
    private static final String MIRROR_WIDGET_OWNER =
            "com/live2d/cubism/view/palette/tool/toolMode/meshEditor/ToolPanel_MeshEdit";

    /** Mirror checkbox factory on the mesh-edit tool panel. */
    private static final String MIRROR_WIDGET_METHOD = "createWidgetMirrorEditForMeshEdit";

    /** Descriptor of {@link #MIRROR_WIDGET_METHOD}. */
    private static final String MIRROR_WIDGET_DESCRIPTOR =
            "(Lcom/live2d/ui/control/CCheckBox;)Lcom/live2d/ui/container/CVBox;";

    /** Dedicated mirror-axis draw on the guide-rendering view context from 5.2.00 onward. */
    private static final String MIRROR_AXIS_DRAW_METHOD = hostSymbol("mirrorAxisDrawMethod");

    /** Descriptor of {@link #MIRROR_AXIS_DRAW_METHOD}. */
    private static final String MIRROR_AXIS_DRAW_DESCRIPTOR = "(FZFLcom/live2d/type/CColor;)V";

    /** Native mirror/subtool eligibility predicate the linked-deletion backport guards. */
    private static final ToolEligibility BACKPORT_TOOL_ELIGIBILITY = new ToolEligibility(
            hostSymbol("backportToolEligibilityMethod"), hostSymbol("backportToolEligibilityDescriptor"));

    /** Selected-point movement loop the linked-deletion backport extends with counterparts. */
    private static final SelectedPointMove BACKPORT_SELECTED_POINT_MOVE = new SelectedPointMove(
            hostSymbol("backportSelectedPointMoveOwner"),
            hostSymbol("backportSelectedPointMoveMethod"),
            hostSymbol("backportSelectedPointMoveDescriptor"));

    /** Mirror-linked deletion selectors for hosts that do not delete counterparts natively. */
    private static LinkedDeletion linkedDeletion(final String version) {
        return new LinkedDeletion(
                hostSymbol(version, "backportPointActionOwner"),
                hostSymbol("backportPointActionMethod"),
                hostSymbol("backportPointActionDescriptor"),
                "com/live2d/cubism/doc/modeling/CModelingEditMode_MeshEditor",
                "delete_exe",
                "(Ljava/util/List;Lcom/live2d/undo/GroupUndo;)V",
                hostSymbol(version, "backportEdgeActionOwner"),
                hostSymbol("backportEdgeActionMethod"),
                hostSymbol("backportEdgeActionDescriptor"),
                hostSymbol("backportEdgeUndoOwner"),
                hostSymbol("backportEdgeUndoMethod"),
                "(Ljava/lang/String;)Lcom/live2d/undo/GroupUndo;",
                "com/live2d/graphics3d/editableMesh/GEditableMesh2",
                "removeEdge",
                "(Lcom/live2d/graphics3d/editableMesh/MEdge;)V",
                hostSymbol(version, "backportEraserActionOwner"),
                hostSymbol("backportEraserActionMethod"),
                hostSymbol("backportEraserActionDescriptor"),
                "com/live2d/graphics3d/editableMesh/GEditableMeshHandler",
                hostSymbol("backportEraserRemoveMethod"),
                "(Ljava/util/List;)Lcom/live2d/undo/GroupUndo;",
                "com/live2d/graphics3d/editableMesh/GEditableMeshHandler",
                hostSymbol("backportEraserPointRemoveMethod"),
                "(Ljava/util/List;Z)Lcom/live2d/undo/GroupUndo;");
    }

    /**
     * Returns the profile one table generation declares.
     *
     * <p>The guide context and the two weave decisions come from the {@code mesh-mirror} table, so
     * a newly reviewed host is admitted by data alone. Callers must still verify the pinned
     * classes against the actual artifact; a table row alone does not authorize the hook.</p>
     *
     * @param version reviewed Cubism version the table declares
     * @return the profile of that generation
     * @throws IllegalStateException when the table does not declare the version
     */
    private static MeshMirrorHostProfile reviewedProfile(final String version) {
        final String guideContextOwner = TargetClassTable.value(TABLE, version, GUIDE_CONTEXT_OWNER_VALUE);
        final boolean legacyAxisDraw = TargetClassTable.flag(TABLE, version, LEGACY_AXIS_DRAW_FLAG);
        final boolean linkedDeletionBackport = TargetClassTable.flag(TABLE, version, LINKED_DELETION_BACKPORT_FLAG);
        return new MeshMirrorHostProfile(
                MIRROR_POINT_OWNER,
                MIRROR_POINT_METHOD,
                MIRROR_AXIS_POINT_METHOD,
                MIRROR_POINT_DESCRIPTOR,
                MIRROR_HIT_METHOD,
                MIRROR_HIT_DESCRIPTOR,
                MIRROR_WIDGET_OWNER,
                MIRROR_WIDGET_METHOD,
                MIRROR_WIDGET_DESCRIPTOR,
                legacyAxisDraw ? null : guideContextOwner,
                legacyAxisDraw ? null : MIRROR_AXIS_DRAW_METHOD,
                legacyAxisDraw ? null : MIRROR_AXIS_DRAW_DESCRIPTOR,
                legacyAxisDraw ? legacyAxisDraw(guideContextOwner) : null,
                linkedDeletionBackport ? BACKPORT_TOOL_ELIGIBILITY : null,
                linkedDeletionBackport ? BACKPORT_SELECTED_POINT_MOVE : null,
                linkedDeletionBackport ? linkedDeletion(version) : null);
    }

    /** Returns every reviewed profile in table order, oldest generation first. */
    private static List<MeshMirrorHostProfile> reviewedProfiles() {
        return TargetClassTable.load(TABLE).keySet().stream()
                .map(MeshMirrorHostProfile::reviewedProfile)
                .toList();
    }

    /**
     * Returns the 5.0/5.1 axis-draw weave for a guide context.
     *
     * <p>Those hosts emit the axis line inline inside {@code C()} as the first
     * {@code a/d.a(d, GVector2, GVector2, CColor, F, F, I, Object)V} call, so the transformer
     * intercepts that call instead of a dedicated method.</p>
     */
    private static LegacyAxisDraw legacyAxisDraw(final String guideContextOwner) {
        return new LegacyAxisDraw(
                guideContextOwner,
                HOST_LEGACY_AXIS_DRAW_ENCLOSING_METHOD,
                "()V",
                HOST_LEGACY_AXIS_DRAW_CALL_OWNER,
                HOST_LEGACY_AXIS_DRAW_CALL_METHOD,
                HOST_LEGACY_AXIS_DRAW_CALL_DESCRIPTOR
                        + "Lcom/live2d/graphics3d/type/GVector2;"
                        + "Lcom/live2d/graphics3d/type/GVector2;"
                        + "Lcom/live2d/type/CColor;FFILjava/lang/Object;)V",
                0);
    }

    /**
     * Returns the 5.0/5.1 profile for a fixture guide context.
     *
     * <p>Those generations pass the axis draw inline and still need the linked-deletion backport.
     * Unit fixtures supply their own guide owner, so the owner stays a parameter here.</p>
     *
     * @param guideContextOwner guide-rendering view context of the fixture
     * @return a profile carrying the axis-draw weave and the backport selectors
     */
    static MeshMirrorHostProfile reviewed5051(final String guideContextOwner) {
        final MeshMirrorHostProfile shared = reviewed52();
        return new MeshMirrorHostProfile(
                shared.meshEditorOwner(),
                shared.mirrorPointMethod(),
                shared.mirrorAxisPointMethod(),
                shared.mirrorPointDescriptor(),
                shared.mirrorHitMethod(),
                shared.mirrorHitDescriptor(),
                shared.mirrorWidgetOwner(),
                shared.mirrorWidgetMethod(),
                shared.mirrorWidgetDescriptor(),
                null,
                null,
                null,
                legacyAxisDraw(guideContextOwner),
                shared.toolEligibility(),
                shared.selectedPointMove(),
                shared.linkedDeletion());
    }

    /**
     * Returns the newest reviewed profile.
     *
     * <p>5.3.x deletes mirror counterparts natively, so it carries no backport selectors. Unit
     * fixtures need one admitted profile without a host artifact.</p>
     */
    static MeshMirrorHostProfile reviewed52And53() {
        final List<String> versions = List.copyOf(TargetClassTable.load(TABLE).keySet());
        return reviewedProfile(versions.get(versions.size() - 1));
    }

    /**
     * Returns the newest reviewed generation that still needs the linked-deletion backport.
     *
     * <p>5.2.x keeps the dedicated axis draw and gains the backport; that combination separates it
     * from the 5.0/5.1 axis-draw weave and the native 5.3 deletion.</p>
     */
    static MeshMirrorHostProfile reviewed52() {
        MeshMirrorHostProfile match = null;
        for (final MeshMirrorHostProfile profile : reviewedProfiles()) {
            if (profile.linkedDeletion() != null && profile.legacyAxisDraw() == null) {
                match = profile;
            }
        }
        if (match == null) {
            throw new IllegalStateException("mesh-mirror table declares no linked-deletion generation");
        }
        return match;
    }
}
