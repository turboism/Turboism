package dev.turboism.plugin.mcp;

import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Discovers native features without initializing host classes or opening editor dialogs. */
final class NativeCubism5MotionBridge {
    static final String AVAILABLE = "AVAILABLE";
    static final String UNAVAILABLE = "UNAVAILABLE";
    private static final Set<String> BASELINE_VERSIONS = ReviewedVersions.since("5.0.00");
    private static final Set<String> MOTION_EXTENSION_VERSIONS = ReviewedVersions.since("5.1.00");
    private static final String CLASS_SUFFIX = ".class";
    private static final String PACKAGE_SEPARATOR = ".";
    private static final String RESOURCE_SEPARATOR = "/";
    private static final String UNKNOWN_VERSION_REASON = "The active Cubism version is unknown or unreviewed.";
    private static final String OLD_VERSION_REASON =
            "This reviewed Cubism version does not contain the native feature.";
    private static final String ABSENT_CLASS_REASON =
            "The active host class loader cannot resolve the native feature resource.";
    private static final String DISCOVERY_REASON =
            "This domain has no verified authoring bridge for this feature. Native discovery does not prove Target SDK compatibility or permission.";
    private static final String FACIAL_REASON =
            "The native facial workflow requires configured face deformers and an ONNX model file. "
                    + "MCP has no verified model-setup, inference, or Undo bridge; it does not open setup dialogs or download models.";
    private static final String SWAY_REASON =
            "The native AutoYure service requires editor pack, model, edit mode, and AutoYureConfig handles. "
                    + "MCP has no verified configuration and Undo bridge; it does not open AutoYureDialog.";
    private static final String ROTATION_REASON =
            "Native 3D rotation requires extension configuration and model authoring handles. "
                    + "MCP has no verified configuration and Undo bridge; it does not open Rotate3DSettingDialog.";

    enum Feature {
        AUTO_FACIAL(
                "auto_facial",
                BASELINE_VERSIONS,
                "com.live2d.cubism.doc.model.deformer.autoface.b",
                FACIAL_REASON),
        AUTO_SWAY(
                "auto_sway",
                MOTION_EXTENSION_VERSIONS,
                "com.live2d.cubism.doc.model.deformer.autoYure.AutoYureConfig",
                SWAY_REASON),
        APPLY_3D_ROTATION(
                "apply_3d_rotation",
                MOTION_EXTENSION_VERSIONS,
                "com.live2d.cubism.doc.model.extension.rotate3d.CRotate3DExtension",
                ROTATION_REASON),
        SKINNING(
                "skinning",
                BASELINE_VERSIONS,
                "com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.CCurveForRotationDeformerExtension",
                DISCOVERY_REASON),
        BLEND_SHAPES(
                "blend_shapes",
                BASELINE_VERSIONS,
                "com.live2d.cubism.doc.model.morphTarget.KeyFormMorphTarget",
                DISCOVERY_REASON),
        EXTENDED_INTERPOLATION(
                "extended_interpolation",
                BASELINE_VERSIONS,
                "com.live2d.cubism.doc.model.interpolator.extendedInterpolation.CExtendedInterpolationExtension",
                DISCOVERY_REASON),
        GLUES("glues", BASELINE_VERSIONS, "com.live2d.cubism.doc.model.affecter.glue.CGlue", DISCOVERY_REASON);

        final String id;
        final String minimumVersion;
        final String nativeClass;
        final String invocationReason;
        final Set<String> reviewedVersions;

        Feature(
                final String id,
                final Set<String> reviewedVersions,
                final String nativeClass,
                final String invocationReason) {
            this.id = id;
            this.reviewedVersions = reviewedVersions;
            this.minimumVersion = reviewedVersions.stream().sorted().findFirst().orElseThrow();
            this.nativeClass = nativeClass;
            this.invocationReason = invocationReason;
        }
    }

    record Observation(String availability, String nativeAvailability, String reason) {}

    private final Supplier<String> version;
    private final Supplier<String> targetSdk;
    private final Predicate<String> classResourcePresent;

    NativeCubism5MotionBridge(final Supplier<String> version, final Supplier<String> targetSdk) {
        this(version, targetSdk, NativeCubism5MotionBridge::classResourcePresent);
    }

    NativeCubism5MotionBridge(
            final Supplier<String> version,
            final Supplier<String> targetSdk,
            final Predicate<String> classResourcePresent) {
        this.version = Objects.requireNonNull(version);
        this.targetSdk = Objects.requireNonNull(targetSdk);
        this.classResourcePresent = Objects.requireNonNull(classResourcePresent);
    }

    String version() {
        return readOptional(version);
    }

    String targetSdk() {
        return readOptional(targetSdk);
    }

    Observation observe(final Feature feature, final String hostVersion) {
        if (hostVersion == null
                || !ReviewedVersions.since("5.0.00").contains(hostVersion)) {
            return new Observation(UNAVAILABLE, UNAVAILABLE, UNKNOWN_VERSION_REASON);
        }
        if (!feature.reviewedVersions.contains(hostVersion)) {
            return new Observation(UNAVAILABLE, UNAVAILABLE, OLD_VERSION_REASON);
        }
        if (!classResourcePresent.test(feature.nativeClass)) {
            return new Observation(UNAVAILABLE, UNAVAILABLE, ABSENT_CLASS_REASON);
        }
        return new Observation(UNAVAILABLE, AVAILABLE, feature.invocationReason);
    }

    private static String readOptional(final Supplier<String> supplier) {
        try {
            final String value = supplier.get();
            return value == null || value.isBlank() ? null : value;
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private static boolean classResourcePresent(final String name) {
        final String resource = name.replace(PACKAGE_SEPARATOR, RESOURCE_SEPARATOR) + CLASS_SUFFIX;
        try {
            return NativeCubism5MotionBridge.class.getClassLoader().getResource(resource) != null;
        } catch (RuntimeException | LinkageError failure) {
            return false;
        }
    }
}
