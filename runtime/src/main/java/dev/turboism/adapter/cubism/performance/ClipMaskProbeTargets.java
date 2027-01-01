package dev.turboism.adapter.cubism.performance;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The reviewed clipping-mask and transparent-group selectors the measurement-only
 * probe observes on each admitted Cubism build.
 *
 * <p>Every owner, name and descriptor here was read off the reviewed JARs with
 * {@code javap -c -p}. The mask pass lives in a render-system class whose internal name changes
 * with the host generation, so the reviewed {@code target-classes/clip-mask-probe} table selects
 * that owner and this class only names the selection. The private
 * {@code a(AGRenderer, a, CRect)} body is byte-identical across the artifacts that share an owner,
 * and all six selectors exist on every reviewed version; none is version-gated.</p>
 *
 * <p>The probe is measurement-only: the woven bytes consult JDK functional
 * interfaces and never change control flow, so an absent, mistyped or failing
 * callback simply measures nothing.</p>
 */
public final class ClipMaskProbeTargets {

    /** Target class table resource base name. */
    public static final String TARGET_TABLE_NAME = "clip-mask-probe";

    /** Table value id naming the render system that carries the mask pass. */
    private static final String RENDER_SYSTEM_OWNER = "renderSystemOwner";

    /** Frame boundary: {@code CEViewContext.renderScene_exe(a, CRect, CRect)V}. */
    public static final String FRAME_OWNER = "com/live2d/cubism/view/context/CEViewContext";

    /** Frame method. */
    public static final String FRAME_METHOD = "renderScene_exe";

    /** Frame descriptor. */
    public static final String FRAME_DESCRIPTOR = hostSymbol("frameDescriptor");

    /** Trimmed mask-set accessor read by the render system once per real mask pass. */
    public static final String MASK_SET_OWNER = "com/live2d/graphics3d/component/GClipping";

    /** {@code GRemovableClipping} overrides the accessor, so both declarations are woven. */
    public static final String REMOVABLE_MASK_SET_OWNER = "com/live2d/graphics3d/component/GRemovableClipping";

    /** Mask set method. */
    public static final String MASK_SET_METHOD = "getClippingVaildMasks";

    /** Mask set descriptor. */
    public static final String MASK_SET_DESCRIPTOR = "()Ljava/util/List;";

    /** Render-texture bind observed while a mask or group pass is in flight. */
    public static final String BIND_OWNER = "com/live2d/graphics3d/texture/GRenderTexture";

    /** Bind method. */
    public static final String BIND_METHOD = "bind";

    /** Bind descriptor. */
    public static final String BIND_DESCRIPTOR = hostSymbol("bindDescriptor");

    /** Transparent-group renderer: one offscreen ARGB FBO per group per frame. */
    public static final String GROUP_OWNER = "com/live2d/graphics3d/component/GGroupRenderer";

    /** Group method. */
    public static final String GROUP_METHOD = "render";

    /** Group descriptor. */
    public static final String GROUP_DESCRIPTOR = hostSymbol("groupDescriptor");

    /** Mask dispatch method. */
    public static final String MASK_DISPATCH_METHOD = hostSymbol("maskDispatchMethod");

    /** Mask dispatch descriptor. */
    public static final String MASK_DISPATCH_DESCRIPTOR = hostSymbol("maskDispatchDescriptor");

    private ClipMaskProbeTargets() {}

    /**
     * @param version exact reviewed Cubism version
     * @return the render system owner carrying the mask pass on that version
     * @throws IllegalStateException when the reviewed table does not declare the version
     */
    public static String renderSystemOwner(final String version) {
        return TargetClassTable.value(
                TARGET_TABLE_NAME, Objects.requireNonNull(version, "version"), RENDER_SYSTEM_OWNER);
    }

    /**
     * @param version exact reviewed Cubism version
     * @return the selectors the probe weaves on that version
     */
    public static List<Slot> forVersion(final String version) {
        return List.of(
                new Slot(FRAME_OWNER, FRAME_METHOD, FRAME_DESCRIPTOR, Kind.FRAME),
                new Slot(
                        renderSystemOwner(version), MASK_DISPATCH_METHOD, MASK_DISPATCH_DESCRIPTOR, Kind.MASK_DISPATCH),
                new Slot(MASK_SET_OWNER, MASK_SET_METHOD, MASK_SET_DESCRIPTOR, Kind.MASK_SET),
                new Slot(REMOVABLE_MASK_SET_OWNER, MASK_SET_METHOD, MASK_SET_DESCRIPTOR, Kind.MASK_SET),
                new Slot(BIND_OWNER, BIND_METHOD, BIND_DESCRIPTOR, Kind.RENDER_TARGET_BIND),
                new Slot(GROUP_OWNER, GROUP_METHOD, GROUP_DESCRIPTOR, Kind.GROUP_RENDER));
    }

    /**
     * @param digest admitted host artifact
     * @return the selectors for that artifact's reviewed version, or empty when unreviewed
     */
    public static Optional<List<Slot>> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest).map(ClipMaskProbeTargets::forVersion);
    }

    /**
     * @param version reviewed Cubism version
     * @return the selectors for that reviewed version, or empty when the version is not reviewed
     */
    public static Optional<List<Slot>> forReviewedVersion(final String version) {
        Objects.requireNonNull(version, "version");
        return ReviewedHostArtifacts.reviewedCubismVersions().contains(version)
                ? Optional.of(forVersion(version))
                : Optional.empty();
    }

    /**
     * @return the selectors of every reviewed version, oldest first
     */
    public static List<Slot> all() {
        return ReviewedHostArtifacts.all().stream()
                .flatMap(artifact -> of(artifact).stream())
                .flatMap(List::stream)
                .toList();
    }

    /** @return the host classes the probe weaves, keyed by reviewed version */
    public static Map<String, List<String>> targetClasses() {
        return TargetClassTable.load(TARGET_TABLE_NAME);
    }

    /** One woven method entry, identified exactly. */
    public enum Kind {
        /** Render-scene entry; the per-frame counter reset point. */
        FRAME,
        /** Mask pass dispatch; timed only when the pass reached the mask work. */
        MASK_DISPATCH,
        /** Trimmed mask-set accessor; exactly one call per real mask pass. */
        MASK_SET,
        /** Render-texture bind; classified by the pass that is currently in flight. */
        RENDER_TARGET_BIND,
        /** Transparent-group render entry. */
        GROUP_RENDER
    }

    /**
     * One reviewed method entry the probe observes.
     *
     * @param owner      JVM internal name of the declaring class
     * @param method     exact method name
     * @param descriptor JVM descriptor
     * @param kind       what the woven consult reports
     */
    public record Slot(String owner, String method, String descriptor, Kind kind) {
        /**
         * Creates a new {@code Slot} instance.
         *
         * @param owner the owner
         * @param method the method
         * @param descriptor the descriptor
         * @param kind the kind
         */
        public Slot {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(descriptor, "descriptor");
            Objects.requireNonNull(kind, "kind");
        }
    }
}
