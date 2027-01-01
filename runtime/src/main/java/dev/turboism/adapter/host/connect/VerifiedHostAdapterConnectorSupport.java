package dev.turboism.adapter.host.connect;

import dev.turboism.core.runtime.UncheckedThrowableException;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BoundingBoxOverlayButtonVerificationManifest;
import dev.turboism.mapping.verification.CanvasOverlayVerificationManifest;
import dev.turboism.mapping.verification.EmbeddedPanelVerificationManifest;
import dev.turboism.mapping.verification.MainToolbarVerificationManifest;
import dev.turboism.mapping.verification.TopMenuVerificationManifest;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;

/**
 * Cleanup and admission-evidence helpers for {@code VerifiedHostAdapterConnector}.
 */
public final class VerifiedHostAdapterConnectorSupport {

    private VerifiedHostAdapterConnectorSupport() {}

    /**
     * Runs a cleanup operation and accumulates any non-fatal failure onto {@code first}.
     *
     * @param first the first cleanup failure observed so far, or {@code null}
     * @param operation the cleanup operation to execute
     * @return the primary cleanup failure, or {@code null} if none occurred
     */
    public static Throwable runCleanup(final Throwable first, final Runnable operation) {
        try {
            operation.run();
            return first;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return accumulateCleanup(first, failure);
        }
    }

    /**
     * Closes a resource during cleanup and accumulates any non-fatal failure onto {@code first}.
     *
     * @param first the first cleanup failure observed so far, or {@code null}
     * @param resource the resource to close
     * @return the primary cleanup failure, or {@code null} if none occurred
     */
    public static Throwable closeCleanup(final Throwable first, final AutoCloseable resource) {
        try {
            resource.close();
            return first;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return accumulateCleanup(first, failure);
        }
    }

    /**
     * Runs a rollback operation after {@code primary} failure, attaching any non-fatal failure as suppressed.
     *
     * @param primary the primary failure already being handled
     * @param operation the rollback operation to run
     */
    public static void runAfterFailure(final Throwable primary, final Runnable operation) {
        try {
            operation.run();
        } catch (Throwable cleanupFailure) {
            FatalErrors.rethrowIfFatal(cleanupFailure);
            if (cleanupFailure != primary) {
                primary.addSuppressed(cleanupFailure);
            }
        }
    }

    /**
     * Closes a nullable resource after {@code primary} failure, attaching any non-fatal failure as suppressed.
     *
     * @param primary the primary failure already being handled
     * @param resource the resource to close, or {@code null}
     */
    public static void closeAfterFailure(final Throwable primary, final AutoCloseable resource) {
        if (resource == null) {
            return;
        }
        try {
            resource.close();
        } catch (Throwable cleanupFailure) {
            FatalErrors.rethrowIfFatal(cleanupFailure);
            if (cleanupFailure != primary) {
                primary.addSuppressed(cleanupFailure);
            }
        }
    }

    /**
     * Combines a secondary cleanup failure with an existing primary failure via suppressed exceptions.
     *
     * @param first the first failure observed, or {@code null}
     * @param next the newly observed failure
     * @return {@code first} if non-null, otherwise {@code next}
     */
    public static Throwable accumulateCleanup(final Throwable first, final Throwable next) {
        if (first == null) {
            return next;
        }
        if (next != first) {
            first.addSuppressed(next);
        }
        return first;
    }

    /**
     * Rethrows a non-null connection failure as its original {@link Error}, {@link Exception}, or unchecked wrapper.
     *
     * @param failure the failure to rethrow, or {@code null} to return normally
     * @throws Exception if {@code failure} is an {@link Exception}
     */
    public static void rethrowConnectionFailure(final Throwable failure) throws Exception {
        if (failure == null) {
            return;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof Exception exception) {
            throw exception;
        }
        throw new UncheckedThrowableException(failure);
    }

    /**
     * Converts main-toolbar manifest admission evidence into {@link EditorUiProviderAdmission.VerificationEvidence}.
     *
     * @param evidence the main-toolbar admission evidence
     * @return the converted verification evidence
     */
    public static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final MainToolbarVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                evidence.adapterSliceId());
    }

    /**
     * Converts embedded-panel manifest admission evidence into {@link EditorUiProviderAdmission.VerificationEvidence}.
     *
     * @param evidence the embedded-panel admission evidence
     * @return the converted verification evidence
     */
    public static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final EmbeddedPanelVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                evidence.adapterSliceId());
    }

    /**
     * Converts top-menu manifest admission evidence into {@link EditorUiProviderAdmission.VerificationEvidence}.
     *
     * @param evidence the top-menu admission evidence
     * @return the converted verification evidence
     */
    public static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final TopMenuVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                evidence.adapterSliceId());
    }

    /**
     * Converts bounding-box overlay button admission evidence into {@link EditorUiProviderAdmission.VerificationEvidence}.
     *
     * @param evidence the bounding-box overlay button admission evidence
     * @return the converted verification evidence
     */
    public static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final BoundingBoxOverlayButtonVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                evidence.adapterSliceId());
    }

    /**
     * Converts canvas-overlay manifest admission evidence into {@link EditorUiProviderAdmission.VerificationEvidence}.
     *
     * @param evidence the canvas-overlay admission evidence
     * @return the converted verification evidence
     */
    public static EditorUiProviderAdmission.VerificationEvidence verificationEvidence(
            final CanvasOverlayVerificationManifest.AdmissionEvidence evidence) {
        return new EditorUiProviderAdmission.VerificationEvidence(
                evidence.cubismVersion(),
                evidence.artifactSize(),
                evidence.artifactSha256(),
                CanvasOverlayVerificationManifest.ADAPTER_SLICE_ID);
    }

    /**
     * Resolves the production {@link dev.turboism.ui.appearance.AppearanceHostProvider} for a verified project slice.
     *
     * @param slice the verified project-workspace slice
     * @return the host appearance provider, or an unavailable fallback
     * @throws Exception if artifact digest lookup fails
     */
    public static dev.turboism.ui.appearance.AppearanceHostProvider productionAppearanceProvider(
            final dev.turboism.adapter.HostVerificationEvidence.Slice slice) throws Exception {
        if (!java.nio.file.Files.isRegularFile(slice.verifiedArtifact())) {
            return new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider();
        }
        final String version = slice.contract().isPresent()
                ? slice.contract().orElseThrow().sourceVersion()
                : dev.turboism.mapping.verification.ProjectWorkspaceVerificationManifest.versionForArtifact(
                        dev.turboism.mapping.verification.jar.HostArtifactDigestCache.cached(slice.verifiedArtifact()));
        final java.util.function.Consumer<java.awt.Color> refreshBackground =
                dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.isReviewed(
                                dev.turboism.mapping.verification.jar.HostArtifactDigestCache.cached(
                                        slice.verifiedArtifact()))
                        ? new dev.turboism.adapter.ui.OffCanvasBackgroundHostAccess(
                                slice.verifiedArtifact(), slice.hostClassLoader())
                        : background -> {};
        return productionAppearanceProviderForVersion(
                version,
                new dev.turboism.ui.appearance.SwingFlatLafHostOperations(slice.hostClassLoader(), refreshBackground));
    }

    /**
     * Resolves the production {@link dev.turboism.ui.appearance.AppearanceHostProvider} for an explicit Cubism version.
     *
     * @param version the Cubism Editor version string
     * @param hostOperations the FlatLaf host operations adapter
     * @return the host appearance provider, or an unavailable fallback
     */
    public static dev.turboism.ui.appearance.AppearanceHostProvider productionAppearanceProviderForVersion(
            final String version,
            final dev.turboism.ui.appearance.FlatLafAppearanceHostProvider.HostOperations hostOperations) {
        if (!dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.admitsFullRuntime(version)) {
            return new dev.turboism.ui.appearance.UnavailableAppearanceHostProvider();
        }
        return new dev.turboism.ui.appearance.FlatLafAppearanceHostProvider(version, hostOperations);
    }
}
