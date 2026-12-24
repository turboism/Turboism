package dev.turboism.adapter.host;

import dev.turboism.adapter.cubism.mesh.MeshToolCoordinator;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.ui.contribution.EditorUiContributionProvider;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;
import dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry;
import java.util.Optional;

/**
 * Composition-layer seam for creating an independently admitted mesh-toolbar contribution provider.
 *
 * <p>Keeps {@code dev.turboism.adapter.host} decoupled from {@code dev.turboism.ui.mesh} while
 * letting the bootstrap composition root wire the exact-version mesh-toolbar provider.</p>
 */
@FunctionalInterface
public interface MeshToolbarProviderFactory {

    /** Returns an admitted mesh-toolbar provider when the toolbar slice authorizes the feature. */
    Optional<EditorUiContributionProvider> create(
            VerifiedMemberResolver toolbarResolver,
            long hostGeneration,
            EditorUiProviderAdmission.VerificationEvidence evidence,
            EditorUiPluginResourceRegistry resources,
            MeshToolCoordinator meshToolCoordinator);

    /** No-op factory used when no mesh-toolbar composition seam is supplied. */
    static MeshToolbarProviderFactory empty() {
        return (toolbarResolver, hostGeneration, evidence, resources, meshToolCoordinator) -> Optional.empty();
    }
}
