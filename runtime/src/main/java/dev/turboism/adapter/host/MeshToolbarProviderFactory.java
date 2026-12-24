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

    /**
     * Creates an admitted mesh-toolbar provider when the toolbar slice authorizes the feature.
     *
     * @param toolbarResolver verified member resolver for the main-toolbar slice
     * @param hostGeneration current host session generation
     * @param evidence verification evidence for the admitted toolbar slice
     * @param resources plugin UI resource registry for toolbar assets
     * @param meshToolCoordinator coordinator owning active custom mesh tools
     * @return an admitted provider, or empty when the feature is not authorized
     */
    Optional<EditorUiContributionProvider> create(
            VerifiedMemberResolver toolbarResolver,
            long hostGeneration,
            EditorUiProviderAdmission.VerificationEvidence evidence,
            EditorUiPluginResourceRegistry resources,
            MeshToolCoordinator meshToolCoordinator);

    /**
     * Returns a no-op factory used when no mesh-toolbar composition seam is supplied.
     *
     * @return a factory that always returns {@link Optional#empty()}
     */
    static MeshToolbarProviderFactory empty() {
        return (toolbarResolver, hostGeneration, evidence, resources, meshToolCoordinator) -> Optional.empty();
    }
}
