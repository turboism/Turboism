package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.selector.EditorParameterTransientPreviewSelectorContract;
import java.util.List;
import org.junit.jupiter.api.Test;

final class EditorParameterTransientPreviewSelectorContractTest {

    @Test
    void admitsTransientPreviewContractAcrossAll21ReviewedCubismEditorVersions() {
        final List<HostArtifactDigest> artifacts = ReviewedHostArtifacts.all();
        assertEquals(21, artifacts.size(), "expected all 21 reviewed Cubism Editor versions (5.0.00-5.3.05)");
        for (final HostArtifactDigest artifact : artifacts) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final var manifest = EditorModelVerificationManifest.forArtifact(artifact);
            assertEquals(
                    EditorParameterTransientPreviewSelectorContract.ADAPTER_SLICE_ID,
                    manifest.adapterSliceId(),
                    "adapter slice mismatch on Cubism " + version);
            assertTrue(
                    manifest.capabilityIds().contains(EditorParameterTransientPreviewSelectorContract.CAPABILITY_ID),
                    "CAPABILITY_ID must be admitted on Cubism " + version);
            assertTrue(
                    manifest.requiredAliases()
                            .containsAll(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES),
                    "REQUIRED_ALIASES must all be admitted on Cubism " + version);
        }
    }

    @Test
    void contractExcludesUndoAndDirtyMutationAliases() {
        assertFalse(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.edit-mode.begin"));
        assertFalse(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.edit-mode.end"));
        assertFalse(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.undo.add"));
        assertFalse(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.simple-undo.create"));
        assertFalse(EditorParameterTransientPreviewSelectorContract.REQUIRED_ALIASES.contains(
                "cubism.editor-model.modeling-document.mark-dirty"));
    }
}
