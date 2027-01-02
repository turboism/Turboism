package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact selector tuple for the Warp Deformer temporary-handler drag tick, recovered
 * from the reviewed Cubism 5.2.x and 5.3.x artifacts by disassembly.
 *
 * <p>Two injection points cover the two known Warp control-point editing flows:</p>
 * <ul>
 *   <li>{@code WarpPointRef.moveToOnLocal(GVector2, float)} — the converged doc-level
 *       write of the deformer-edit flows; the bridge sees the point reference, the
 *       local target and the blend weight inside the gesture's undo envelope.</li>
 *   <li>{@code temporaryHandler.a.b(GVector2, aG)} — the drag-tick dispatcher of the
 *       dedicated bend (temporary handler) tool; the bridge sees the handler, the
 *       drag position and the modifier-carrying event.</li>
 *   <li>{@code doc.selection.PointSelector.add(IPointRef, float, boolean)} and
 *       {@code setWeight(IPointRef, float)} — the converged writes of every
 *       weighted-selection flow, including the Brush Selection Tool; the bridge
 *       sees the selector, the point reference and the incoming weight inside
 *       the caller's selection/undo envelope.</li>
 * </ul>
 *
 * <p>The strip selectors differ between obfuscation generations: the mount pass is
 * {@code L()V} on 5.2.x and {@code R()V} on 5.3.x — 5.2's own {@code R()}
 * is an unrelated delegate, so the mount name, the strip class, the icon-button
 * group field and the green drag-delta accessor all come from the {@code warp-alt-mirror}
 * target-class table rather than from Java version branches.</p>
 *
 * <p>These profiles supply reviewed selector contracts. Runtime binding verifies
 * each candidate's pinned classes against the actual host artifact; a declaration
 * or a profile lookup alone does not authorize the hook.</p>
 *
 * @param pointMoveOwner the point move owner
 * @param pointMoveMethod the point move method
 * @param pointMoveDescriptor the point move descriptor
 * @param dragTickOwner the drag tick owner
 * @param dragTickMethod the drag tick method
 * @param dragTickDescriptor the drag tick descriptor
 * @param stripOwner the strip owner
 * @param stripMountMethod the strip mount method
 * @param stripMountDescriptor the strip mount descriptor
 * @param stripLayoutMethod the strip layout method
 * @param stripLayoutDescriptor the strip layout descriptor
 * @param greenTickOwner the green tick owner
 * @param greenTickMethod the green tick method
 * @param greenTickDescriptor the green tick descriptor
 * @param weightWriteOwner the weight write owner
 * @param weightAddMethod the weight add method
 * @param weightAddDescriptor the weight add descriptor
 * @param weightSetMethod the weight set method
 * @param weightSetDescriptor the weight set descriptor
 * @param actionDispatchOwner the action dispatch owner
 * @param actionDispatchMethod the action dispatch method
 * @param actionDispatchDescriptor the action dispatch descriptor
 * @param actionClaimMethod the action claim method
 * @param actionClaimDescriptor the action claim descriptor
 * @param inputIngressOwner the input ingress owner
 * @param inputIngressMethod the input ingress method
 * @param inputIngressDescriptor the input ingress descriptor
 * @param stripGroupField the strip group field
 * @param greenDeltaMethod the green delta method
 */
public record WarpAltMirrorHostProfile(
        String pointMoveOwner,
        String pointMoveMethod,
        String pointMoveDescriptor,
        String dragTickOwner,
        String dragTickMethod,
        String dragTickDescriptor,
        String stripOwner,
        String stripMountMethod,
        String stripMountDescriptor,
        String stripLayoutMethod,
        String stripLayoutDescriptor,
        String greenTickOwner,
        String greenTickMethod,
        String greenTickDescriptor,
        String weightWriteOwner,
        String weightAddMethod,
        String weightAddDescriptor,
        String weightSetMethod,
        String weightSetDescriptor,
        String actionDispatchOwner,
        String actionDispatchMethod,
        String actionDispatchDescriptor,
        String actionClaimMethod,
        String actionClaimDescriptor,
        String inputIngressOwner,
        String inputIngressMethod,
        String inputIngressDescriptor,
        String stripGroupField,
        String greenDeltaMethod) {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_ACTION_CLAIM_DESCRIPTOR_PREFIX = hostSymbol("actionClaimDescriptorPrefix");

    private static final String HOST_ACTION_CLAIM_DESCRIPTOR_SUFFIX = hostSymbol("actionClaimDescriptorSuffix");
    private static final String HOST_ACTION_DISPATCH_DESCRIPTOR = hostSymbol("actionDispatchDescriptor");
    private static final String HOST_DRAG_TICK_DESCRIPTOR_SUFFIX = hostSymbol("dragTickDescriptorSuffix");
    private static final String HOST_DRAG_TICK_METHOD = hostSymbol("dragTickMethod");
    private static final String HOST_GREEN_TICK_DESCRIPTOR = hostSymbol("greenTickDescriptor");
    private static final String HOST_GREEN_TICK_METHOD = hostSymbol("greenTickMethod");
    private static final String HOST_INPUT_INGRESS_DESCRIPTOR = hostSymbol("inputIngressDescriptor");
    private static final String HOST_STRIP_ICON_SET_OWNER = hostSymbol("stripIconSetOwner");
    private static final String HOST_STRIP_LAYOUT_DESCRIPTOR_PREFIX = hostSymbol("stripLayoutDescriptorPrefix");
    private static final String HOST_STRIP_LAYOUT_METHOD = hostSymbol("stripLayoutMethod");
    /**
     * Returns the native ArtMesh point-movement hook owner.
     *
     * @return the art mesh move owner
     */
    public String artMeshMoveOwner() {
        return "com/live2d/cubism/doc/model/drawable/artMesh/MeshPointRefEx";
    }

    /**
     * Stable manager accessor; its read-only bytecode is checked before dispatch is patched.
     *
     * @return the action view method
     */
    public String actionViewMethod() {
        return "getViewContext";
    }

    /**
     * Exact return descriptor of the admitted action-manager view getter.
     *
     * @return the action view descriptor
     */
    public String actionViewDescriptor() {
        return "()Lcom/live2d/cubism/view/context/CEViewContext;";
    }

    /**
     * Native Bezier drag delta; 5.3.04 moved this vector accessor from aH to aK.
     *
     * @return the green delta method
     */
    @Override
    public String greenDeltaMethod() {
        return greenDeltaMethod;
    }

    /**
     * Field name of the strip's left tool button group list.
     * In 5.0.00–5.2.03 (stripMountMethod="L"), this field is "E".
     * In 5.3.00–5.3.04 (stripMountMethod="R"), this field is "H".
     *
     * @return the strip group field
     */
    @Override
    public String stripGroupField() {
        return stripGroupField;
    }

    /**
     * Returns the internal owner name of the 7-slot icon set class.
     *
     * @return the strip icon set owner
     */
    public String stripIconSetOwner() {
        return HOST_STRIP_ICON_SET_OWNER;
    }

    /** Target-class table carrying the reviewed class scope and every version-varying name. */
    private static final String TABLE = "warp-alt-mirror";

    /** Table value id naming the strip class of the reviewed generation. */
    private static final String STRIP_OWNER_VALUE = "stripOwner";

    /** Table value id naming the strip view-context mount pass. */
    private static final String STRIP_MOUNT_METHOD_VALUE = "stripMountMethod";

    /** Table value id naming the strip field holding the left tool button group list. */
    private static final String STRIP_GROUP_FIELD_VALUE = "stripGroupField";

    /** Table value id naming the native Bezier drag-delta accessor of the modifier event. */
    private static final String GREEN_DELTA_METHOD_VALUE = "greenDeltaMethod";

    /**
     * Returns the exact reviewed selector profile for the artifact, if it is supported.
     *
     * @param artifact the artifact
     * @return the for artifact
     */
    public static Optional<WarpAltMirrorHostProfile> forArtifact(final HostArtifactDigest artifact) {
        return ReviewedHostArtifacts.cubismVersionOf(artifact).flatMap(WarpAltMirrorHostProfile::forReviewedVersion);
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
    public static Optional<WarpAltMirrorHostProfile> forReviewedVersion(final String version) {
        Objects.requireNonNull(version, "version");
        if (!TargetClassTable.load(TABLE).containsKey(version)) {
            return Optional.empty();
        }
        return Optional.of(reviewedProfile(version));
    }

    /**
     * Target classes this hook transforms, keyed by internal name, for every
     * reviewed generation. A repackaged reviewed artifact — or any host whose
     * declared identity is not a reviewed release — is admissible only when every
     * class entry of exactly one distinct contract matches.
     *
     * @return the target classes
     */
    public static Map<String, List<String>> targetClasses() {
        return REVIEWED_CLASSES;
    }

    private static final String WARP_POINT_REF = "com/live2d/cubism/doc/model/deformer/warp/WarpPointRef";
    private static final String DRAG_TICK = hostSymbol("dragTickOwner");
    private static final String GREEN_TICK = hostSymbol("greenTickOwner");
    private static final String POINT_SELECTOR = "com/live2d/doc/selection/PointSelector";
    private static final String ACTION_DISPATCH = "com/live2d/cubism/view/context/actionManager/CEActionManager";
    private static final String INPUT_INGRESS = "com/live2d/cubism/view/context/CEViewContext";

    private static final Map<String, List<String>> REVIEWED_CLASSES = TargetClassTable.load(TABLE);

    /**
     * Returns the profile one table generation declares.
     *
     * <p>Every selector that changed between obfuscation generations comes from the table, so a
     * newly reviewed host is admitted by data alone. Callers must still verify the pinned classes
     * against the actual artifact; a table row alone does not authorize the hook.</p>
     *
     * @param version reviewed Cubism version the table declares
     * @return the profile of that generation
     * @throws IllegalStateException when the table does not declare the version
     */
    private static WarpAltMirrorHostProfile reviewedProfile(final String version) {
        return new WarpAltMirrorHostProfile(
                WARP_POINT_REF,
                "moveToOnLocal",
                "(Lcom/live2d/graphics3d/type/GVector2;F)V",
                DRAG_TICK,
                HOST_DRAG_TICK_METHOD,
                "(Lcom/live2d/graphics3d/type/GVector2;" + HOST_DRAG_TICK_DESCRIPTOR_SUFFIX,
                TargetClassTable.value(TABLE, version, STRIP_OWNER_VALUE),
                TargetClassTable.value(TABLE, version, STRIP_MOUNT_METHOD_VALUE),
                "()V",
                HOST_STRIP_LAYOUT_METHOD,
                HOST_STRIP_LAYOUT_DESCRIPTOR_PREFIX + "Lcom/live2d/graphics3d/entity/GEntity;)V",
                GREEN_TICK,
                HOST_GREEN_TICK_METHOD,
                HOST_GREEN_TICK_DESCRIPTOR,
                POINT_SELECTOR,
                "add",
                "(Lcom/live2d/doc/selection/IPointRef;FZ)Z",
                "setWeight",
                "(Lcom/live2d/doc/selection/IPointRef;F)V",
                ACTION_DISPATCH,
                "mouseAction",
                HOST_ACTION_DISPATCH_DESCRIPTOR,
                "setCurrentAction",
                HOST_ACTION_CLAIM_DESCRIPTOR_PREFIX + HOST_ACTION_CLAIM_DESCRIPTOR_SUFFIX,
                INPUT_INGRESS,
                "onInputEvent_exe",
                HOST_INPUT_INGRESS_DESCRIPTOR,
                TargetClassTable.value(TABLE, version, STRIP_GROUP_FIELD_VALUE),
                TargetClassTable.value(TABLE, version, GREEN_DELTA_METHOD_VALUE));
    }

    /** Returns every reviewed profile in table order, oldest generation first. */
    private static List<WarpAltMirrorHostProfile> reviewedProfiles() {
        return TargetClassTable.load(TABLE).keySet().stream()
                .map(WarpAltMirrorHostProfile::reviewedProfile)
                .toList();
    }

    /**
     * Returns the earliest reviewed strip generation.
     *
     * <p>Callers that model the pre-5.3 strip layout need one admitted profile without a host
     * artifact. The 5.0 jars carry the same members as the 5.2.03 generation.</p>
     */
    static WarpAltMirrorHostProfile reviewed5203() {
        return reviewedProfiles().get(0);
    }

    /**
     * Returns the newest reviewed generation that keeps the earliest generation's strip class.
     *
     * <p>The 5.3.04 relocation separates it, and callers that model the unrelocated strip stay on
     * this generation.</p>
     */
    static WarpAltMirrorHostProfile reviewed5302And5303() {
        final List<WarpAltMirrorHostProfile> profiles = reviewedProfiles();
        final String sharedStrip = profiles.get(0).stripOwner();
        WarpAltMirrorHostProfile match = null;
        for (final WarpAltMirrorHostProfile profile : profiles) {
            if (profile.stripOwner().equals(sharedStrip)) {
                match = profile;
            }
        }
        if (match == null) {
            throw new IllegalStateException("warp-alt-mirror table declares no unrelocated strip class");
        }
        return match;
    }
}
