package dev.turboism.mapping.verification;

import java.nio.file.Path;
import java.util.Set;

/** Exact reviewed selector admission for Cubism modeling-canvas overlay rendering and pointer dispatch. */
public final class CanvasOverlayVerificationManifest {

    /** Adapter slice identifier for the canvas overlay verification family. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.05-ui-canvas-overlay.json:adapterSliceId}";

    /** Capability identifier admitted by this verification manifest. */
    public static final String CAPABILITY_ID = "cubism.editor-ui.canvas-overlay";

    /** Immutable set of capability identifiers admitted by this verification manifest. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_ID);

    /** Required verified selector aliases for canvas overlay rendering and pointer dispatch. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.ui-canvas-overlay.modeling-view.update-scene",
            "cubism.ui-canvas-overlay.modeling-view.key-pressed",
            "cubism.ui-canvas-overlay.modeling-view.get-model",
            "cubism.ui-canvas-overlay.view-context.repaint-canvas",
            "cubism.ui-canvas-overlay.view-context.get-scene-graph",
            "cubism.ui-canvas-overlay.action-manager.mouse-action",
            "cubism.ui-canvas-overlay.action-manager.get-view-context");

    private CanvasOverlayVerificationManifest() {}

    /**
     * Admits a reviewed Cubism host artifact for canvas overlay rendering and pointer dispatch.
     *
     * @param artifact digest of the host jar
     * @return admission evidence naming the exact admitted version
     * @throws IllegalArgumentException if the artifact is not reviewed
     */
    public static AdmissionEvidence admissionForArtifact(final HostArtifactDigest artifact) {
        if (ReviewedHostArtifacts.CUBISM_5_0_00.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_0_00_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_01.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_0_01_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_02.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_0_02_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_03.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_0_03_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_04.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_0_04_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_05.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_0_05_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_06.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_0_06_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_00.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_1_00_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_01.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_1_01_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_02.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_1_02_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_03.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_1_03_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_00.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_2_00_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_01.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_2_01_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_02.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_2_02_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_03.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_2_03_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_00.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_3_00_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_01.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_3_01_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_02.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_3_02_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_03.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_3_03_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_04.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_3_04_VERSION, artifact.size(), artifact.sha256());
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_05.equals(artifact)) {
            return new AdmissionEvidence(
                    ReviewedHostArtifacts.CUBISM_5_3_05_VERSION, artifact.size(), artifact.sha256());
        }
        throw new IllegalArgumentException("Unsupported Cubism artifact for canvas overlay");
    }

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final AdmissionEvidence admission = admissionForArtifact(artifact);
        final String cubismVersion = admission.cubismVersion();
        final String verificationId =
                switch (cubismVersion) {
                    case "${record:cubism-5.0.00-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.0.00-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.0.01-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.0.01-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.0.02-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.0.02-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.0.03-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.0.03-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.0.04-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.0.04-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.0.05-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.0.05-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.0.06-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.0.06-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.1.00-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.1.00-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.1.01-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.1.01-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.1.02-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.1.02-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.1.03-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.1.03-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.2.00-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.2.00-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.2.01-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.2.01-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.2.02-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.2.02-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.2.03-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.2.03-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.3.00-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.3.00-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.3.01-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.3.01-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.3.02-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.3.02-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.3.03-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.3.03-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.3.04-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.3.04-ui-canvas-overlay.json:verificationId}";
                    case "${record:cubism-5.3.05-ui-canvas-overlay.json:cubismVersion}" ->
                        "${record:cubism-5.3.05-ui-canvas-overlay.json:verificationId}";
                    default ->
                        throw new IllegalArgumentException(
                                "Unsupported Cubism version for canvas overlay: " + cubismVersion);
                };
        return new PinnedVerifiedResolverWorkflow.Manifest(
                verificationId,
                cubismVersion,
                "cubism-" + cubismVersion,
                admission.artifactSize(),
                admission.artifactSha256(),
                ADAPTER_SLICE_ID,
                CAPABILITY_IDS,
                REQUIRED_ALIASES);
    }

    /**
     * Resolves the verified record path for the given Cubism host artifact.
     *
     * @param artifact digest of the host jar
     * @param directory directory containing materialized verification records
     * @return path to the record file for that artifact
     * @throws IllegalArgumentException if the artifact is not reviewed
     */
    public static Path verifiedRecordForArtifact(final HostArtifactDigest artifact, final Path directory) {
        final AdmissionEvidence admission = admissionForArtifact(artifact);
        return directory.resolve("cubism-" + admission.cubismVersion() + "-ui-canvas-overlay.json");
    }

    /**
     * Exact admission evidence returned for an admitted Cubism artifact.
     *
     * @param cubismVersion admitted Cubism version
     * @param artifactSize exact artifact byte length
     * @param artifactSha256 exact artifact SHA-256 hex digest
     */
    public record AdmissionEvidence(String cubismVersion, long artifactSize, String artifactSha256) {}
}
