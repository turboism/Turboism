package dev.turboism.adapter.cubism.modeling;

import dev.turboism.mapping.selector.ModelingSelectionSelectorContract;
import dev.turboism.mapping.verification.SelectorAdmission;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;

/**
 * Exact setupCurrentTool owner and signature, derived from the reviewed artifact record.
 *
 * @param editorVersion the editor version
 * @param ownerInternalName the owner internal name
 * @param method the method
 * @param descriptor the descriptor
 * @param hookViewChanges whether hook view changes is enabled
 */
public record ModelingToolHostProfile(
        String editorVersion, String ownerInternalName, String method, String descriptor, boolean hookViewChanges) {
    /**
     * Validates the exact native modeling-tool lifecycle target shape.
     *
     * @param editorVersion reviewed Cubism editor version
     * @param ownerInternalName internal JVM name of {@code CEAppCtrl}
     * @param method native tool-setter method name
     * @param descriptor native tool-setter JVM descriptor
     * @param hookViewChanges whether {@code CEAppCtrl.setCurrentViewContext} must also be hooked
     */
    public ModelingToolHostProfile {
        if (!ModelingSelectionSelectorContract.SUPPORTED_VERSIONS.contains(editorVersion)
                || !"com/live2d/cubism/CEAppCtrl".equals(ownerInternalName)
                || !"setupCurrentTool".equals(method)
                || !"(Lcom/live2d/cubism/view/palette/tool/toolMode/AToolGroup;Lcom/live2d/cubism/view/palette/tool/toolMode/AToolMode;Z)V"
                        .equals(descriptor)) {
            throw new IllegalArgumentException("unsupported native modeling tool lifecycle shape");
        }
    }

    /**
     * Creates a profile that hooks only {@code setupCurrentTool}, relying on native view-change listeners.
     *
     * @param editorVersion reviewed Cubism editor version
     * @param ownerInternalName internal JVM name of {@code CEAppCtrl}
     * @param method native tool-setter method name
     * @param descriptor native tool-setter JVM descriptor
     */
    public ModelingToolHostProfile(
            final String editorVersion, final String ownerInternalName, final String method, final String descriptor) {
        this(editorVersion, ownerInternalName, method, descriptor, false);
    }

    /**
     * Derives the exact tool-setter owner, descriptor, and view-change hook requirement from admitted selectors.
     *
     * @param resolver verified member resolver for the active host
     * @return derived modeling tool host profile
     */
    public static ModelingToolHostProfile from(VerifiedMemberResolver resolver) {
        if (!SelectorAdmission.authorizesModelingSelection(resolver))
            throw new IllegalStateException("modeling selectors are unavailable");
        final var selector = resolver.verifiedSelector(ModelingSelectionSelectorContract.SETUP_TOOL);
        if (selector.kind() != StaticSelector.Kind.METHOD)
            throw new IllegalStateException("modeling setter is not a method");
        final boolean hookViewChanges = !SelectorAdmission.authorizesModelingViewListeners(resolver);
        return new ModelingToolHostProfile(
                resolver.cubismVersion(),
                selector.ownerInternalName(),
                selector.memberName(),
                selector.descriptor(),
                hookViewChanges);
    }
}
