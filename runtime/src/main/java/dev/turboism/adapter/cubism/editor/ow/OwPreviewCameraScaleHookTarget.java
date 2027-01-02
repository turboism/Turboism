package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed host contract for the {@code OWPreviewWidget#setOnCameraScaleChanged} callback guard
 * hook.
 *
 * <p>All host class, method, and descriptor symbols come strictly from the externalized
 * {@code target-classes/ow-preview-diagnostics.json} table. Cubism 5.0.00–5.2.02 lack
 * {@code OWPreviewWidget#setOnCameraScaleChanged} and therefore return {@link Optional#empty()}.</p>
 *
 * @param version reviewed Cubism release version
 * @param previewWidgetOwner internal name of {@code OWPreviewWidget}
 * @param setOnCameraScaleChangedMethod name of {@code setOnCameraScaleChanged}
 * @param setOnCameraScaleChangedDescriptor exact JVM descriptor of {@code setOnCameraScaleChanged}
 * @param targetClasses reviewed host internal class names for this hook
 */
public record OwPreviewCameraScaleHookTarget(
        String version,
        String previewWidgetOwner,
        String setOnCameraScaleChangedMethod,
        String setOnCameraScaleChangedDescriptor,
        List<String> targetClasses) {

    /** Operator-facing hook identity the startup kill switch matches. */
    public static final String HOOK_ID = "cubism.ow-preview.camera-scale-callback";

    private static final Map<String, OwPreviewCameraScaleHookTarget> TARGETS = loadTargets();

    /**
     * Validates required target fields and stores an immutable copy of {@code targetClasses}.
     *
     * @param version reviewed Cubism release version
     * @param previewWidgetOwner internal name of {@code OWPreviewWidget}
     * @param setOnCameraScaleChangedMethod name of {@code setOnCameraScaleChanged}
     * @param setOnCameraScaleChangedDescriptor exact JVM descriptor of {@code setOnCameraScaleChanged}
     * @param targetClasses reviewed host internal class names for this hook
     */
    public OwPreviewCameraScaleHookTarget {
        Requirements.text(version, "version");
        Requirements.text(previewWidgetOwner, "previewWidgetOwner");
        Requirements.text(setOnCameraScaleChangedMethod, "setOnCameraScaleChangedMethod");
        Requirements.text(setOnCameraScaleChangedDescriptor, "setOnCameraScaleChangedDescriptor");
        targetClasses = List.copyOf(Objects.requireNonNull(targetClasses, "targetClasses"));
    }

    /**
     * Resolves the reviewed {@code setOnCameraScaleChanged} hook target for an exact host artifact.
     *
     * @param digest digest of the host JAR actually loaded
     * @return the matching target on Cubism 5.2.03+, or empty on 5.0.00–5.2.02 or unreviewed artifacts
     */
    public static Optional<OwPreviewCameraScaleHookTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .flatMap(OwPreviewCameraScaleHookTarget::forReviewedVersion);
    }

    /**
     * Resolves the reviewed {@code setOnCameraScaleChanged} hook target for a reviewed Cubism
     * version string.
     *
     * @param cubismVersion reviewed Cubism release version
     * @return the matching target on Cubism 5.2.03+, or empty on 5.0.00–5.2.02 or unreviewed versions
     */
    public static Optional<OwPreviewCameraScaleHookTarget> forReviewedVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        return Optional.ofNullable(TARGETS.get(cubismVersion));
    }

    private static Map<String, OwPreviewCameraScaleHookTarget> loadTargets() {
        final Map<String, OwPreviewCameraScaleHookTarget> bound = new LinkedHashMap<>();
        for (final String version : OwPreviewDiagnosticsHostProfile.reviewedVersions()) {
            final Optional<OwPreviewDiagnosticsHostProfile> maybeProfile =
                    OwPreviewDiagnosticsHostProfile.forVersion(version);
            if (maybeProfile.isEmpty()) {
                continue;
            }
            final OwPreviewDiagnosticsHostProfile profile = maybeProfile.get();
            if (!profile.cameraScaleListenerSupported()
                    || profile.previewSetOnCameraScaleChangedMethod() == null
                    || profile.previewSetOnCameraScaleChangedDescriptor() == null) {
                continue;
            }
            final String owner = profile.previewWidgetInternalName();
            bound.put(
                    version,
                    new OwPreviewCameraScaleHookTarget(
                            version,
                            owner,
                            profile.previewSetOnCameraScaleChangedMethod(),
                            profile.previewSetOnCameraScaleChangedDescriptor(),
                            List.of(owner)));
        }
        return Collections.unmodifiableMap(bound);
    }
}
