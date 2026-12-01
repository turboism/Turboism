package dev.turboism.mapping.verification;

import java.util.Set;

/** Exact-version trust roots for the typed Editor file commands. */
public final class EditorFileCommandsVerificationManifest {
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.0.00-editor-file-commands.json:adapterSliceId}";
    public static final String CAPABILITY_ID = "cubism.editor-ui.file-commands";
    public static final Set<String> REQUIRED_ALIASES = Set.of(
        "cubism.editor-command.file.app-controller.instance",
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.save-scene",
        "cubism.editor-command.file.save-model",
        "cubism.editor-command.file.open-model",
        "cubism.editor-command.canvas.model-source"
    );

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        if (ReviewedHostArtifacts.CUBISM_5_0_00.equals(artifact)) {
            return manifest(
                "${record:cubism-5.0.00-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_0_00_VERSION, "${record:cubism-5.0.00-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_0_00.size(), artifact.sha256(),
                "${record:cubism-5.0.00-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_01.equals(artifact)) {
            return manifest(
                "${record:cubism-5.0.01-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_0_01_VERSION, "${record:cubism-5.0.01-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_0_01.size(), artifact.sha256(),
                "${record:cubism-5.0.01-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_02.equals(artifact)) {
            return manifest(
                "${record:cubism-5.0.02-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_0_02_VERSION, "${record:cubism-5.0.02-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_0_02.size(), artifact.sha256(),
                "${record:cubism-5.0.02-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_03.equals(artifact)) {
            return manifest(
                "${record:cubism-5.0.03-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_0_03_VERSION, "${record:cubism-5.0.03-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_0_03.size(), artifact.sha256(),
                "${record:cubism-5.0.03-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_04.equals(artifact)) {
            return manifest(
                "${record:cubism-5.0.04-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_0_04_VERSION, "${record:cubism-5.0.04-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_0_04.size(), artifact.sha256(),
                "${record:cubism-5.0.04-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_05.equals(artifact)) {
            return manifest(
                "${record:cubism-5.0.05-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_0_05_VERSION, "${record:cubism-5.0.05-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_0_05.size(), artifact.sha256(),
                "${record:cubism-5.0.05-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_0_06.equals(artifact)) {
            return manifest(
                "${record:cubism-5.0.06-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_0_06_VERSION, "${record:cubism-5.0.06-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_0_06.size(), artifact.sha256(),
                "${record:cubism-5.0.06-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_00.equals(artifact)) {
            return manifest(
                "${record:cubism-5.1.00-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_1_00_VERSION, "${record:cubism-5.1.00-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_1_00.size(), artifact.sha256(),
                "${record:cubism-5.1.00-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_01.equals(artifact)) {
            return manifest(
                "${record:cubism-5.1.01-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_1_01_VERSION, "${record:cubism-5.1.01-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_1_01.size(), artifact.sha256(),
                "${record:cubism-5.1.01-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_02.equals(artifact)) {
            return manifest(
                "${record:cubism-5.1.02-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_1_02_VERSION, "${record:cubism-5.1.02-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_1_02.size(), artifact.sha256(),
                "${record:cubism-5.1.02-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_1_03.equals(artifact)) {
            return manifest(
                "${record:cubism-5.1.03-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_1_03_VERSION, "${record:cubism-5.1.03-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_1_03.size(), artifact.sha256(),
                "${record:cubism-5.1.03-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_00.equals(artifact)) {
            return manifest(
                "${record:cubism-5.2.00-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_2_00_VERSION, "${record:cubism-5.2.00-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_2_00.size(), artifact.sha256(),
                "${record:cubism-5.2.00-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_01.equals(artifact)) {
            return manifest(
                "${record:cubism-5.2.01-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_2_01_VERSION, "${record:cubism-5.2.01-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_2_01.size(), artifact.sha256(),
                "${record:cubism-5.2.01-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_02.equals(artifact)) {
            return manifest(
                "${record:cubism-5.2.02-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_2_02_VERSION, "${record:cubism-5.2.02-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_2_02.size(), artifact.sha256(),
                "${record:cubism-5.2.02-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_2_03.equals(artifact)) {
            return manifest(
                "${record:cubism-5.2.03-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_2_03_VERSION, "${record:cubism-5.2.03-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_2_03.size(), artifact.sha256(),
                "${record:cubism-5.2.03-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_00.equals(artifact)) {
            return manifest(
                "${record:cubism-5.3.00-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_3_00_VERSION, "${record:cubism-5.3.00-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_3_00.size(), artifact.sha256(),
                "${record:cubism-5.3.00-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_01.equals(artifact)) {
            return manifest(
                "${record:cubism-5.3.01-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_3_01_VERSION, "${record:cubism-5.3.01-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_3_01.size(), artifact.sha256(),
                "${record:cubism-5.3.01-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_02.equals(artifact)) {
            return manifest(
                "${record:cubism-5.3.02-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_3_02_VERSION, "${record:cubism-5.3.02-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_3_02.size(), artifact.sha256(),
                "${record:cubism-5.3.02-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_03.equals(artifact)) {
            return manifest(
                "${record:cubism-5.3.03-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_3_03_VERSION, "${record:cubism-5.3.03-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_3_03.size(), artifact.sha256(),
                "${record:cubism-5.3.03-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_04.equals(artifact)) {
            return manifest(
                "${record:cubism-5.3.04-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_3_04_VERSION, "${record:cubism-5.3.04-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_3_04.size(), artifact.sha256(),
                "${record:cubism-5.3.04-editor-file-commands.json:adapterSliceId}"
            );
        }
        if (ReviewedHostArtifacts.CUBISM_5_3_05.equals(artifact)) {
            return manifest(
                "${record:cubism-5.3.05-editor-file-commands.json:verificationId}",
                ReviewedHostArtifacts.CUBISM_5_3_05_VERSION, "${record:cubism-5.3.05-editor-file-commands.json:profileId}",
                ReviewedHostArtifacts.CUBISM_5_3_05.size(), artifact.sha256(),
                "${record:cubism-5.3.05-editor-file-commands.json:adapterSliceId}"
            );
        }
        throw new IllegalArgumentException(
            "host artifact is not a reviewed Cubism editor-file-commands artifact");
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest(
        String verificationId, String version, String profile,
        long size, String artifactSha256, String sliceId
    ) {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            verificationId, version, profile, size, artifactSha256,
            sliceId, Set.of(CAPABILITY_ID), REQUIRED_ALIASES
        );
    }

    private EditorFileCommandsVerificationManifest() { }
}
