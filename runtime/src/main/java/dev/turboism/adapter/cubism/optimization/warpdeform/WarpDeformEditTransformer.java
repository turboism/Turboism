package dev.turboism.adapter.cubism.optimization.warpdeform;

import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.CONTRACT_ID;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.LIST_OWNER;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.countBufferUploadsInSelectedPoint;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.detectActionMethod;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.detectLegacyOverlayMethod;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.inspectActionAnchors;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.inspectCopyOfAndMaxLocal;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.inspectFloat2AllocsAndMaxLocal;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.inspectSelectionDrawMethod;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.inspectSoftSelection;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.scratchAllocator;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditMethodCatalog.fixedMethodsFor;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.EditSubtreeCoreWeavers;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.EditSubtreeEpochAndKeyformWeavers;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.EditSubtreeSelectionWeavers;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformCoreMethodAdapters;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ActionLegacyAnchors;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ActionOffsetAnchors;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ActionTransformAnchors;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.SelectionDrawScan;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.SoftSelectionAnchor;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditMethodCatalog.MethodKey;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditMethodCatalog.MethodSpec;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformOverlayAndBrushAdapters;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Rewrites reviewed warp-deformer, Bezier grid, overlay draw, and deform-brush classes across Cubism 5.0–5.3.
 *
 * <p>Every rewritten class verifies exact loader, code-source archive, and {@link ReviewedMethodShape}
 * equality against reviewed reference bytes before transforming any method. Never touches
 * {@code WarpDeformer_Draw.drawNormalPoint} so it composes cleanly with normal-point elision.</p>
 */
public final class WarpDeformEditTransformer implements ClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final int EXPECTED_SELECTED_BUFFER_UPLOADS = 2;
    private static final int EXPECTED_WARP_SOURCE_COPY_OF_SITES = 1;
    private static final int EXPECTED_ROT_TRANSFORM_SCRATCH_SITES = 6;
    private static final int EXPECTED_ROT_HELPER_SCRATCH_SITES = 3;
    private static final int EXPECTED_SELECTION_MESH_UPDATE_SITES = 1;

    private static final String MH_FORM_IS_INSIDE_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)I";
    private static final String MH_CANVAS_TO_LOCAL_DESC = "(Ljava/lang/Object;[F[FI)Z";
    private static final String MH_CORNER_TRIANGLE_DESC = "(Ljava/lang/Object;[FIIFFLjava/lang/Object;)Z";
    private static final String MH_LINES_DESC = "(Ljava/lang/Object;[FIILjava/lang/Object;Z)Z";
    private static final String MH_EXT_BEZIER_DRAG_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;II[F)Ljava/util/List;";
    private static final String MH_EXT_COONS_EVAL_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;FF)Ljava/lang/Object;";
    private static final String MH_EXT_COONS_INVERT_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;FF)"
                    + "Ljava/lang/Object;";
    private static final String MH_EXT_BICUBIC_EVAL_DESC = "([FIIFF)Ljava/lang/Object;";
    private static final String EXT_RESULT_J_OWNER = OptimizationDeformHostNames.extResultJOwnerDefault();

    private final ClassLoader loader;
    private final Path artifact;
    private final WarpDeformEditTarget target;
    private final Map<String, List<MethodSpec>> specsByOwner;
    private final Map<MethodKey, List<String>> referenceShapes;
    private final Map<String, Integer> matchesByOwner = new ConcurrentHashMap<>();
    private final SoftSelectionAnchor softSelectionAnchor;
    private final ActionLegacyAnchors actionLegacyAnchors;
    private final ActionOffsetAnchors actionOffsetAnchors;
    private final String resolvedOverlayMethodName;
    private final String selectionViewOwner;
    private final String resolvedSelectionDrawMethodName;
    private final SelectionDrawScan selectionDrawScan;
    private final int rotTransformNextFreeLocal;
    private final int rotHelperNextFreeLocal;
    private volatile String failure;

    /**
     * Builds a transformer pinned to one reviewed {@link WarpDeformEditTarget} and reference class map.
     *
     * @param loader host loader permitted to receive rewrites
     * @param artifact reviewed Cubism JAR path matched via protection-domain code source
     * @param references unmodified reference bytecode keyed by internal class name
     * @param target resolved target descriptor for the artifact
     * @throws IllegalArgumentException when any reviewed method or structural anchor is absent
     */
    public WarpDeformEditTransformer(
            final ClassLoader loader,
            final Path artifact,
            final Map<String, byte[]> references,
            final WarpDeformEditTarget target) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.target = Objects.requireNonNull(target, "target");
        Objects.requireNonNull(references, "references");

        final Map<String, List<MethodSpec>> specs = new LinkedHashMap<>();
        final Map<MethodKey, List<String>> shapes = new LinkedHashMap<>();
        SoftSelectionAnchor resolvedSoftAnchor = null;
        ActionTransformAnchors resolvedActionAnchors = new ActionTransformAnchors(
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        String detectedOverlayMethod = WarpDeformEditTarget.OVERLAY_HELPER_METHOD;
        final String expectedSelectionOwner =
                WarpDeformEditTarget.LEGACY_OVERLAY_VIEW_OWNER.equals(target.overlayOwner())
                        ? WarpDeformEditTarget.LEGACY_OVERLAY_VIEW_OWNER
                        : WarpDeformEditTarget.OVERLAY_VIEW_OWNER;
        String detectedSelectionMethod = null;
        SelectionDrawScan resolvedSelScan = null;
        int rotTransformFreeLocal = 16;
        int rotHelperFreeLocal = 14;

        for (final String owner : target.targetClasses()) {
            final byte[] refBytes = references.get(owner);
            if (refBytes == null) {
                throw new IllegalArgumentException("missing reference bytes for " + owner);
            }
            final List<MethodSpec> ownerMethods;
            if (WarpDeformEditTarget.WARP_DRAW_OWNER.equals(owner)) {
                resolvedSoftAnchor = inspectSoftSelection(refBytes);
                if (resolvedSoftAnchor == null) {
                    throw new IllegalArgumentException("drawSoftSelection anchor absent in " + owner);
                }
                ownerMethods = List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.DRAW_CORNER_TRIANGLE_METHOD,
                                WarpDeformEditTarget.DRAW_CORNER_TRIANGLE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DRAW_MAJOR_LINES_METHOD,
                                WarpDeformEditTarget.DRAW_MAJOR_LINES_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DRAW_DETAIL_LINES_METHOD,
                                WarpDeformEditTarget.DRAW_DETAIL_LINES_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DRAW_SELECTED_POINT_METHOD,
                                WarpDeformEditTarget.DRAW_SELECTED_POINT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DRAW_SOFT_SELECTION_METHOD, resolvedSoftAnchor.descriptor()));
                if (countBufferUploadsInSelectedPoint(refBytes) != EXPECTED_SELECTED_BUFFER_UPLOADS) {
                    throw new IllegalArgumentException("drawSelectedPoint buffer upload count mismatch");
                }
            } else if (owner.startsWith(WarpDeformEditTarget.ACTION_PACKAGE_PREFIX)) {
                final MethodSpec actionMethod = detectActionMethod(refBytes);
                if (actionMethod == null) {
                    throw new IllegalArgumentException("action float method absent in " + owner);
                }
                resolvedActionAnchors = inspectActionAnchors(owner, actionMethod, refBytes, resolvedActionAnchors);
                ownerMethods = List.of(actionMethod);
            } else if (target.updaterOwner().equals(owner)) {
                ownerMethods = List.of(
                        new MethodSpec(WarpDeformEditTarget.UPDATE_MODEL_METHOD, target.coreUpdateDescriptor()),
                        new MethodSpec(WarpDeformEditTarget.UPDATE_MODEL_METHOD, target.artMeshAppearanceDescriptor()));
            } else if (target.overlayOwner().equals(owner) || expectedSelectionOwner.equals(owner)) {
                final java.util.ArrayList<MethodSpec> viewMethods = new java.util.ArrayList<>();
                if (target.overlayOwner().equals(owner)) {
                    detectedOverlayMethod = WarpDeformEditTarget.LEGACY_OVERLAY_VIEW_OWNER.equals(owner)
                            ? detectLegacyOverlayMethod(refBytes)
                            : WarpDeformEditTarget.OVERLAY_HELPER_METHOD;
                    if (detectedOverlayMethod == null) {
                        throw new IllegalArgumentException("legacy overlay loop method absent in " + owner);
                    }
                    viewMethods.add(new MethodSpec(detectedOverlayMethod, target.overlayMethodDescriptor()));
                }
                if (expectedSelectionOwner.equals(owner)) {
                    resolvedSelScan = inspectSelectionDrawMethod(refBytes);
                    detectedSelectionMethod = resolvedSelScan == null ? null : resolvedSelScan.methodName();
                    if (detectedSelectionMethod == null) {
                        throw new IllegalArgumentException("updateSelectionDraw method absent in " + owner);
                    }
                    if (resolvedSelScan.newCount() != EXPECTED_SELECTION_MESH_UPDATE_SITES
                            || resolvedSelScan.updateCalls() != EXPECTED_SELECTION_MESH_UPDATE_SITES
                            || resolvedSelScan.setVolatileAfterUpdateCalls() != EXPECTED_SELECTION_MESH_UPDATE_SITES
                            || resolvedSelScan.meshSlot() < 0
                            || resolvedSelScan.packSlot() < 0
                            || resolvedSelScan.selectedSlot() < 0
                            || resolvedSelScan.gluedSlot() < 0) {
                        throw new IllegalArgumentException(
                                "DrawEntity_ArtMesh_Selection selection structure mismatch in "
                                        + owner
                                        + ": "
                                        + resolvedSelScan);
                    }
                    viewMethods.add(
                            new MethodSpec(detectedSelectionMethod, WarpDeformEditTarget.SELECTION_DRAW_DESCRIPTOR));
                }
                ownerMethods = List.copyOf(viewMethods);
            } else {
                ownerMethods = fixedMethodsFor(owner);
                if (WarpDeformEditTarget.WARP_SOURCE_OWNER.equals(owner)) {
                    final int[] scan = inspectCopyOfAndMaxLocal(
                            refBytes,
                            WarpDeformEditTarget.WARP_SOURCE_REINIT_METHOD,
                            WarpDeformEditTarget.WARP_SOURCE_REINIT_DESCRIPTOR);
                    if (scan[0] != EXPECTED_WARP_SOURCE_COPY_OF_SITES) {
                        throw new IllegalArgumentException(
                                "CWarpDeformerSource.reinitInstance Arrays.copyOf count mismatch: " + scan[0]);
                    }
                } else if (WarpDeformEditTarget.ROT_FORM_OWNER.equals(owner)) {
                    final int[] scan = inspectFloat2AllocsAndMaxLocal(
                            refBytes,
                            WarpDeformEditTarget.ROT_TRANSFORM_EXE_METHOD,
                            WarpDeformEditTarget.ROT_TRANSFORM_EXE_DESCRIPTOR);
                    if (scan[0] != EXPECTED_ROT_TRANSFORM_SCRATCH_SITES) {
                        throw new IllegalArgumentException(
                                "CRotationDeformerForm.transform_exe float[2] count mismatch: " + scan[0]);
                    }
                    rotTransformFreeLocal = scan[1];
                } else if (WarpDeformEditTarget.ROT_HELPER_OWNER.equals(owner)) {
                    final int[] scan = inspectFloat2AllocsAndMaxLocal(
                            refBytes,
                            WarpDeformEditTarget.ROT_HELPER_METHOD,
                            WarpDeformEditTarget.ROT_HELPER_DESCRIPTOR);
                    if (scan[0] != EXPECTED_ROT_HELPER_SCRATCH_SITES) {
                        throw new IllegalArgumentException(
                                OptimizationDeformHostNames.WARP_DEFORM_EDIT_MEMBER_FRAGMENT + scan[0]);
                    }
                    rotHelperFreeLocal = scan[1];
                }
            }
            specs.put(owner, ownerMethods);
            final ReviewedMethodShape.ClassShapes ownerShapes = ReviewedMethodShape.inspectClass(refBytes, owner);
            for (final MethodSpec spec : ownerMethods) {
                final List<String> shape = ownerShapes.read(spec.name(), spec.descriptor());
                if (shape == null) {
                    throw new IllegalArgumentException(
                            "reviewed method absent: " + owner + "." + spec.name() + spec.descriptor());
                }
                shapes.put(new MethodKey(owner, spec.name(), spec.descriptor()), shape);
            }
        }
        this.specsByOwner = Map.copyOf(specs);
        this.referenceShapes = Map.copyOf(shapes);
        this.softSelectionAnchor = Objects.requireNonNull(resolvedSoftAnchor);
        final Map<String, String> tableValues = TargetClassTable.values(CONTRACT_ID, target.version());
        final String legacyOwner = tableValues.get("actionLegacyOwner");
        if (legacyOwner != null) {
            final String legacyHelperOwner = tableValues.get("actionLegacyHelperOwner");
            final String legacyHelperFieldName = tableValues.get("actionLegacyHelperFieldName");
            final String legacyHelperFieldDesc = tableValues.get("actionLegacyHelperFieldDesc");
            final String legacyHelperMethodName = tableValues.get("actionLegacyHelperMethodName");
            final String legacyHelperMethodDesc = tableValues.get("actionLegacyHelperMethodDesc");
            final String legacySampleMethodName = tableValues.get("actionLegacySampleMethodName");
            final String legacySampleMethodDesc = tableValues.get("actionLegacySampleMethodDesc");
            if (legacyHelperOwner == null
                    || legacyHelperFieldName == null
                    || legacyHelperFieldDesc == null
                    || legacyHelperMethodName == null
                    || legacyHelperMethodDesc == null
                    || legacySampleMethodName == null
                    || legacySampleMethodDesc == null) {
                throw new IllegalArgumentException(
                        "missing legacy action helper table entries for " + target.version());
            }
            if (!legacyHelperOwner.equals(resolvedActionAnchors.helperFieldOwner())
                    || !legacyHelperFieldName.equals(resolvedActionAnchors.helperFieldName())
                    || !legacyHelperFieldDesc.equals(resolvedActionAnchors.helperFieldDesc())
                    || !legacyHelperOwner.equals(resolvedActionAnchors.helperCallOwner())
                    || !legacyHelperMethodName.equals(resolvedActionAnchors.helperCallName())
                    || !legacyHelperMethodDesc.equals(resolvedActionAnchors.helperCallDesc())
                    || !legacySampleMethodName.equals(resolvedActionAnchors.sampleMethodName())
                    || !legacySampleMethodDesc.equals(resolvedActionAnchors.sampleMethodDesc())) {
                throw new IllegalArgumentException(
                        "legacy action anchor mismatch against target table for " + target.version());
            }
            this.actionLegacyAnchors = new ActionLegacyAnchors(
                    legacyOwner,
                    legacyHelperOwner,
                    legacyHelperFieldName,
                    legacyHelperFieldDesc,
                    legacyHelperOwner,
                    legacyHelperMethodName,
                    legacyHelperMethodDesc,
                    legacySampleMethodName,
                    legacySampleMethodDesc);
        } else {
            this.actionLegacyAnchors = null;
        }
        final String offsetOwner = tableValues.get("actionOffsetOwner");
        if (offsetOwner != null) {
            final String offsetFieldName = tableValues.get("actionOffsetFieldName");
            final String offsetFieldDesc = tableValues.get("actionOffsetFieldDesc");
            final String offsetGetterOwner = tableValues.get("actionOffsetGetterOwner");
            final String offsetGetterName = tableValues.get("actionOffsetGetterName");
            final String offsetGetterDesc = tableValues.get("actionOffsetGetterDesc");
            if (offsetFieldName == null
                    || offsetFieldDesc == null
                    || offsetGetterOwner == null
                    || offsetGetterName == null
                    || offsetGetterDesc == null) {
                throw new IllegalArgumentException("missing offset action table entries for " + target.version());
            }
            if (!offsetOwner.equals(resolvedActionAnchors.offsetOwner())
                    || !offsetFieldName.equals(resolvedActionAnchors.offsetFieldName())
                    || !offsetFieldDesc.equals(resolvedActionAnchors.offsetFieldDesc())
                    || !offsetGetterOwner.equals(resolvedActionAnchors.offsetGetterOwner())
                    || !offsetGetterName.equals(resolvedActionAnchors.offsetGetterName())
                    || !offsetGetterDesc.equals(resolvedActionAnchors.offsetGetterDesc())) {
                throw new IllegalArgumentException(
                        "offset action anchor mismatch against target table for " + target.version());
            }
            this.actionOffsetAnchors = new ActionOffsetAnchors(
                    offsetOwner,
                    offsetFieldName,
                    offsetFieldDesc,
                    offsetGetterOwner,
                    offsetGetterName,
                    offsetGetterDesc);
        } else {
            this.actionOffsetAnchors = null;
        }
        this.resolvedOverlayMethodName = detectedOverlayMethod;
        this.selectionViewOwner = expectedSelectionOwner;
        this.resolvedSelectionDrawMethodName = Objects.requireNonNull(detectedSelectionMethod, "selectionDrawMethod");
        this.selectionDrawScan = Objects.requireNonNull(resolvedSelScan, "selectionDrawScan");
        this.rotTransformNextFreeLocal = rotTransformFreeLocal;
        this.rotHelperNextFreeLocal = rotHelperFreeLocal;
    }

    /**
     * Returns expected site match count for a reviewed owner class.
     *
     * @param ownerInternalName internal binary class name
     * @return expected match count for that owner, or {@code 0} if untargeted
     */
    public int expectedMatchesFor(final String ownerInternalName) {
        final List<MethodSpec> specs = specsByOwner.get(ownerInternalName);
        return specs == null ? 0 : specs.size();
    }

    /**
     * Returns observed matched-site count for one reviewed owner class.
     *
     * @param ownerInternalName internal binary class name
     * @return matched sites observed so far
     */
    public int matchesFor(final String ownerInternalName) {
        return matchesByOwner.getOrDefault(ownerInternalName, 0);
    }

    /**
     * Returns total matched-site count across all rewritten target classes.
     *
     * @return the sites
     */
    public int sites() {
        int sum = 0;
        for (final int count : matchesByOwner.values()) {
            sum += count;
        }
        return sum;
    }

    /**
     * Returns expected total matched-site count across every target class in this artifact.
     *
     * @return the expected total sites
     */
    public int expectedTotalSites() {
        int sum = 0;
        for (final List<MethodSpec> specs : specsByOwner.values()) {
            sum += specs.size();
        }
        return sum;
    }

    /**
     * Returns the most recent refusal reason, or {@code null} when every transform succeeded.
     *
     * @return the failure
     */
    public String failure() {
        return failure;
    }

    /**
     * Returns expected matched-site count across all topology/visibility mutation hook owners in this artifact.
     *
     * @return expected topology/visibility hook site count
     */
    public int expectedTopologyHookSites() {
        int sum = 0;
        for (final Map.Entry<String, List<MethodSpec>> entry : specsByOwner.entrySet()) {
            if (WarpDeformEditTarget.isTopologyHookOwner(entry.getKey())) {
                sum += entry.getValue().size();
            }
        }
        return sum;
    }

    /**
     * Returns observed matched-site count across all topology/visibility mutation hook owners in this artifact.
     *
     * @return matched topology/visibility hook site count observed so far
     */
    public int matchedTopologyHookSites() {
        int sum = 0;
        for (final String owner : specsByOwner.keySet()) {
            if (WarpDeformEditTarget.isTopologyHookOwner(owner)) {
                sum += matchesByOwner.getOrDefault(owner, 0);
            }
        }
        return sum;
    }

    /**
     * Returns whether every required topology/visibility mutation hook for this artifact has been woven cleanly.
     *
     * @return {@code true} when all topology/visibility mutation hooks matched without refusal
     */
    public boolean topologyHooksReady() {
        final int expected = expectedTopologyHookSites();
        return failure == null && expected > 0 && matchedTopologyHookSites() == expected;
    }

    /**
     * Returns expected matched-site count across all deformer local epoch hook owners in this artifact.
     *
     * @return expected deformer local epoch hook site count
     */
    public int expectedDeformerHookSites() {
        int sum = 0;
        for (final Map.Entry<String, List<MethodSpec>> entry : specsByOwner.entrySet()) {
            if (WarpDeformEditTarget.isDeformerEpochHookOwner(entry.getKey())) {
                sum += entry.getValue().size();
            }
        }
        return sum;
    }

    /**
     * Returns observed matched-site count across all deformer local epoch hook owners in this artifact.
     *
     * @return matched deformer local epoch hook site count observed so far
     */
    public int matchedDeformerHookSites() {
        int sum = 0;
        for (final String owner : specsByOwner.keySet()) {
            if (WarpDeformEditTarget.isDeformerEpochHookOwner(owner)) {
                sum += matchesByOwner.getOrDefault(owner, 0);
            }
        }
        return sum;
    }

    /**
     * Returns whether every required deformer local epoch hook for this artifact has been woven cleanly.
     *
     * @return {@code true} when all deformer local epoch hooks matched without refusal
     */
    public boolean deformerHooksReady() {
        final int expected = expectedDeformerHookSites();
        return failure == null && expected > 0 && matchedDeformerHookSites() == expected;
    }

    /**
     * Returns expected matched-site count across all glue local epoch hook owners in this artifact.
     *
     * @return expected glue local epoch hook site count
     */
    public int expectedGlueHookSites() {
        int sum = 0;
        for (final Map.Entry<String, List<MethodSpec>> entry : specsByOwner.entrySet()) {
            if (WarpDeformEditTarget.isGlueEpochHookOwner(entry.getKey())) {
                sum += entry.getValue().size();
            }
        }
        return sum;
    }

    /**
     * Returns observed matched-site count across all glue local epoch hook owners in this artifact.
     *
     * @return matched glue local epoch hook site count observed so far
     */
    public int matchedGlueHookSites() {
        int sum = 0;
        for (final String owner : specsByOwner.keySet()) {
            if (WarpDeformEditTarget.isGlueEpochHookOwner(owner)) {
                sum += matchesByOwner.getOrDefault(owner, 0);
            }
        }
        return sum;
    }

    /**
     * Returns whether every required glue local epoch hook for this artifact has been woven cleanly.
     *
     * @return {@code true} when all glue local epoch hooks matched without refusal
     */
    public boolean glueHooksReady() {
        final int expected = expectedGlueHookSites();
        return failure == null && expected > 0 && matchedGlueHookSites() == expected;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String name,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        if (actualLoader != loader || name == null || bytes == null) {
            return null;
        }
        final List<MethodSpec> expectedMethods = specsByOwner.get(name);
        if (expectedMethods == null) {
            return null;
        }
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = "warp-deform-edit class source mismatch for " + name;
                return null;
            }
            final ReviewedMethodShape.ClassShapes observedShapes = ReviewedMethodShape.inspectClass(bytes, name);
            for (final MethodSpec spec : expectedMethods) {
                final MethodKey key = new MethodKey(name, spec.name(), spec.descriptor());
                final List<String> expectedShape = referenceShapes.get(key);
                final List<String> observedShape = observedShapes.read(spec.name(), spec.descriptor());
                if (expectedShape == null || !expectedShape.equals(observedShape)) {
                    failure = "warp-deform-edit method shape mismatch: " + name + "." + spec.name() + spec.descriptor();
                    return null;
                }
            }

            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            final int[] matched = {0};
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9, writer) {
                        private int classVersion;

                        @Override
                        public void visit(
                                final int version,
                                final int access,
                                final String clsName,
                                final String signature,
                                final String superName,
                                final String[] interfaces) {
                            this.classVersion = version;
                            super.visit(version, access, clsName, signature, superName, interfaces);
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String methodName,
                                final String desc,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor out =
                                    super.visitMethod(access, methodName, desc, signature, exceptions);
                            for (final MethodSpec spec : expectedMethods) {
                                if (spec.name().equals(methodName)
                                        && spec.descriptor().equals(desc)) {
                                    matched[0]++;
                                    return adaptMethod(name, methodName, desc, out, classVersion, bytes);
                                }
                            }
                            return out;
                        }
                    },
                    ClassReader.EXPAND_FRAMES);

            if (matched[0] != expectedMethods.size()) {
                failure = "warp-deform-edit matched " + matched[0] + "/" + expectedMethods.size() + " in " + name;
                return null;
            }
            matchesByOwner.put(name, matched[0]);
            return writer.toByteArray();
        } catch (RuntimeException | LinkageError unexpected) {
            failure = unexpected.getClass().getSimpleName() + ": " + unexpected.getMessage();
            return null;
        }
    }

    private MethodVisitor adaptMethod(
            final String owner,
            final String methodName,
            final String desc,
            final MethodVisitor out,
            final int classVersion,
            final byte[] ownerBytes) {
        if (WarpDeformEditTarget.WARP_FORM_OWNER.equals(owner)) {
            if (WarpDeformEditTarget.FORM_IS_INSIDE_METHOD.equals(methodName)) {
                return new WarpDeformCoreMethodAdapters.EntrySlotIntBoolAdapter(
                        out, classVersion, BezierGridBridge.FORM_IS_INSIDE_PROPERTY, MH_FORM_IS_INSIDE_DESC, new int[] {
                            0, 1
                        });
            }
        }
        if (WarpDeformEditTarget.WARP_DEFORMER_OWNER.equals(owner)) {
            if (WarpDeformEditTarget.TRANSFORM_CANVAS_TO_LOCAL_METHOD.equals(methodName)) {
                return new WarpDeformCoreMethodAdapters.EntryVoidBoolGateAdapter(
                        out,
                        classVersion,
                        BezierGridBridge.TRANSFORM_CANVAS_TO_LOCAL_PROPERTY,
                        MH_CANVAS_TO_LOCAL_DESC,
                        new int[] {0, 1, 2, 3},
                        new int[] {Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ILOAD});
            }
            final boolean guardFastTransform = WarpDeformEditTarget.SET_INTERPOLATED_FORM_METHOD.equals(methodName)
                    || WarpDeformEditTarget.SET_DEFORMED_FORM_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(
                    out, classVersion, guardFastTransform);
        }
        if (WarpDeformEditTarget.ROT_DEFORMER_OWNER.equals(owner)) {
            final boolean guardFastTransform = WarpDeformEditTarget.SET_INTERPOLATED_FORM_METHOD.equals(methodName)
                    || WarpDeformEditTarget.SET_DEFORMED_FORM_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(
                    out, classVersion, guardFastTransform);
        }
        if (WarpDeformEditTarget.AC_DEFORMER_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(out, classVersion, true);
        }
        if (WarpDeformEditTarget.AC_PARAMETER_CONTROLLABLE_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalDeformerEpochEntryAdapter(out, classVersion, false, true);
        }
        if (WarpDeformEditTarget.SIMPLE_GRID_OWNER.equals(owner)) {
            return new WarpDeformCoreMethodAdapters.Get01ExQuadAdapter(out, classVersion);
        }
        if (WarpDeformEditTarget.GRID_TRANSFORM_OWNER.equals(owner)) {
            if (WarpDeformEditTarget.INVERSE_TRANSFORM_3_3_QUAD_METHOD.equals(methodName)) {
                return new WarpDeformCoreMethodAdapters.InverseQuadAdapter(out, classVersion);
            }
            if (WarpDeformEditTarget.GRID_TRANSFORM_IS_INSIDE_METHOD.equals(methodName)) {
                return new WarpDeformCoreMethodAdapters.GridIsInsideAdapter(out, classVersion);
            }
        }
        if (WarpDeformEditTarget.BEZIER_GRID_OWNER.equals(owner)) {
            return new WarpDeformCoreMethodAdapters.CreatePointsOnBezierAdapter(out, classVersion);
        }
        if (WarpDeformEditTarget.EXTENSION_BEZIER_EVAL_OWNER.equals(owner)) {
            return new WarpDeformCoreMethodAdapters.EntryNonNullResultAdapter(
                    out,
                    classVersion,
                    BezierGridBridge.EXTENSION_BEZIER_DRAG_PROPERTY,
                    MH_EXT_BEZIER_DRAG_DESC,
                    new int[] {0, 1, 2, 3, 4, 5, 6},
                    new int[] {
                        Opcodes.ALOAD,
                        Opcodes.ALOAD,
                        Opcodes.ALOAD,
                        Opcodes.ALOAD,
                        Opcodes.ILOAD,
                        Opcodes.ILOAD,
                        Opcodes.ALOAD
                    },
                    LIST_OWNER);
        }
        if (WarpDeformEditTarget.EXTENSION_BEZIER_MATH_OWNER.equals(owner)) {
            if (WarpDeformEditTarget.EXTENSION_COONS_EVAL_DESCRIPTOR.equals(desc)) {
                return new WarpDeformCoreMethodAdapters.EntryNonNullResultAdapter(
                        out,
                        classVersion,
                        BezierGridBridge.EXTENSION_COONS_EVAL_PROPERTY,
                        MH_EXT_COONS_EVAL_DESC,
                        new int[] {0, 1, 2, 3, 4, 5},
                        new int[] {
                            Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.FLOAD, Opcodes.FLOAD
                        },
                        WarpDeformEditTarget.GVECTOR2_OWNER);
            }
            if (WarpDeformEditTarget.EXTENSION_COONS_INVERT_DESCRIPTOR.equals(desc)) {
                return new WarpDeformCoreMethodAdapters.EntryNonNullResultAdapter(
                        out,
                        classVersion,
                        BezierGridBridge.EXTENSION_COONS_INVERT_PROPERTY,
                        MH_EXT_COONS_INVERT_DESC,
                        new int[] {0, 1, 2, 3, 4, 5, 6},
                        new int[] {
                            Opcodes.ALOAD,
                            Opcodes.ALOAD,
                            Opcodes.ALOAD,
                            Opcodes.ALOAD,
                            Opcodes.ALOAD,
                            Opcodes.FLOAD,
                            Opcodes.FLOAD
                        },
                        EXT_RESULT_J_OWNER);
            }
            if (WarpDeformEditTarget.EXTENSION_BICUBIC_EVAL_DESCRIPTOR.equals(desc)) {
                return new WarpDeformCoreMethodAdapters.EntryNonNullResultAdapter(
                        out,
                        classVersion,
                        BezierGridBridge.EXTENSION_BICUBIC_EVAL_PROPERTY,
                        MH_EXT_BICUBIC_EVAL_DESC,
                        new int[] {0, 1, 2, 3, 4},
                        new int[] {Opcodes.ALOAD, Opcodes.ILOAD, Opcodes.ILOAD, Opcodes.FLOAD, Opcodes.FLOAD},
                        WarpDeformEditTarget.GVECTOR2_OWNER);
            }
        }
        if (WarpDeformEditTarget.WARP_DRAW_OWNER.equals(owner)) {
            return switch (methodName) {
                case WarpDeformEditTarget.DRAW_CORNER_TRIANGLE_METHOD ->
                    new WarpDeformCoreMethodAdapters.EntryVoidBoolGateAdapter(
                            out,
                            classVersion,
                            EditOverlayBridge.DRAW_CORNER_TRIANGLE_PROPERTY,
                            MH_CORNER_TRIANGLE_DESC,
                            new int[] {0, 1, 2, 3, 4, 5, 6},
                            new int[] {
                                Opcodes.ALOAD,
                                Opcodes.ALOAD,
                                Opcodes.ILOAD,
                                Opcodes.ILOAD,
                                Opcodes.FLOAD,
                                Opcodes.FLOAD,
                                Opcodes.ALOAD
                            });
                case WarpDeformEditTarget.DRAW_MAJOR_LINES_METHOD ->
                    new WarpDeformCoreMethodAdapters.EntryVoidBoolGateAdapter(
                            out,
                            classVersion,
                            EditOverlayBridge.DRAW_MAJOR_LINES_PROPERTY,
                            MH_LINES_DESC,
                            new int[] {0, 1, 2, 3, 4, 5},
                            new int[] {
                                Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ILOAD, Opcodes.ILOAD, Opcodes.ALOAD, Opcodes.ILOAD
                            });
                case WarpDeformEditTarget.DRAW_DETAIL_LINES_METHOD ->
                    new WarpDeformCoreMethodAdapters.EntryVoidBoolGateAdapter(
                            out,
                            classVersion,
                            EditOverlayBridge.DRAW_DETAIL_LINES_PROPERTY,
                            MH_LINES_DESC,
                            new int[] {0, 1, 2, 3, 4, 5},
                            new int[] {
                                Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ILOAD, Opcodes.ILOAD, Opcodes.ALOAD, Opcodes.ILOAD
                            });
                case WarpDeformEditTarget.DRAW_SELECTED_POINT_METHOD ->
                    new WarpDeformOverlayAndBrushAdapters.DrawSelectedPointAdapter(
                            out, classVersion, scratchAllocator(ownerBytes, methodName, desc, "drawSelectedPoint"));
                case WarpDeformEditTarget.DRAW_SOFT_SELECTION_METHOD ->
                    new WarpDeformOverlayAndBrushAdapters.DrawSoftSelectionAdapter(
                            out, classVersion, softSelectionAnchor.selectionSlot(), softSelectionAnchor.colorSlot());
                default -> out;
            };
        }
        if (owner.startsWith(WarpDeformEditTarget.ACTION_PACKAGE_PREFIX)) {
            if (WarpDeformEditTarget.ACTION_DEFORM_LIST_TO_FLOATS_METHOD.equals(methodName)) {
                return new WarpDeformOverlayAndBrushAdapters.ActionListToFloatsAdapter(
                        out, classVersion, scratchAllocator(ownerBytes, methodName, desc, "actionListToFloats"));
            }
            if (WarpDeformEditTarget.ACTION_LEGACY_TRANSFORM_FLOATS_METHOD.equals(methodName)) {
                return new WarpDeformOverlayAndBrushAdapters.ActionLegacyTransformAdapter(
                        out,
                        classVersion,
                        Objects.requireNonNull(actionLegacyAnchors, "actionLegacyAnchors"),
                        scratchAllocator(ownerBytes, methodName, desc, "actionLegacyTransform"));
            }
            if (WarpDeformEditTarget.ACTION_OFFSET_FLOATS_METHOD.equals(methodName)) {
                return new WarpDeformOverlayAndBrushAdapters.ActionOffsetFloatsAdapter(
                        out,
                        classVersion,
                        Objects.requireNonNull(actionOffsetAnchors, "actionOffsetAnchors"),
                        scratchAllocator(ownerBytes, methodName, desc, "actionOffsetFloats"));
            }
        }
        if (target.updaterOwner().equals(owner) && WarpDeformEditTarget.UPDATE_MODEL_METHOD.equals(methodName)) {
            if (target.coreUpdateDescriptor().equals(desc)) {
                return EditSubtreeCoreWeavers.coreUpdateAdapter(out, classVersion);
            }
            if (target.artMeshAppearanceDescriptor().equals(desc)) {
                return EditSubtreeCoreWeavers.artMeshAppearanceAdapter(out, classVersion);
            }
        }
        if (WarpDeformEditTarget.WARP_SOURCE_OWNER.equals(owner)) {
            if (WarpDeformEditTarget.SET_KEYFORMS_METHOD.equals(methodName)) {
                return new EditSubtreeEpochAndKeyformWeavers.DeformerSourceMutationAdapter(out, classVersion);
            }
        }
        if (WarpDeformEditTarget.ROT_FORM_OWNER.equals(owner)
                && WarpDeformEditTarget.ROT_TRANSFORM_EXE_METHOD.equals(methodName)) {
            return EditSubtreeCoreWeavers.rotationScratchAdapter(
                    out,
                    classVersion,
                    CONTRACT.method("default").scratchSlots().slotGroup("rotTransform"),
                    rotTransformNextFreeLocal);
        }
        if (WarpDeformEditTarget.ROT_HELPER_OWNER.equals(owner)
                && WarpDeformEditTarget.ROT_HELPER_METHOD.equals(methodName)) {
            return EditSubtreeCoreWeavers.rotationScratchAdapter(
                    out,
                    classVersion,
                    CONTRACT.method("default").scratchSlots().slotGroup("rotHelper"),
                    rotHelperNextFreeLocal);
        }
        if (selectionViewOwner.equals(owner)
                && resolvedSelectionDrawMethodName.equals(methodName)
                && WarpDeformEditTarget.SELECTION_DRAW_DESCRIPTOR.equals(desc)) {
            return EditSubtreeSelectionWeavers.selectionDrawAdapter(
                    out,
                    classVersion,
                    selectionDrawScan.meshSlot(),
                    selectionDrawScan.packSlot(),
                    selectionDrawScan.selectedSlot(),
                    selectionDrawScan.gluedSlot(),
                    selectionDrawScan.nextFreeLocal());
        }
        if (WarpDeformEditTarget.ACFORM_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.AcFormMutationAdapter(
                    out, classVersion, WarpDeformEditTarget.REINIT_METHOD.equals(methodName));
        }
        if (WarpDeformEditTarget.AC_DEFORMER_SOURCE_OWNER.equals(owner)) {
            if (WarpDeformEditTarget.SET_TARGET_DEFORMER_GUID_METHOD.equals(methodName)) {
                return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                        out, classVersion, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false);
            }
            return new EditSubtreeEpochAndKeyformWeavers.DeformerSourceMutationAdapter(
                    out, classVersion, WarpDeformEditTarget.REINIT_METHOD.equals(methodName));
        }
        if (WarpDeformEditTarget.ART_MESH_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out, classVersion, WarpDeformEditTarget.SET_DEFORMED_FORM_METHOD.equals(methodName), false, false);
        }
        if (WarpDeformEditTarget.ART_MESH_SOURCE_OWNER.equals(owner)) {
            final boolean isKeyformMutation = WarpDeformEditTarget.SET_KEYFORMS_METHOD.equals(methodName)
                    || WarpDeformEditTarget.REINIT_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out,
                    classVersion,
                    false,
                    isKeyformMutation,
                    WarpDeformEditTarget.SET_POSITIONS_METHOD.equals(methodName));
        }
        if (WarpDeformEditTarget.CART_MESH_FORM_OWNER.equals(owner)
                || WarpDeformEditTarget.AC_DRAWABLE_FORM_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out, classVersion, true, false, true);
        }
        if (WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out, classVersion, false, false, false, true);
        }
        if (WarpDeformEditTarget.GMESH_CONTAINER_OWNER.equals(owner)
                || WarpDeformEditTarget.GMESH2_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalMeshEpochEntryAdapter(
                    out, classVersion, false, false, false);
        }
        if (WarpDeformEditTarget.GLUE_OWNER.equals(owner)) {
            final boolean guardFastTransform = WarpDeformEditTarget.SET_INTERPOLATED_FORM_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalGlueEpochEntryAdapter(
                    out, classVersion, guardFastTransform, false);
        }
        if (WarpDeformEditTarget.GLUE_FORM_OWNER.equals(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.LocalGlueEpochEntryAdapter(out, classVersion, true, false);
        }
        if (WarpDeformEditTarget.GLUE_SOURCE_OWNER.equals(owner)) {
            final boolean isTopologyMethod = WarpDeformEditTarget.SET_TARGET_ARTMESH_A_GUID_METHOD.equals(methodName)
                    || WarpDeformEditTarget.SET_TARGET_ARTMESH_B_GUID_METHOD.equals(methodName)
                    || WarpDeformEditTarget.REINIT_METHOD.equals(methodName);
            final boolean guardFastTransform = WarpDeformEditTarget.REINIT_INSTANCE_METHOD.equals(methodName);
            return new EditSubtreeEpochAndKeyformWeavers.LocalGlueEpochEntryAdapter(
                    out, classVersion, guardFastTransform, isTopologyMethod);
        }
        if (WarpDeformEditTarget.isTopologyHookOwner(owner)) {
            return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                    out, classVersion, EditSubtreeBridge.TOPOLOGY_MUTATION_EPOCH_PROPERTY, false);
        }
        if (WarpDeformEditTarget.KEYFORM_BINDING_SOURCE_OWNER.equals(owner)) {
            if (WarpDeformEditTarget.GET_KEY_INDICES_IN_RANGE_METHOD.equals(methodName)) {
                return new EditSubtreeEpochAndKeyformWeavers.KeyIndicesInRangeAdapter(out, classVersion);
            }
            return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                    out, classVersion, EditSubtreeBridge.GRID_MUTATION_EPOCH_PROPERTY, false);
        }
        if (WarpDeformEditTarget.KEYFORM_GRID_SOURCE_OWNER.equals(owner)) {
            if (WarpDeformEditTarget.FIND_KEYFORM_METHOD.equals(methodName)) {
                return new EditSubtreeEpochAndKeyformWeavers.FindKeyformAdapter(
                        out, classVersion, WarpDeformEditTarget.FIND_KEYFORM_SEARCH_DESCRIPTOR.equals(desc));
            }
            return new EditSubtreeEpochAndKeyformWeavers.EpochIncrementEntryAdapter(
                    out, classVersion, EditSubtreeBridge.GRID_MUTATION_EPOCH_PROPERTY, false);
        }
        if (target.overlayOwner().equals(owner)
                && resolvedOverlayMethodName.equals(methodName)
                && target.overlayMethodDescriptor().equals(desc)) {
            return WarpDeformEditTarget.LEGACY_OVERLAY_VIEW_OWNER.equals(owner)
                    ? EditSubtreeCoreWeavers.legacyOverlayViewAdapter(out, classVersion)
                    : EditSubtreeCoreWeavers.overlayHelperAdapter(out, classVersion);
        }
        return out;
    }
}
