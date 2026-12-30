package dev.turboism.plugin.pasteinplace.model;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.resource.UiResourceService;
import java.util.List;

/** UI callback contract for prompting the user to map selected objects to paste targets. */
@FunctionalInterface
public interface TargetDialogPrompt {

    /**
     * Candidate row prepared by the service for the target-selection dialog.
     *
     * @param sourceId source object identifier
     * @param sourceName source object display name
     * @param kind source object kind
     * @param sourceParent current parent target option
     * @param initialTargetParent initially suggested target parent option
     * @param initialCopyName initial name for the pasted copy
     * @param initialCopyId initial identifier for the pasted copy
     */
    record TargetCandidate(
            String sourceId,
            String sourceName,
            EditObjectKind kind,
            TargetMatcher.TargetOption sourceParent,
            TargetMatcher.TargetOption initialTargetParent,
            String initialCopyName,
            String initialCopyId) {}

    /**
     * Confirmed per-row paste target returned by the target-selection dialog.
     *
     * @param sourceId source object identifier
     * @param targetParentId confirmed destination parent identifier
     * @param targetKind destination parent kind
     * @param customName confirmed copy display name
     * @param customId confirmed copy identifier
     */
    record ConfirmedTarget(
            String sourceId, String targetParentId, EditObjectKind targetKind, String customName, String customId) {}

    /**
     * Prompts the user to confirm paste targets for the given candidates.
     *
     * @param model active Cubism model
     * @param i18n localization bundle
     * @param uiResources host UI resource service
     * @param candidates candidate rows to display
     * @param allOptions all selectable target parent options
     * @return confirmed targets, or {@code null} when canceled
     */
    List<ConfirmedTarget> prompt(
            CubismModel model,
            PluginLocalization i18n,
            UiResourceService uiResources,
            List<TargetCandidate> candidates,
            List<TargetMatcher.TargetOption> allOptions);
}
