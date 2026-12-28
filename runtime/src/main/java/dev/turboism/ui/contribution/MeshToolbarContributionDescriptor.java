package dev.turboism.ui.contribution;

import dev.turboism.internal.Requirements;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.Objects;

/**
 * Immutable exact-generation custom mesh-toolbar tool contribution.
 *
 * @param pluginId the plugin id
 * @param pluginGeneration the plugin generation
 * @param toolId the tool id
 * @param label the label
 * @param iconResourcePath the icon resource path
 * @param activeIconResourcePath the active icon resource path
 * @param rollOverIconResourcePath the roll over icon resource path
 * @param selectedIconResourcePath the selected icon resource path
 * @param disabledIconResourcePath the disabled icon resource path
 * @param disabledSelectedIconResourcePath the disabled selected icon resource path
 * @param order the order
 */
public record MeshToolbarContributionDescriptor(
        String pluginId,
        long pluginGeneration,
        String toolId,
        String label,
        String iconResourcePath,
        String activeIconResourcePath,
        String rollOverIconResourcePath,
        String selectedIconResourcePath,
        String disabledIconResourcePath,
        String disabledSelectedIconResourcePath,
        int order) {
    /**
     * Creates a new {@code MeshToolbarContributionDescriptor} instance.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param toolId the tool id
     * @param label the label
     * @param iconResourcePath the icon resource path
     * @param activeIconResourcePath the active icon resource path
     * @param rollOverIconResourcePath the roll over icon resource path
     * @param selectedIconResourcePath the selected icon resource path
     * @param disabledIconResourcePath the disabled icon resource path
     * @param disabledSelectedIconResourcePath the disabled selected icon resource path
     * @param order the order
     */
    public MeshToolbarContributionDescriptor {
        pluginId = Requirements.text(pluginId, "pluginId");
        if (pluginGeneration < 0) throw new IllegalArgumentException("pluginGeneration must not be negative");
        toolId = Requirements.text(toolId, "toolId");
        label = Requirements.text(label, "label");
        iconResourcePath = resource(iconResourcePath, "iconResourcePath");
        activeIconResourcePath = resource(activeIconResourcePath, "activeIconResourcePath");
        rollOverIconResourcePath = resource(rollOverIconResourcePath, "rollOverIconResourcePath");
        selectedIconResourcePath = resource(selectedIconResourcePath, "selectedIconResourcePath");
        disabledIconResourcePath = resource(disabledIconResourcePath, "disabledIconResourcePath");
        disabledSelectedIconResourcePath =
                resource(disabledSelectedIconResourcePath, "disabledSelectedIconResourcePath");
    }

    /**
     * Creates a new {@code MeshToolbarContributionDescriptor} instance.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param toolId the tool id
     * @param label the label
     * @param iconResourcePath the icon resource path
     * @param order the order
     */
    public MeshToolbarContributionDescriptor(
            String pluginId, long pluginGeneration, String toolId, String label, String iconResourcePath, int order) {
        this(
                pluginId,
                pluginGeneration,
                toolId,
                label,
                iconResourcePath,
                iconResourcePath,
                iconResourcePath,
                iconResourcePath,
                iconResourcePath,
                iconResourcePath,
                order);
    }

    /**
     * Builds the generation-qualified contribution identity for a tool.
     *
     * @param generation the generation
     * @param toolId the tool id
     * @return the contribution id
     */
    public static String contributionId(final long generation, final String toolId) {
        if (generation < 0) throw new IllegalArgumentException("generation must not be negative");
        return generation + ":tool:" + Requirements.text(toolId, "toolId");
    }

    /**
     * Wraps this descriptor as an editor UI contribution.
     *
     * @return the contribution
     */
    public EditorUiContribution<MeshToolbarContributionDescriptor> contribution() {
        return new EditorUiContribution<>(
                new EditorUiContributionIdentity(
                        pluginId, EditorUiFamily.MESH_TOOLBAR, contributionId(pluginGeneration, toolId)),
                order,
                this);
    }

    /**
     * Validates and extracts a mesh-toolbar tool contribution.
     *
     * @param contribution the contribution
     * @return the resulting mesh toolbar contribution descriptor
     */
    public static MeshToolbarContributionDescriptor from(final EditorUiContribution<?> contribution) {
        Objects.requireNonNull(contribution, "contribution");
        if (contribution.identity().family() != EditorUiFamily.MESH_TOOLBAR
                || !(contribution.descriptor() instanceof MeshToolbarContributionDescriptor descriptor)
                || !descriptor.pluginId.equals(contribution.identity().pluginId())
                || !contributionId(descriptor.pluginGeneration, descriptor.toolId)
                        .equals(contribution.identity().contributionId())
                || contribution.order() != descriptor.order) {
            throw new IllegalArgumentException("invalid exact-generation mesh-toolbar tool contribution");
        }
        return descriptor;
    }

    private static String resource(final String value, final String name) {
        final String path = Requirements.text(value, name);
        if (path.startsWith("/") || path.contains("..") || path.contains("\\")) {
            throw new IllegalArgumentException(name + " must be a normalized plugin resource path");
        }
        return path;
    }
}
