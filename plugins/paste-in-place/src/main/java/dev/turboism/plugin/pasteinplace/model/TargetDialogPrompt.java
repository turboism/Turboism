package dev.turboism.plugin.pasteinplace.model;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.resource.UiResourceService;
import java.util.List;

/** UI callback contract for prompting the user to map selected objects to paste targets. */
@FunctionalInterface
public interface TargetDialogPrompt {

    /** Candidate row prepared by the service for the target-selection dialog. */
    record TargetCandidate(
            String sourceId,
            String sourceName,
            EditObjectKind kind,
            TargetMatcher.TargetOption sourceParent,
            TargetMatcher.TargetOption initialTargetParent,
            String initialCopyName,
            String initialCopyId) {}

    /** Confirmed per-row paste target returned by the target-selection dialog. */
    record ConfirmedTarget(
            String sourceId, String targetParentId, EditObjectKind targetKind, String customName, String customId) {}

    List<ConfirmedTarget> prompt(
            CubismModel model,
            PluginLocalization i18n,
            UiResourceService uiResources,
            List<TargetCandidate> candidates,
            List<TargetMatcher.TargetOption> allOptions);
}
