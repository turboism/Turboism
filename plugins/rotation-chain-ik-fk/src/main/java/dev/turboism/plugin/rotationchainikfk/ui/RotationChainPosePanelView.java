package dev.turboism.plugin.rotationchainikfk.ui;

import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState.ChainNodeSnapshot;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.ChainBookmark;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.StorageBackend;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ValidationIssue;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.PanelView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure declarative {@link PanelView} builder for the native Rotation Chain IK/FK posing panel.
 */
public final class RotationChainPosePanelView {

    /** Action ID for toggling automatic 2-bone IK bend direction inference. */
    public static final String ACTION_IK_BEND_AUTO = "rotation-chain-ik-fk.ik.bend-auto";

    /** Action ID for selecting explicit 2-bone IK bend direction (positive CCW vs negative CW). */
    public static final String ACTION_IK_BEND_DIRECTION = "rotation-chain-ik-fk.ik.bend-direction";

    /** Action ID for updating IK softness damping distance. */
    public static final String ACTION_IK_SOFTNESS = "rotation-chain-ik-fk.ik.softness";

    /** Action ID for toggling IK bone stretch. */
    public static final String ACTION_IK_STRETCH = "rotation-chain-ik-fk.ik.stretch";

    /** Action ID for toggling IK bone compression. */
    public static final String ACTION_IK_COMPRESS = "rotation-chain-ik-fk.ik.compress";

    /** Action ID for updating IK mix blend factor. */
    public static final String ACTION_IK_MIX = "rotation-chain-ik-fk.ik.mix";

    /** Action ID for switching between {@code CURRENT_POSE} and {@code ORDINARY_KEYFORM} write targets. */
    public static final String ACTION_WRITE_TARGET = "rotation-chain-ik-fk.write-target";

    /** Action ID for switching FK coordinate space ({@code WORLD}, {@code PARENT}, {@code LOCAL}). */
    public static final String ACTION_FK_SPACE = "rotation-chain-ik-fk.fk.space";

    /** Action ID for editing one FK node's angle text field. */
    public static final String ACTION_FK_NODE_ANGLE = "rotation-chain-ik-fk.fk.node-angle";

    /** Action ID for nudging one FK node's angle by -5 degrees. */
    public static final String ACTION_FK_NODE_NUDGE_MINUS = "rotation-chain-ik-fk.fk.nudge-minus";

    /** Action ID for nudging one FK node's angle by +5 degrees. */
    public static final String ACTION_FK_NODE_NUDGE_PLUS = "rotation-chain-ik-fk.fk.nudge-plus";

    /** Action ID for executing a dry-run FK preview with zero Undo pollution. */
    public static final String ACTION_FK_PREVIEW = "rotation-chain-ik-fk.fk.preview";

    /** Action ID for committing the active FK chain pose in a single Undo group. */
    public static final String ACTION_FK_APPLY = "rotation-chain-ik-fk.fk.apply";

    /** Action ID for resetting staged FK node angles back to the model's current pose. */
    public static final String ACTION_FK_RESET = "rotation-chain-ik-fk.fk.reset";

    /** Action ID for switching preference persistence backend. */
    public static final String ACTION_STORAGE_BACKEND = "rotation-chain-ik-fk.storage.backend";

    /** Action ID for bookmarking the active discovered rotation chain. */
    public static final String ACTION_BOOKMARK_SAVE = "rotation-chain-ik-fk.bookmark.save";

    /** Action ID for loading a saved rotation chain bookmark. */
    public static final String ACTION_BOOKMARK_LOAD = "rotation-chain-ik-fk.bookmark.load";

    /** Action ID for deleting a saved rotation chain bookmark. */
    public static final String ACTION_BOOKMARK_DELETE = "rotation-chain-ik-fk.bookmark.delete";

    /** Control source ID prefix for FK node angle inputs. */
    public static final String SOURCE_PREFIX_FK_ANGLE = "fk.angle.";

    /** Control source ID prefix for FK node -5 deg nudge buttons. */
    public static final String SOURCE_PREFIX_FK_MINUS = "fk.minus.";

    /** Control source ID prefix for FK node +5 deg nudge buttons. */
    public static final String SOURCE_PREFIX_FK_PLUS = "fk.plus.";

    /** Control source ID prefix for saved bookmark load buttons. */
    public static final String SOURCE_PREFIX_BOOKMARK_LOAD = "persistence.bookmark.load.";

    /** Control source ID prefix for saved bookmark delete buttons. */
    public static final String SOURCE_PREFIX_BOOKMARK_DELETE = "persistence.bookmark.delete.";

    /** Option value for positive (CCW) bend direction. */
    public static final String BEND_OPTION_POSITIVE = "POSITIVE";

    /** Option value for negative (CW) bend direction. */
    public static final String BEND_OPTION_NEGATIVE = "NEGATIVE";

    private RotationChainPosePanelView() {}

    /**
     * Builds the declarative {@link PanelView} tree for the current plugin state.
     *
     * @param i18n plugin localization catalog
     * @param chainState current discovered chain state
     * @param preferences active per-model preferences
     * @param stagedFkAngles staged per-deformer-ID FK angles in the active {@code fkSpace}
     * @param lastSolveResult optional latest IK/FK solve result for telemetry
     * @param archiveExtensionAvailable whether project file embedded extension storage is available
     * @return immutable panel view tree
     */
    public static PanelView build(
            final PluginLocalization i18n,
            final DiscoveredChainState chainState,
            final RotationChainPreferences preferences,
            final Map<String, Float> stagedFkAngles,
            final Optional<PoseSolveResult> lastSolveResult,
            final boolean archiveExtensionAvailable) {
        return build(i18n, chainState, preferences, stagedFkAngles, lastSolveResult, archiveExtensionAvailable, true);
    }

    /**
     * Builds the declarative {@link PanelView} tree for the current plugin state, optionally
     * displaying a fail-closed numeric-mode notice when the host canvas overlay bridge is
     * unavailable.
     *
     * @param i18n plugin localization catalog
     * @param chainState current discovered chain state
     * @param preferences active per-model preferences
     * @param stagedFkAngles staged per-deformer-ID FK angles in the active {@code fkSpace}
     * @param lastSolveResult optional latest IK/FK solve result for telemetry
     * @param archiveExtensionAvailable whether PR #1668 archive extension storage is available
     * @param canvasOverlayAvailable whether the host canvas overlay rendering and pointer bridge is ready
     * @return immutable panel view tree
     */
    public static PanelView build(
            final PluginLocalization i18n,
            final DiscoveredChainState chainState,
            final RotationChainPreferences preferences,
            final Map<String, Float> stagedFkAngles,
            final Optional<PoseSolveResult> lastSolveResult,
            final boolean archiveExtensionAvailable,
            final boolean canvasOverlayAvailable) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(chainState, "chainState");
        Objects.requireNonNull(preferences, "preferences");
        Objects.requireNonNull(stagedFkAngles, "stagedFkAngles");
        Objects.requireNonNull(lastSolveResult, "lastSolveResult");

        final List<PanelView> sections = new ArrayList<>();
        sections.add(buildSummarySection(i18n, chainState, canvasOverlayAvailable));

        final List<ValidationIssue> issues = chainState.allIssues();
        if (!issues.isEmpty()) {
            sections.add(PanelView.separator());
            sections.add(buildDiagnosticsSection(i18n, issues));
        }

        sections.add(PanelView.separator());
        sections.add(buildIkSection(i18n, preferences, lastSolveResult));

        sections.add(PanelView.separator());
        sections.add(buildFkSection(i18n, chainState, preferences, stagedFkAngles));

        sections.add(PanelView.separator());
        sections.add(buildPersistenceSection(
                i18n,
                preferences,
                archiveExtensionAvailable,
                !chainState.fkNodes().isEmpty()));

        return PanelView.scroll(new PanelView.Column(sections));
    }

    private static PanelView buildSummarySection(
            final PluginLocalization i18n,
            final DiscoveredChainState chainState,
            final boolean canvasOverlayAvailable) {
        final List<PanelView> items = new ArrayList<>();
        if (!canvasOverlayAvailable) {
            items.add(PanelView.text(
                    txt(
                            i18n,
                            "banner.canvas_overlay_unavailable",
                            "Canvas overlay bridge unavailable on this host session — numeric FK/IK panel controls remain active."),
                    true));
        }
        switch (chainState.mode()) {
            case YIELDED_TO_VIRTUAL_BONE -> {
                final String boneId =
                        chainState.yieldedBoneDeformerId().map(id -> id.value()).orElse("");
                items.add(PanelView.text(fmt(
                        i18n,
                        "banner.yielded_virtual_bone",
                        "Yielded to Virtual Bone Deformer (" + boneId + "). Canvas IK handles are suppressed.",
                        boneId)));
            }
            case NONE ->
                items.add(PanelView.text(
                        txt(i18n, "banner.no_selection", "Select a native Rotation Deformer to activate IK/FK posing."),
                        true));
            case ACTIVE_CHAIN -> {
                final StringBuilder chainNames = new StringBuilder();
                for (int i = 0; i < chainState.fkNodes().size(); i++) {
                    if (i > 0) {
                        chainNames.append(" -> ");
                    }
                    chainNames.append(chainState.fkNodes().get(i).name());
                }
                items.add(PanelView.text(chainNames.toString()));
                if (chainState.virtualBoneAncestorId().isPresent()) {
                    final String ancestorId =
                            chainState.virtualBoneAncestorId().get().value();
                    items.add(PanelView.text(fmt(
                            i18n,
                            "banner.nested_under_virtual_bone",
                            "Nested under Virtual Bone Deformer (" + ancestorId + ") - solving in world space.",
                            ancestorId)));
                }
            }
        }
        return new PanelView.CollapsibleSection(txt(i18n, "panel.section.summary", "Active Chain"), true, items);
    }

    private static PanelView buildDiagnosticsSection(
            final PluginLocalization i18n, final List<ValidationIssue> issues) {
        final List<PanelView> rows = new ArrayList<>();
        for (final ValidationIssue issue : issues) {
            rows.add(PanelView.text(formatDiagnosticIssue(i18n, issue)));
        }
        return new PanelView.CollapsibleSection(
                txt(i18n, "panel.section.diagnostics", "Validation Diagnostics"), true, rows);
    }

    private static String formatDiagnosticIssue(final PluginLocalization i18n, final ValidationIssue issue) {
        final String targetId = issue.deformerId().map(DeformerId::value).orElse("");
        final String relatedId =
                issue.relatedDeformerId().map(DeformerId::value).orElse("");
        return switch (issue.code()) {
            case EMPTY_CHAIN ->
                txt(
                        i18n,
                        "diagnostics.issue.empty_chain",
                        "No rotation deformer chain is selected. Select a native Rotation Deformer to pose.");
            case DUPLICATE_NODE ->
                targetId.isEmpty()
                        ? txt(
                                i18n,
                                "diagnostics.issue.duplicate_node",
                                "A rotation deformer appears more than once in this chain. Select a clean parent-to-child chain.")
                        : fmt(
                                i18n,
                                "diagnostics.issue.duplicate_node.named",
                                "Rotation deformer " + targetId
                                        + " appears more than once in this chain. Select a clean parent-to-child chain.",
                                targetId);
            case NODE_NOT_FOUND ->
                targetId.isEmpty()
                        ? txt(
                                i18n,
                                "diagnostics.issue.node_not_found",
                                "A deformer in this chain no longer exists in the active model. Re-select a valid deformer.")
                        : fmt(
                                i18n,
                                "diagnostics.issue.node_not_found.named",
                                "Deformer " + targetId
                                        + " no longer exists in the active model. Re-select a valid deformer.",
                                targetId);
            case NOT_ROTATION_DEFORMER ->
                targetId.isEmpty()
                        ? txt(
                                i18n,
                                "diagnostics.issue.not_rotation_deformer",
                                "A node in this chain is not a Rotation Deformer. Select native Rotation Deformers only.")
                        : fmt(
                                i18n,
                                "diagnostics.issue.not_rotation_deformer.named",
                                "Deformer " + targetId
                                        + " is not a Rotation Deformer. Select native Rotation Deformers only.",
                                targetId);
            case BROKEN_PARENT_LINK ->
                !targetId.isEmpty() && !relatedId.isEmpty()
                        ? fmt(
                                i18n,
                                "diagnostics.issue.broken_parent_link.named",
                                "Rotation deformer " + targetId + " is not a direct child of " + relatedId
                                        + ". Ensure nodes form a contiguous parent-child hierarchy.",
                                targetId,
                                relatedId)
                        : txt(
                                i18n,
                                "diagnostics.issue.broken_parent_link",
                                "Chain nodes are not linked in a contiguous parent-child hierarchy. Check deformer nesting.");
            case MISSING_PARENT ->
                targetId.isEmpty()
                        ? txt(
                                i18n,
                                "diagnostics.issue.missing_parent",
                                "A deformer references a missing parent in the hierarchy. Repair the deformer parent link.")
                        : fmt(
                                i18n,
                                "diagnostics.issue.missing_parent.named",
                                "Deformer " + targetId
                                        + " references a missing parent in the hierarchy. Repair the deformer parent link.",
                                targetId);
            case PARENT_CYCLE ->
                targetId.isEmpty()
                        ? txt(
                                i18n,
                                "diagnostics.issue.parent_cycle",
                                "A circular parent-child loop was detected in the deformer hierarchy. Break the cycle before posing.")
                        : fmt(
                                i18n,
                                "diagnostics.issue.parent_cycle.named",
                                "A circular parent-child loop was detected at " + targetId
                                        + ". Break the hierarchy cycle before posing.",
                                targetId);
            case NODE_LOCKED ->
                targetId.isEmpty()
                        ? txt(
                                i18n,
                                "diagnostics.issue.node_locked",
                                "A rotation deformer in this chain is locked. Unlock it in the Inspector to pose.")
                        : fmt(
                                i18n,
                                "diagnostics.issue.node_locked.named",
                                "Rotation deformer " + targetId + " is locked. Unlock it in the Inspector to pose.",
                                targetId);
            case ANCESTOR_LOCKED ->
                !targetId.isEmpty() && !relatedId.isEmpty()
                        ? fmt(
                                i18n,
                                "diagnostics.issue.ancestor_locked.named",
                                "Rotation deformer " + targetId + " is locked by ancestor " + relatedId
                                        + ". Unlock the ancestor deformer in the Inspector to pose.",
                                targetId,
                                relatedId)
                        : txt(
                                i18n,
                                "diagnostics.issue.ancestor_locked",
                                "An ancestor deformer of this chain is locked. Unlock the parent deformer in the Inspector to pose.");
            case DEFAULT_KEYFORM_LOCKED ->
                targetId.isEmpty()
                        ? txt(
                                i18n,
                                "diagnostics.issue.default_keyform_locked",
                                "The default keyform is locked. Unlock default keyform editing or switch to another keyform.")
                        : fmt(
                                i18n,
                                "diagnostics.issue.default_keyform_locked.named",
                                "The default keyform of " + targetId
                                        + " is locked. Unlock default keyform editing or switch to another keyform.",
                                targetId);
            case KEYFORM_NOT_FOUND ->
                targetId.isEmpty()
                        ? txt(
                                i18n,
                                "diagnostics.issue.keyform_not_found",
                                "No matching parameter keyform exists at the current parameter values. Add a keyform or switch Write Target to Current Pose.")
                        : fmt(
                                i18n,
                                "diagnostics.issue.keyform_not_found.named",
                                "No matching parameter keyform exists on " + targetId
                                        + " at the current parameter values. Add a keyform or switch Write Target to Current Pose.",
                                targetId);
            case UNSUPPORTED_CHAIN_LENGTH ->
                txt(
                        i18n,
                        "diagnostics.issue.unsupported_chain_length",
                        "2D IK supports 1-bone or 2-bone chains only. Select a 1- or 2-node segment for IK, or use FK for longer chains.");
            case MISSING_EFFECTOR ->
                txt(
                        i18n,
                        "diagnostics.issue.missing_effector",
                        "2-bone IK requires a child effector or non-zero tip offset. Add a child deformer or adjust the end bone.");
        };
    }

    private static PanelView buildIkSection(
            final PluginLocalization i18n,
            final RotationChainPreferences preferences,
            final Optional<PoseSolveResult> lastSolveResult) {
        final List<PanelView> controls = new ArrayList<>();
        controls.add(PanelView.toggle(
                "ik.bendAuto",
                txt(i18n, "ik.field.bend_auto", "Auto-infer Bend Direction"),
                preferences.bendAuto(),
                ACTION_IK_BEND_AUTO));
        controls.add(PanelView.select(
                "ik.bendDirection",
                txt(i18n, "ik.field.bend_direction", "Bend Direction"),
                List.of(
                        PanelView.option(BEND_OPTION_POSITIVE, txt(i18n, "ik.bend.positive", "Positive (CCW)")),
                        PanelView.option(BEND_OPTION_NEGATIVE, txt(i18n, "ik.bend.negative", "Negative (CW)"))),
                preferences.bendPositive() ? BEND_OPTION_POSITIVE : BEND_OPTION_NEGATIVE,
                ACTION_IK_BEND_DIRECTION));
        controls.add(PanelView.textInput(
                "ik.softness",
                txt(i18n, "ik.field.softness", "Softness"),
                formatFloat(preferences.softness()),
                ACTION_IK_SOFTNESS));
        controls.add(PanelView.row(
                PanelView.toggle(
                        "ik.stretch",
                        txt(i18n, "ik.field.stretch", "Stretch"),
                        preferences.stretch(),
                        ACTION_IK_STRETCH),
                PanelView.toggle(
                        "ik.compress",
                        txt(i18n, "ik.field.compress", "Compress"),
                        preferences.compress(),
                        ACTION_IK_COMPRESS)));
        controls.add(PanelView.textInput(
                "ik.mix", txt(i18n, "ik.field.mix", "Mix (0..1)"), formatFloat(preferences.mix()), ACTION_IK_MIX));
        controls.add(PanelView.select(
                "ik.writeTarget",
                txt(i18n, "ik.field.write_target", "Write Target"),
                List.of(
                        PanelView.option(
                                WriteTargetKind.CURRENT_POSE.name(),
                                txt(i18n, "ik.write_target.current_pose", "Current Pose")),
                        PanelView.option(
                                WriteTargetKind.ORDINARY_KEYFORM.name(),
                                txt(i18n, "ik.write_target.ordinary_keyform", "Ordinary Keyform"))),
                preferences.writeTargetKind().name(),
                ACTION_WRITE_TARGET));

        if (lastSolveResult.isPresent()) {
            final PoseSolveResult res = lastSolveResult.get();
            final StringBuilder telemetry = new StringBuilder();
            telemetry.append(fmt(
                    i18n,
                    "ik.telemetry.residual",
                    "Residual: " + formatDouble(res.effectorResidualPx()) + " px",
                    formatDouble(res.effectorResidualPx())));
            if (res.clamped()) {
                telemetry.append(" | ").append(txt(i18n, "ik.telemetry.clamped", "Clamped"));
            }
            if (res.stretched()) {
                telemetry.append(" | ").append(txt(i18n, "ik.telemetry.stretched", "Stretched"));
            }
            if (res.compressed()) {
                telemetry.append(" | ").append(txt(i18n, "ik.telemetry.compressed", "Compressed"));
            }
            controls.add(PanelView.text(telemetry.toString(), true));
        }

        return new PanelView.CollapsibleSection(txt(i18n, "ik.section.title", "2D IK Parameters"), true, controls);
    }

    private static PanelView buildFkSection(
            final PluginLocalization i18n,
            final DiscoveredChainState chainState,
            final RotationChainPreferences preferences,
            final Map<String, Float> stagedFkAngles) {
        final List<PanelView> controls = new ArrayList<>();
        controls.add(PanelView.select(
                "fk.space",
                txt(i18n, "fk.field.space", "Coordinate Space"),
                List.of(
                        PanelView.option(CoordinateSpace.WORLD.name(), txt(i18n, "fk.space.world", "WORLD")),
                        PanelView.option(CoordinateSpace.PARENT.name(), txt(i18n, "fk.space.parent", "PARENT")),
                        PanelView.option(CoordinateSpace.LOCAL.name(), txt(i18n, "fk.space.local", "LOCAL"))),
                preferences.fkSpace().name(),
                ACTION_FK_SPACE));

        final String angleLabel = txt(i18n, "fk.field.angle", "Angle (deg)");
        final String minusLabel = txt(i18n, "fk.action.nudge_minus", "-5 deg");
        final String plusLabel = txt(i18n, "fk.action.nudge_plus", "+5 deg");
        final String lockedBadge = txt(i18n, "fk.node.locked_badge", "[Locked]");

        final boolean hasNodes = !chainState.fkNodes().isEmpty();
        for (final ChainNodeSnapshot node : chainState.fkNodes()) {
            final String idStr = node.deformerId().value();
            final float displayAngle = stagedFkAngles.getOrDefault(idStr, node.angleIn(preferences.fkSpace()));
            final boolean editable = !node.locked();
            final String header = node.locked() ? node.name() + " " + lockedBadge : node.name();
            controls.add(PanelView.text(header, node.locked()));
            controls.add(PanelView.row(
                    PanelView.textInput(
                            SOURCE_PREFIX_FK_ANGLE + idStr,
                            angleLabel,
                            formatFloat(displayAngle),
                            ACTION_FK_NODE_ANGLE,
                            editable),
                    PanelView.button(SOURCE_PREFIX_FK_MINUS + idStr, minusLabel, ACTION_FK_NODE_NUDGE_MINUS, editable),
                    PanelView.button(SOURCE_PREFIX_FK_PLUS + idStr, plusLabel, ACTION_FK_NODE_NUDGE_PLUS, editable)));
        }

        controls.add(PanelView.row(
                PanelView.button(
                        "fk.preview",
                        txt(i18n, "fk.action.preview", "Preview FK (Dry Run)"),
                        ACTION_FK_PREVIEW,
                        hasNodes),
                PanelView.button(
                        "fk.apply", txt(i18n, "fk.action.apply", "Apply FK (Commit)"), ACTION_FK_APPLY, hasNodes),
                PanelView.button("fk.reset", txt(i18n, "fk.action.reset", "Reset Chain"), ACTION_FK_RESET, hasNodes)));

        return new PanelView.CollapsibleSection(txt(i18n, "fk.section.title", "FK Chain Posing"), true, controls);
    }

    private static PanelView buildPersistenceSection(
            final PluginLocalization i18n,
            final RotationChainPreferences preferences,
            final boolean archiveExtensionAvailable,
            final boolean hasActiveChain) {
        final List<PanelView> controls = new ArrayList<>();
        controls.add(PanelView.select(
                "persistence.backend",
                txt(i18n, "persistence.field.backend", "Storage Backend"),
                List.of(
                        PanelView.option(
                                StorageBackend.EXTERNAL_DATA.name(),
                                txt(i18n, "persistence.backend.external_data", "Plugin Data Folder")),
                        PanelView.option(
                                StorageBackend.ARCHIVE_EXTENSION.name(),
                                txt(i18n, "persistence.backend.archive_extension", "Project File Embedded Extension"))),
                preferences.storageBackend().name(),
                ACTION_STORAGE_BACKEND));
        if (!archiveExtensionAvailable) {
            controls.add(PanelView.text(
                    txt(
                            i18n,
                            "persistence.backend.archive_unavailable",
                            "Project file embedded extension unavailable (using Plugin Data Folder)"),
                    true));
        }
        controls.add(PanelView.button(
                "persistence.bookmark.save",
                txt(i18n, "persistence.action.save_bookmark", "Bookmark Current Chain"),
                ACTION_BOOKMARK_SAVE,
                hasActiveChain));
        if (preferences.bookmarks().isEmpty()) {
            controls.add(
                    PanelView.text(txt(i18n, "persistence.field.bookmarks_empty", "No saved chain bookmarks."), true));
        } else {
            final String loadLabel = txt(i18n, "persistence.action.load_bookmark", "Load");
            final String deleteLabel = txt(i18n, "persistence.action.delete_bookmark", "Delete");
            for (final ChainBookmark bookmark : preferences.bookmarks()) {
                final int nodeCount = bookmark.chainDeformerIds().size();
                final String itemLabel = fmt(
                        i18n,
                        "persistence.bookmark.item_label",
                        bookmark.name() + " (" + nodeCount + ")",
                        bookmark.name(),
                        nodeCount);
                controls.add(PanelView.row(
                        PanelView.text(itemLabel),
                        PanelView.button(
                                SOURCE_PREFIX_BOOKMARK_LOAD + bookmark.name(), loadLabel, ACTION_BOOKMARK_LOAD),
                        PanelView.button(
                                SOURCE_PREFIX_BOOKMARK_DELETE + bookmark.name(), deleteLabel, ACTION_BOOKMARK_DELETE)));
            }
        }
        return new PanelView.CollapsibleSection(
                txt(i18n, "panel.section.persistence", "Preferences & Bookmarks"), false, controls);
    }

    private static String txt(final PluginLocalization i18n, final String key, final String fallback) {
        return i18n.text(key, fallback);
    }

    private static String fmt(
            final PluginLocalization i18n, final String key, final String fallback, final Object... args) {
        if (!i18n.isAvailable() || !i18n.contains(key)) {
            return fallback;
        }
        return i18n.format(key, args);
    }

    private static String formatFloat(final float value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String formatDouble(final double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
