package dev.turboism.plugin.historypanel.service;

import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiInlineLabel;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Photoshop-style history pane projected into an embedded dock panel.
 *
 * <p>The pane projects the active document's verified Undo history when driven by
 * lifecycle events and re-contributes the panel only when the projected state changes.
 * Entry actions are registered by the owner against the same snapshot and use the typed
 * Undo/Redo service; the pane reports unavailable state instead of using an unverified
 * mutation path.</p>
 */
public final class HistoryPanelService {

    public static final String PANEL_ID = "history.panel";
    public static final String TOOLBAR_ID = "history.toolstrip";
    public static final String TOOLBAR_BUTTON_ID = "history";
    public static final String PANEL_PLACEMENT = "vertical-toolbar:" + TOOLBAR_ID + ":" + TOOLBAR_BUTTON_ID;
    private static final String PANEL_TITLE_KEY = "history.panel.title";
    private static final String PANEL_COUNT_KEY = "history.panel.count";
    public static final int PANEL_PRIORITY = 50;

    private final CubismHistory history;
    private final UiHostCapabilityService uiHost;
    private final PluginLogger logger;
    private static final String PROPERTY_VERTEX_POSITIONS = "vertexPositions";
    private static final String PROPERTY_CONTROL_POINT_POSITIONS = "controlPointPositions";
    private static final String PROPERTY_VERTEX_SELECTION = "vertexSelection";
    private static final String PROPERTY_OBJECT_SELECTION = "selection";
    private static final String PROPERTY_TRANSLATION = "translation";
    private static final String PROPERTY_KEYFORM_POSITIONS_BATCH = "keyformPositionsBatch";
    private static final String PROPERTY_SELECTION = "selection";
    private static final String CONTROL_POINT_EDIT_KEY = "history.entry.action.control-point-move";
    private static final String WARP_KEYFORM_POSITIONS_OPERATION = "cubism.warp-deformer.keyforms.set-positions";
    private static final String LABEL_SEPARATOR = " · ";
    private static final String WORD_SPACE = " ";
    private static final String TARGET_NAME_SEPARATOR = ", ";
    private static final String DEFORMER_TYPE = "DEFORMER";
    private static final String ART_MESH_TYPE = "ART_MESH";
    private static final String WARP_DEFORMER_TYPE = "WARP_DEFORMER";
    private static final String ROTATION_DEFORMER_TYPE = "ROTATION_DEFORMER";
    private static final int MAX_GROUP_TRAVERSAL_DEPTH = 8;

    private final PluginLocalization localization;
    private final HistoryRelationLabelFormatter relationLabelFormatter;
    private final Runnable onRefresh;

    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Registration panel;
    private volatile String fingerprint = "";
    private volatile HistorySnapshot renderedSnapshot;
    private volatile List<HistorySnapshot> renderedSubEditorSnapshots = List.of();

    public HistoryPanelService(
            final CubismHistory history,
            final UiHostCapabilityService uiHost,
            final PluginTaskScheduler tasks,
            final PluginLogger logger,
            final PluginLocalization localization) {
        this(history, uiHost, tasks, logger, localization, () -> {});
    }

    /**
     * @param onRefresh invoked after every successful refresh so the owner can
     *                  keep row actions (undo/redo entry moves) in sync with the
     *                  latest entry set.
     */
    public HistoryPanelService(
            final CubismHistory history,
            final UiHostCapabilityService uiHost,
            final PluginTaskScheduler tasks,
            final PluginLogger logger,
            final PluginLocalization localization,
            final Runnable onRefresh) {
        this.history = Objects.requireNonNull(history, "history");
        this.uiHost = Objects.requireNonNull(uiHost, "uiHost");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.localization = Objects.requireNonNull(localization, "localization");
        this.relationLabelFormatter = new HistoryRelationLabelFormatter(this.localization);
        this.onRefresh = Objects.requireNonNull(onRefresh, "onRefresh");
    }

    /**
     * Starts the pane with an initial refresh; the returned handle stops it.
     *
     * @return a registration handle that closes the history panel
     */
    public Registration enable() {
        refresh();
        return this::close;
    }

    /**
     * Starts the pane; the returned handle stops it.
     *
     * <p>History updates are event-driven via {@link #refreshNow()}; the {@code polling}
     * parameter is retained for compatibility and ignored.</p>
     *
     * @param polling ignored; polling has been replaced by event-driven refreshes
     * @return a registration handle that closes the history panel
     */
    public Registration enable(final boolean polling) {
        return enable();
    }

    /**
     * Re-reads the history and re-contributes the pane when the projection changed.
     *
     * <p>Event-driven owners call this from a history or selection lifecycle event. It runs inline
     * on the delivery lane, so a pane that is already showing the same projection costs one
     * fingerprint computation and no host repaint.</p>
     */
    public void refreshNow() {
        if (closed.get()) {
            return;
        }
        refresh();
    }

    /** Provides the binding of the rows currently shown in the panel. */
    public Optional<HistorySnapshot> renderedSnapshot() {
        return Optional.ofNullable(renderedSnapshot);
    }

    private void close() {
        closed.set(true);
        final Registration current = panel;
        panel = null;
        if (current != null) {
            current.close();
        }
    }

    @SuppressWarnings("ReferenceEquality") // Reuse this exact immutable projection, not a value-equal copy.
    private void refresh() {
        try {
            final HistorySnapshot snapshot = history.snapshot();
            final List<HistorySnapshot> subSnapshots = safeSubEditorSnapshots();
            // The verified provider hands back the identical immutable snapshot while the host
            // history is unchanged; that identity check skips re-hashing every entry and detail.
            if (snapshot == renderedSnapshot && subSnapshots.equals(renderedSubEditorSnapshots)) {
                return;
            }
            final String nextFingerprint = fingerprint(snapshot, subSnapshots);
            if (nextFingerprint.equals(fingerprint)) {
                return;
            }
            replacePanel(render(snapshot, subSnapshots));
            // Only advance the fingerprint after the panel was re-contributed
            // successfully, so a transient EDT failure retries next poll.
            fingerprint = nextFingerprint;
            renderedSnapshot = snapshot;
            renderedSubEditorSnapshots = subSnapshots;
            onRefresh.run();
            logger.info("History panel refreshed: " + nextFingerprint
                    + " entries=" + snapshot.entries().size()
                    + " subEditors=" + subSnapshots.size()
                    + " position=" + snapshot.position());
        } catch (RuntimeException failure) {
            logger.warn("History panel refresh failed safely: " + failure.getMessage());
        }
    }

    private List<HistorySnapshot> safeSubEditorSnapshots() {
        try {
            final List<HistorySnapshot> raw = history.subEditorSnapshots();
            return raw == null ? List.of() : List.copyOf(raw);
        } catch (RuntimeException failure) {
            return List.of();
        }
    }

    private void replacePanel(final PanelView content) {
        // A stable panel ID lets the toolbar flyout retain its viewport.
        panel = uiHost.contributeEmbeddedPanel(new EmbeddedPanelContribution(
                PANEL_ID, localization.text(PANEL_TITLE_KEY), PANEL_PLACEMENT, PANEL_PRIORITY, content, true));
    }

    private static String fingerprint(final HistorySnapshot snapshot, final List<HistorySnapshot> subSnapshots) {
        final StringBuilder fp = new StringBuilder();
        if (snapshot.availability() != HistorySnapshot.Availability.AVAILABLE) {
            fp.append("unavailable");
        } else {
            fp.append(snapshot.generation())
                    .append(':')
                    .append(snapshot.revision())
                    .append(':')
                    .append(snapshot.entries().hashCode());
        }
        for (final HistorySnapshot sub : subSnapshots) {
            if (sub == null || sub.availability() != HistorySnapshot.Availability.AVAILABLE) {
                continue;
            }
            fp.append("|sub:")
                    .append(sub.managerBindingId())
                    .append(':')
                    .append(sub.generation())
                    .append(':')
                    .append(sub.revision())
                    .append(':')
                    .append(sub.position())
                    .append(':')
                    .append(sub.entries().hashCode());
        }
        return fp.toString();
    }

    PanelView render(final HistorySnapshot snapshot) {
        return render(snapshot, List.of());
    }

    PanelView render(final HistorySnapshot snapshot, final List<HistorySnapshot> subSnapshots) {
        final int totalEntries = snapshot.entries().size()
                + subSnapshots.stream()
                        .filter(s -> s != null && s.availability() == HistorySnapshot.Availability.AVAILABLE)
                        .mapToInt(s -> s.entries().size())
                        .sum();
        final PanelView status = PanelView.spaceBetween(
                PanelView.text(localization.text(PANEL_TITLE_KEY)),
                PanelView.text(localization.format(PANEL_COUNT_KEY, totalEntries)));
        return PanelView.column(status, PanelView.separator(), PanelView.scroll(renderRows(snapshot, subSnapshots)));
    }

    private PanelView renderRows(final HistorySnapshot snapshot, final List<HistorySnapshot> subSnapshots) {
        final List<HistorySnapshot> activeSubs = subSnapshots.stream()
                .filter(s -> s != null
                        && s.availability() == HistorySnapshot.Availability.AVAILABLE
                        && !s.entries().isEmpty())
                .toList();
        if (snapshot.availability() != HistorySnapshot.Availability.AVAILABLE && activeSubs.isEmpty()) {
            return PanelView.column(
                    PanelView.text(localization.text("history.panel.unavailable")),
                    PanelView.text(localization.text("history.panel.unavailable.detail")));
        }
        final List<PanelView> children = new ArrayList<>();
        if (snapshot.availability() == HistorySnapshot.Availability.AVAILABLE) {
            if (snapshot.entries().isEmpty() && activeSubs.isEmpty()) {
                children.add(PanelView.text(localization.text("history.panel.empty")));
            }
            boolean first = true;
            for (final HistoryEntry entry : snapshot.entries()) {
                // Two-pixel row separator between adjacent entries only; the last
                // entry gets no trailing separator.
                if (!first) {
                    children.add(PanelView.separator());
                }
                first = false;
                // Forked entries (neither undoable nor redoable) never appear in
                // the snapshot's reachable set (SDK contract: contiguous from zero),
                // so they are removed from the list by construction.
                children.add(renderEntry(snapshot.position(), entry));
            }
        }
        for (final HistorySnapshot sub : activeSubs) {
            if (!children.isEmpty()) {
                children.add(PanelView.separator());
            }
            children.add(PanelView.text(localization.format(
                    "history.panel.sub-editor.header", sub.entries().size())));
            for (final HistoryEntry entry : sub.entries()) {
                children.add(PanelView.separator());
                children.add(renderSubEditorEntry(entry));
            }
        }
        // The whole undo/redo list lives inside a scroll view; rows are
        // compact with no vertical padding between them.
        return PanelView.column(children.toArray(PanelView[]::new));
    }

    private PanelView renderSubEditorEntry(final HistoryEntry entry) {
        final RowPresentation presentation = rowPresentation(entry.detail(), "");
        final String label =
                presentation.inlineLabel().map(UiInlineLabel::fallbackText).orElse(presentation.plainLabel());
        return PanelView.text(label);
    }

    /** Returns the localized action label for a navigable history entry. */
    public String entryActionLabel(final HistoryEntry entry) {
        Objects.requireNonNull(entry, "entry");
        final RowPresentation presentation = rowPresentation(entry.detail(), "");
        return presentation.inlineLabel().map(UiInlineLabel::fallbackText).orElse(presentation.plainLabel());
    }

    private PanelView renderEntry(final int cursor, final HistoryEntry entry) {
        final HistoryEntryDetail semantic = entry.detail();
        final Optional<String> stableId = entry.entryId().map(id -> id.value());
        final String identity =
                stableId.map(HistoryPanelService::encodedEntryId).orElse("unavailable." + entry.index());
        final String unavailable =
                stableId.isEmpty() ? " · " + localization.text("history.entry.navigation.unavailable") : "";
        final boolean applied = entry.index() < cursor;
        final boolean grayed = !applied || stableId.isEmpty();
        final String actionId =
                stableId.map(HistoryPanelService::moveActionId).orElse("history.entry.unavailable." + entry.index());
        final RowPresentation presentation = rowPresentation(semantic, unavailable);
        if (presentation.inlineLabel().isPresent()) {
            return PanelView.toggle(
                    "history.entry.toggle." + identity,
                    presentation.inlineLabel().orElseThrow(),
                    applied,
                    grayed,
                    actionId);
        }
        return PanelView.toggle(
                "history.entry.toggle." + identity, presentation.plainLabel(), applied, grayed, actionId);
    }

    private RowPresentation rowPresentation(final HistoryEntryDetail semantic, final String unavailable) {
        final Optional<UiInlineLabel> richLabel = richInlineLabel(semantic, unavailable)
                .or(() -> promotedChildLabel(semantic, unavailable))
                .or(() -> groupedMultiTargetLabel(semantic, unavailable));
        if (richLabel.isPresent()) {
            return new RowPresentation(richLabel, richLabel.orElseThrow().fallbackText());
        }
        final List<HistoryTarget> targets = collectUniqueTargets(semantic);
        final boolean controlPoints = isKnownWarpControlEdit(semantic.origin())
                || firstGroupedChange(semantic, 0)
                        .filter(change -> isControlPointChange(change, targets))
                        .isPresent();
        final String subject = controlPoints ? deformerNames(targets) : targetNames(targets);
        final String headline = (controlPoints
                        ? localization.text(CONTROL_POINT_EDIT_KEY)
                        : detailHeadline(semantic, targets.size(), !subject.isEmpty()))
                + unavailable;
        final Optional<IconSpec> icon = commonIcon(semantic.origin(), targets);
        final Optional<UiInlineLabel> fallbackLabel = subjectActionLabel(icon, subject, headline);
        if (fallbackLabel.isPresent()) {
            return new RowPresentation(
                    fallbackLabel, fallbackLabel.orElseThrow().fallbackText());
        }
        final String plain = subject.isEmpty() ? headline : subject + WORD_SPACE + headline;
        return new RowPresentation(Optional.empty(), plain);
    }

    private record RowPresentation(Optional<UiInlineLabel> inlineLabel, String plainLabel) {}

    private Optional<UiInlineLabel> richInlineLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                || detail.changes().isEmpty()) {
            return Optional.empty();
        }
        final Optional<UiInlineLabel> meshAction = meshActionLabel(detail, unavailable);
        if (meshAction.isPresent()) {
            return meshAction;
        }
        final HistoryChange change = detail.changes().get(0);
        if (detail.changes().size() != 1
                && !detail.changes().stream()
                        .allMatch(candidate -> candidate.operation() == HistoryChange.Operation.MOVE
                                && candidate
                                        .property()
                                        .filter(PROPERTY_TRANSLATION::equals)
                                        .isPresent()
                                && candidate.targetIndex().equals(change.targetIndex()))) {
            return Optional.empty();
        }
        if (change.relation().isPresent()) {
            return richRelationInlineLabel(detail, change, unavailable);
        }
        if (detail.targets().size() != 1
                || change.targetIndex().filter(index -> index == 0).isEmpty()
                || (change.operation() != HistoryChange.Operation.MOVE
                        && ((change.context().kind() == HistoryEditContext.Kind.UNKNOWN
                                        && detail.group().isEmpty())
                                || (change.context().kind() == HistoryEditContext.Kind.KEYFORM
                                        && change.context().coordinates().isEmpty())))) {
            return Optional.empty();
        }
        final HistoryTarget target = detail.targets().get(0);
        final Optional<IconSpec> icon = iconFor(target.type());
        final Optional<String> displayName = target.displayName().filter(name -> !name.isBlank());
        final boolean vertexMove = change.operation() == HistoryChange.Operation.SET
                && change.property().filter(PROPERTY_VERTEX_POSITIONS::equals).isPresent();
        final boolean controlPointMove = isControlPointChange(change, detail.targets());
        final Optional<String> action = vertexMove
                ? Optional.of(localization.text("history.entry.action.vertex-move"))
                : controlPointMove ? Optional.of(localization.text(CONTROL_POINT_EDIT_KEY)) : richAction(change);
        if (displayName.isEmpty()
                || action.isEmpty()
                || (icon.isEmpty() && target(target).isEmpty())) {
            return Optional.empty();
        }

        return subjectActionLabel(icon, displayName.orElseThrow(), action.orElseThrow() + unavailable);
    }

    private Optional<UiInlineLabel> meshActionLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.targets().isEmpty()
                || detail.targets().stream().anyMatch(target -> !ART_MESH_TYPE.equals(target.type()))) {
            return Optional.empty();
        }
        final String actionKey;
        if (detail.changes().stream().allMatch(change -> isSetProperty(change, PROPERTY_VERTEX_POSITIONS))) {
            actionKey = "history.entry.action.vertex-move";
        } else if (detail.changes().stream()
                .allMatch(change -> isSetProperty(change, PROPERTY_VERTEX_SELECTION)
                        || isSetProperty(change, PROPERTY_OBJECT_SELECTION))) {
            actionKey = detail.changes().stream().anyMatch(change -> isSetProperty(change, PROPERTY_VERTEX_SELECTION))
                    ? "history.entry.action.vertex-selection"
                    : "history.entry.action.selection";
        } else {
            return Optional.empty();
        }
        final String subject = targetNames(detail.targets());
        return subject.isEmpty()
                ? Optional.empty()
                : subjectActionLabel(iconFor(ART_MESH_TYPE), subject, localization.text(actionKey) + unavailable);
    }

    private static boolean isSetProperty(final HistoryChange change, final String property) {
        return change.operation() == HistoryChange.Operation.SET
                && change.property().filter(property::equals).isPresent();
    }

    /**
     * A host group whose own detail carries no direct change can still prove exactly one
     * child edit (for example a Parts-tree drag the host recorded as one grouped move, or a
     * vertex edit bundled with the host's unmapped selection-undo child). When exactly one
     * untruncated child carries changes, that child headlines the row instead of falling back
     * to the raw host label; unmapped siblings stay represented by the partial metadata.
     */
    private Optional<UiInlineLabel> promotedChildLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                || !detail.changes().isEmpty()) {
            return Optional.empty();
        }
        final HistoryGroup group = detail.group().orElse(null);
        if (group == null || group.truncated()) {
            return Optional.empty();
        }
        HistoryEntryDetail proven = null;
        for (final HistoryEntryDetail child : group.children()) {
            if (child.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                    || child.changes().isEmpty()) {
                continue;
            }
            if (proven != null) {
                return Optional.empty();
            }
            proven = child;
        }
        if (proven == null) {
            return Optional.empty();
        }
        return richInlineLabel(proven, unavailable);
    }

    /** Gives related edits one action so the timeline can retain their shared undo step. */
    private Optional<UiInlineLabel> groupedMultiTargetLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                || detail.group().isEmpty()) {
            return Optional.empty();
        }
        final List<HistoryTarget> targets = collectUniqueTargets(detail);
        if (targets.size() < 2) {
            return Optional.empty();
        }
        final HistoryTarget primary = targets.get(0);
        final Optional<IconSpec> icon = iconFor(primary.type());
        final Optional<HistoryChange> primaryChange = firstGroupedChange(detail, 0);
        if (icon.isEmpty() || primaryChange.isEmpty()) {
            return Optional.empty();
        }
        final HistoryChange change = primaryChange.orElseThrow();
        if (isControlPointChange(change, targets)) {
            return subjectActionLabel(
                    icon, deformerNames(targets), localization.text(CONTROL_POINT_EDIT_KEY) + unavailable);
        }
        final String subject = targetNames(targets);
        if (subject.isEmpty()) {
            return Optional.empty();
        }
        final boolean vertexMove = change.operation() == HistoryChange.Operation.SET
                && change.property().filter(PROPERTY_VERTEX_POSITIONS::equals).isPresent();
        final Optional<String> action =
                vertexMove ? Optional.of(localization.text("history.entry.action.vertex-move")) : richAction(change);
        if (action.isEmpty()) {
            return Optional.empty();
        }
        return subjectActionLabel(icon, subject, action.orElseThrow() + unavailable);
    }

    private static List<HistoryTarget> collectUniqueTargets(final HistoryEntryDetail detail) {
        final List<HistoryTarget> result = new ArrayList<>();
        collectTargetsInto(detail, result, 0);
        return result;
    }

    private static void collectTargetsInto(
            final HistoryEntryDetail detail, final List<HistoryTarget> accumulator, final int depth) {
        if (depth > MAX_GROUP_TRAVERSAL_DEPTH) {
            return;
        }
        for (final HistoryTarget target : detail.targets()) {
            if (!accumulator.contains(target)) {
                accumulator.add(target);
            }
        }
        detail.group().ifPresent(group -> {
            for (final HistoryEntryDetail child : group.children()) {
                collectTargetsInto(child, accumulator, depth + 1);
            }
        });
    }

    private static Optional<HistoryChange> firstGroupedChange(final HistoryEntryDetail detail, final int depth) {
        if (depth > MAX_GROUP_TRAVERSAL_DEPTH) {
            return Optional.empty();
        }
        if (!detail.changes().isEmpty()) {
            return Optional.of(detail.changes().get(0));
        }
        if (detail.group().isEmpty()) {
            return Optional.empty();
        }
        for (final HistoryEntryDetail child : detail.group().orElseThrow().children()) {
            final Optional<HistoryChange> found = firstGroupedChange(child, depth + 1);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private Optional<UiInlineLabel> richRelationInlineLabel(
            final HistoryEntryDetail detail, final HistoryChange change, final String unavailable) {
        final Optional<Integer> targetIndex = change.targetIndex();
        if (targetIndex.isEmpty()
                || targetIndex.orElseThrow() >= detail.targets().size()) {
            return Optional.empty();
        }
        final Optional<HistoryRelationChange> relation = change.relation();
        if (relation.isEmpty()) {
            return Optional.empty();
        }
        final Optional<UiInlineLabel> relationLabel = relationLabelFormatter.format(
                relation.orElseThrow(), detail.targets().get(targetIndex.orElseThrow()));
        if (relationLabel.isEmpty()) {
            return Optional.empty();
        }

        final List<UiInlineLabel.Run> runs = new ArrayList<>();
        runs.addAll(relationLabel.orElseThrow().runs());
        appendBoundedTextRuns(runs, unavailable);
        return Optional.of(UiInlineLabel.of(runs));
    }

    static void appendBoundedTextRuns(final List<UiInlineLabel.Run> runs, final String text) {
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + UiInlineLabel.MAX_RUN_TEXT_LENGTH, text.length());
            if (end < text.length()
                    && Character.isHighSurrogate(text.charAt(end - 1))
                    && Character.isLowSurrogate(text.charAt(end))) {
                end--;
            }
            if (end == start) {
                end = text.offsetByCodePoints(start, 1);
            }
            runs.add(UiInlineLabel.textRun(text.substring(start, end)));
            start = end;
        }
    }

    private Optional<String> richAction(final HistoryChange change) {
        return switch (change.operation()) {
            case SET ->
                change.property()
                        .flatMap(this::property)
                        .map(property -> localization.format("history.entry.action.set", property));
            case ADD ->
                change.property().isEmpty()
                        ? Optional.of(localization.text("history.entry.action.add"))
                        : Optional.empty();
            case REMOVE ->
                change.property().isEmpty()
                        ? Optional.of(localization.text("history.entry.action.remove"))
                        : Optional.empty();
            case MOVE -> Optional.of(localization.text("history.entry.action.move"));
            case UNKNOWN -> Optional.empty();
        };
    }

    private static Optional<IconSpec> iconFor(final String type) {
        return switch (type) {
            case ART_MESH_TYPE -> Optional.of(new IconSpec(CubismIcon.ART_MESH, "history.icon.art-mesh"));
            case WARP_DEFORMER_TYPE ->
                Optional.of(new IconSpec(CubismIcon.WARP_DEFORMER, "history.icon.warp-deformer"));
            case ROTATION_DEFORMER_TYPE ->
                Optional.of(new IconSpec(CubismIcon.ROTATION_DEFORMER, "history.icon.rotation-deformer"));
            case "PART" -> Optional.of(new IconSpec(CubismIcon.PART, "history.icon.part"));
            default -> Optional.empty();
        };
    }

    private record IconSpec(CubismIcon icon, String fallbackKey) {}

    /** Uses a common geometry icon when the history proves one object type. */
    private static Optional<IconSpec> commonIcon(final HistoryOrigin origin, final List<HistoryTarget> targets) {
        if (targets.isEmpty()) {
            return isKnownWarpControlEdit(origin) ? iconFor(WARP_DEFORMER_TYPE) : Optional.empty();
        }
        final String type = targets.get(0).type();
        return targets.stream().allMatch(target -> type.equals(target.type())) ? iconFor(type) : Optional.empty();
    }

    private Optional<UiInlineLabel> subjectActionLabel(
            final Optional<IconSpec> icon, final String subject, final String headline) {
        if (icon.isEmpty() && subject.isEmpty()) {
            return Optional.empty();
        }
        final String iconName =
                icon.map(spec -> localization.text(spec.fallbackKey())).orElse("");
        final int iconLength = icon.isPresent() ? iconName.length() + WORD_SPACE.length() : 0;
        final int subjectLength = subject.isEmpty() ? 0 : subject.length() + WORD_SPACE.length();
        if (iconLength + subjectLength + headline.length() > UiInlineLabel.MAX_TOTAL_TEXT_LENGTH) {
            return Optional.empty();
        }
        final List<UiInlineLabel.Run> runs = new ArrayList<>();
        icon.ifPresent(spec -> {
            runs.add(UiInlineLabel.iconRun(new UiIconRef(spec.icon()), iconName));
            runs.add(UiInlineLabel.textRun(WORD_SPACE));
        });
        if (!subject.isEmpty()) {
            appendObjectName(runs, subject);
            runs.add(UiInlineLabel.textRun(WORD_SPACE));
        }
        appendBoundedTextRuns(runs, headline);
        return runs.size() <= UiInlineLabel.MAX_RUNS ? Optional.of(UiInlineLabel.of(runs)) : Optional.empty();
    }

    /** Delimits a literal name span for the native history renderer. */
    static void appendObjectName(final List<UiInlineLabel.Run> runs, final String name) {
        runs.add(UiInlineLabel.textRun(""));
        appendBoundedTextRuns(runs, name);
        runs.add(UiInlineLabel.textRun(""));
    }

    private String detailHeadline(final HistoryEntryDetail detail, final int affected, final boolean named) {
        final boolean labelOnly = detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY;
        // A group detail only carries a root change when the decoder hoisted a proven
        // single-subject group — exactly one change naming the shared fact. Aggregated groups
        // still headline their localized fallback alone.
        final boolean hoisted = detail.group().isEmpty() || detail.changes().size() == 1;
        final Optional<String> semanticChange = labelOnly || !hoisted || named
                ? Optional.empty()
                : detail.changes().stream()
                        .map(change -> change(detail, change))
                        .flatMap(Optional::stream)
                        .findFirst();
        final StringBuilder result = new StringBuilder(semanticChange.orElseGet(() -> fallbackHeadline(detail)));
        if (detail.detailLevel() != HistoryAction.DetailLevel.PARTIAL) {
            result.append(LABEL_SEPARATOR)
                    .append(localization.text(
                            "history.entry.level." + detail.detailLevel().name().toLowerCase(Locale.ROOT)));
        }
        if (!named) {
            result.append(LABEL_SEPARATOR).append(localization.format("history.entry.affected", affected));
        }
        if (semanticChange.isPresent() && detail.changes().size() > 1) {
            result.append(" +").append(detail.changes().size() - 1);
        } else if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY) {
            result.append(LABEL_SEPARATOR).append(localization.text("history.entry.no-detail"));
        }
        return result.toString();
    }

    private String fallbackHeadline(final HistoryEntryDetail detail) {
        final String code = detail.degradationCode().orElse("");
        final boolean grouped = detail.group().isPresent();
        final boolean truncated = detail.group().map(HistoryGroup::truncated).orElse(false);
        final String key =
                switch (code) {
                    case "history.detail.group-truncated", "history.detail.transaction-limit" ->
                        "history.entry.fallback.group-truncated";
                    case "history.detail.group-partial",
                            "history.detail.group-scope-vary",
                            "history.detail.group-values-vary",
                            "history.detail.group-shape-invalid",
                            "history.detail.transaction-partial" ->
                        truncated ? "history.entry.fallback.group-truncated" : "history.entry.fallback.group";
                    case "history.detail.post-state-unavailable",
                            "history.after-value-unavailable",
                            "history.before-value-unavailable",
                            "history.capture.after-unavailable" -> "history.entry.fallback.post-state-unavailable";
                    case "history.detail.node-or-depth-limit" -> "history.entry.fallback.limit";
                    case "history.detail.class-unsupported",
                            "history.semantic-operation-unmapped",
                            "history.detail.label-only",
                            "history.detail.legacy-contribution" ->
                        grouped
                                ? (truncated
                                        ? "history.entry.fallback.group-truncated"
                                        : "history.entry.fallback.group")
                                : "history.entry.fallback.unmapped";
                    default -> {
                        if (grouped) {
                            yield truncated ? "history.entry.fallback.group-truncated" : "history.entry.fallback.group";
                        }
                        if (detail.detailLevel() == HistoryAction.DetailLevel.PARTIAL) {
                            yield "history.entry.fallback.partial";
                        }
                        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY) {
                            yield "history.entry.fallback.unmapped";
                        }
                        yield "history.entry.fallback.edit";
                    }
                };
        return localization.text(key);
    }

    private static boolean isDeformer(final HistoryTarget target) {
        return switch (target.type()) {
            case DEFORMER_TYPE, WARP_DEFORMER_TYPE, ROTATION_DEFORMER_TYPE -> true;
            default -> false;
        };
    }

    private static String deformerNames(final List<HistoryTarget> targets) {
        return targetNames(
                targets.stream().filter(HistoryPanelService::isDeformer).toList());
    }

    private static String targetNames(final List<HistoryTarget> targets) {
        return targets.stream()
                .map(HistoryTarget::displayName)
                .flatMap(Optional::stream)
                .filter(name -> !name.isBlank())
                .collect(java.util.stream.Collectors.joining(TARGET_NAME_SEPARATOR));
    }

    private static boolean isControlPointChange(final HistoryChange change, final List<HistoryTarget> targets) {
        return change.operation() == HistoryChange.Operation.SET
                && change.property()
                        .filter(property -> PROPERTY_CONTROL_POINT_POSITIONS.equals(property)
                                || PROPERTY_KEYFORM_POSITIONS_BATCH.equals(property)
                                        && !targets.isEmpty()
                                        && targets.stream()
                                                .allMatch(target -> WARP_DEFORMER_TYPE.equals(target.type())))
                        .isPresent();
    }

    private static boolean isKnownWarpControlEdit(final HistoryOrigin origin) {
        return origin.kind() == HistoryOrigin.Kind.TURBOISM
                && origin.operationId()
                        .filter(WARP_KEYFORM_POSITIONS_OPERATION::equals)
                        .isPresent();
    }

    private Optional<String> change(final HistoryEntryDetail detail, final HistoryChange change) {
        final Optional<HistoryTarget> target = change.targetIndex()
                .filter(index -> index < detail.targets().size())
                .map(detail.targets()::get);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        final Optional<String> targetText = target(target.orElseThrow());
        final Optional<String> contextText = context(change.context());
        if (targetText.isEmpty() || contextText.isEmpty()) {
            return Optional.empty();
        }
        if (change.operation() == HistoryChange.Operation.SET) {
            final Optional<String> propertyText = change.property().flatMap(this::property);
            if (propertyText.isEmpty()) {
                return Optional.empty();
            }
            if (change.before().isPresent() && change.after().isPresent()) {
                return Optional.of(localization.format(
                        "history.entry.change.set",
                        targetText.orElseThrow(),
                        contextText.orElseThrow(),
                        propertyText.orElseThrow(),
                        change.before().orElseThrow(),
                        change.after().orElseThrow()));
            }
            if (change.after().isPresent()) {
                return Optional.of(localization.format(
                        "history.entry.change.set-after",
                        targetText.orElseThrow(),
                        contextText.orElseThrow(),
                        propertyText.orElseThrow(),
                        change.after().orElseThrow()));
            }
        }
        if (change.operation() == HistoryChange.Operation.ADD) {
            return Optional.of(localization.format(
                    "history.entry.change.add", targetText.orElseThrow(), contextText.orElseThrow()));
        }
        if (change.operation() == HistoryChange.Operation.REMOVE) {
            return Optional.of(localization.format(
                    "history.entry.change.remove", targetText.orElseThrow(), contextText.orElseThrow()));
        }
        if (change.operation() == HistoryChange.Operation.MOVE) {
            final String amount;
            if (change.before().isPresent() && change.after().isPresent()) {
                amount = " " + change.before().orElseThrow() + "→"
                        + change.after().orElseThrow();
            } else {
                amount = change.after().map(value -> " " + value).orElse("");
            }
            return Optional.of(localization.format(
                    "history.entry.change.move", targetText.orElseThrow(), contextText.orElseThrow(), amount));
        }
        return Optional.empty();
    }

    private Optional<String> context(final HistoryEditContext context) {
        return switch (context.kind()) {
            case OBJECT, DOCUMENT -> Optional.of("");
            case DEFAULT_FORM -> Optional.of(localization.text("history.entry.context.default-form"));
            case KEYFORM -> {
                if (context.coordinates().isEmpty()) {
                    yield Optional.empty();
                }
                final List<String> coordinates = new ArrayList<>();
                for (final var coordinate : context.coordinates()) {
                    final Optional<String> parameter =
                            coordinate.parameter().displayName().or(coordinate.parameter()::id);
                    if (parameter.isEmpty()) {
                        yield Optional.empty();
                    }
                    coordinates.add(localization.format(
                            "history.entry.context.coordinate", parameter.orElseThrow(), coordinate.value()));
                }
                yield Optional.of(localization.format("history.entry.context.keyform", String.join(", ", coordinates)));
            }
            case UNKNOWN -> Optional.empty();
        };
    }

    Optional<String> property(final String property) {
        final String key =
                switch (property) {
                    case "value" -> "history.property.value";
                    case "name" -> "history.property.name";
                    case "id" -> "history.property.id";
                    case "intensity" -> "history.property.intensity";
                    case "drawableA" -> "history.property.drawable-a";
                    case "drawableB" -> "history.property.drawable-b";
                    case "opacity" -> "history.property.opacity";
                    case "drawOrder" -> "history.property.draw-order";
                    case "multiplyColor" -> "history.property.multiply-color";
                    case "screenColor" -> "history.property.screen-color";
                    case "vertexPositions" -> "history.property.vertex-positions";
                    case "controlPointPositions" -> "history.property.control-point-positions";
                    case "angle" -> "history.property.angle";
                    case "origin" -> "history.property.origin";
                    case "scale" -> "history.property.scale";
                    case "reflectX" -> "history.property.reflect-x";
                    case "reflectY" -> "history.property.reflect-y";
                    case "translation" -> "history.property.translation";
                    case "visible" -> "history.property.visible";
                    case "locked" -> "history.property.locked";
                    case "culling" -> "history.property.culling";
                    case "col" -> "history.property.col";
                    case "row" -> "history.property.row";
                    case "meshTopology" -> "history.property.mesh-topology";
                    case "keyforms" -> "history.property.keyforms";
                    case "brushGuid" -> "history.property.brush-guid";
                    case "curveType" -> "history.property.curve-type";
                    case "labelColor" -> "history.property.label-color";
                    case "autoYureConfig" -> "history.property.auto-yure-config";
                    case "originalShape" -> "history.property.original-shape";
                    case "keyValue" -> "history.property.key-value";
                    case "baseParameterMap" -> "history.property.base-parameter-map";
                    case "frame" -> "history.property.frame";
                    case "frames" -> "history.property.frames";
                    case "atlasLayout" -> "history.property.atlas-layout";
                    case "sliderValue" -> "history.property.slider-value";
                    case "config" -> "history.property.config";
                    case "genericUndo" -> "history.property.generic-undo";
                    case "invertClippingMask" -> "history.property.invert-clipping-mask";
                    case "affineMatrix" -> "history.property.affine-matrix";
                    case "atlasIndex" -> "history.property.atlas-index";
                    case "atlasSize" -> "history.property.atlas-size";
                    case "attrValue" -> "history.property.attr-value";
                    case "effectIndex" -> "history.property.effect-index";
                    case "effectSettings" -> "history.property.effect-settings";
                    case "frameRange" -> "history.property.frame-range";
                    case "layerIndex" -> "history.property.layer-index";
                    case "layerOrder" -> "history.property.layer-order";
                    case "layerState" -> "history.property.layer-state";
                    case "legacyUiState" -> "history.property.legacy-ui-state";
                    case "morphEditorState" -> "history.property.morph-editor-state";
                    case "movieAttr" -> "history.property.movie-attr";
                    case "movieEditorState" -> "history.property.movie-editor-state";
                    case "physicsPreset" -> "history.property.physics-preset";
                    case "physicsSettings" -> "history.property.physics-settings";
                    case "physicsSettingsSet" -> "history.property.physics-settings-set";
                    case "relocatorIndex" -> "history.property.relocator-index";
                    case "sceneBlendingSettings" -> "history.property.scene-blending-settings";
                    case "sceneBounds" -> "history.property.scene-bounds";
                    case "state" -> "history.property.state";
                    case "tabIndex" -> "history.property.tab-index";
                    case "tableCell" -> "history.property.table-cell";
                    case "tableEdits" -> "history.property.table-edits";
                    case "textLayer" -> "history.property.text-layer";
                    case "textureIndex" -> "history.property.texture-index";
                    case "textureOrder" -> "history.property.texture-order";
                    case "trackBounds" -> "history.property.track-bounds";
                    case "trackDuration" -> "history.property.track-duration";
                    case "trackIndex" -> "history.property.track-index";
                    case "trackMarker" -> "history.property.track-marker";
                    case "trackName" -> "history.property.track-name";
                    case "trackOrder" -> "history.property.track-order";
                    case "trackStart" -> "history.property.track-start";
                    case "absoluteRangeEnd" -> "history.property.absolute-range-end";
                    case "absoluteRangeStart" -> "history.property.absolute-range-start";
                    case "alphaComposition" -> "history.property.alpha-composition";
                    case "closed" -> "history.property.closed";
                    case "colorComposition" -> "history.property.color-composition";
                    case "currentFramePos" -> "history.property.current-frame-pos";
                    case "defaultParameterCurveType" -> "history.property.default-parameter-curve-type";
                    case "defaultPartCurveType" -> "history.property.default-part-curve-type";
                    case "divNum" -> "history.property.div-num";
                    case "dragOn" -> "history.property.drag-on";
                    case "drawingCurveType" -> "history.property.drawing-curve-type";
                    case "duration" -> "history.property.duration";
                    case "editable" -> "history.property.editable";
                    case "exportMotionFile" -> "history.property.export-motion-file";
                    case "fixAspect" -> "history.property.fix-aspect";
                    case "formAnimation" -> "history.property.form-animation";
                    case "guide" -> "history.property.guide";
                    case "internalOffset" -> "history.property.internal-offset";
                    case "lineAlgorithm" -> "history.property.line-algorithm";
                    case "lineAlignment" -> "history.property.line-alignment";
                    case "lockMarker" -> "history.property.lock-marker";
                    case "lockOnionSkinMarker" -> "history.property.lock-onion-skin-marker";
                    case "mute" -> "history.property.mute";
                    case "previousFramePos" -> "history.property.previous-frame-pos";
                    case "referenceObjectGuid" -> "history.property.reference-object-guid";
                    case "selectEndFrame" -> "history.property.select-end-frame";
                    case "selectEndRow" -> "history.property.select-end-row";
                    case "selectStartFrame" -> "history.property.select-start-frame";
                    case "selectStartRow" -> "history.property.select-start-row";
                    case "selectedTrack" -> "history.property.selected-track";
                    case "start" -> "history.property.start";
                    case "tag" -> "history.property.tag";
                    case "targetVersion" -> "history.property.target-version";
                    case "useOffscreen" -> "history.property.use-offscreen";
                    case "widthCoefficient" -> "history.property.width-coefficient";
                    case PROPERTY_SELECTION -> "history.property.selection";
                    default -> null;
                };
        return key == null ? Optional.empty() : Optional.of(localization.text(key));
    }

    Optional<String> target(final HistoryTarget target) {
        final String key =
                switch (target.type()) {
                    case "ART_MESH" -> "history.target.art-mesh";
                    case "ART_PATH" -> "history.target.art-path";
                    case "PARAMETER" -> "history.target.parameter";
                    case "PART" -> "history.target.part";
                    case "WARP_DEFORMER" -> "history.target.warp-deformer";
                    case "ROTATION_DEFORMER" -> "history.target.rotation-deformer";
                    case "GLUE" -> "history.target.glue";
                    case "DOCUMENT" -> "history.target.document";
                    case "DRAWABLE" -> "history.target.drawable";
                    case "DEFORMER" -> "history.target.deformer";
                    case "MORPH_TARGET" -> "history.target.morph-target";
                    case "FORM_ANIMATION" -> "history.target.form-animation";
                    case "TEXTURE_ATLAS" -> "history.target.texture-atlas";
                    case "AUTO_FACE_DEFORMER" -> "history.target.auto-face-deformer";
                    case "AUTO_YURE" -> "history.target.auto-yure";
                    case "PARAMETER_GROUP" -> "history.target.parameter-group";
                    case "PHYSICS_SETTINGS" -> "history.target.physics-settings";
                    case "PHYSICS_PRESET" -> "history.target.physics-preset";
                    case "PHYSICS_SETTINGS_SET" -> "history.target.physics-settings-set";
                    case "ATLAS_ITEM" -> "history.target.atlas-item";
                    case "ATLAS_LAYER" -> "history.target.atlas-layer";
                    case "ATLAS_CANVAS" -> "history.target.atlas-canvas";
                    case "ATLAS_TAB" -> "history.target.atlas-tab";
                    case "MOVIE_TRACK" -> "history.target.movie-track";
                    case "MOVIE_ATTR" -> "history.target.movie-attr";
                    case "MOVIE_SCENE" -> "history.target.movie-scene";
                    case "MOVIE_EFFECT" -> "history.target.movie-effect";
                    case "SCENE_BLENDING_SETTINGS" -> "history.target.scene-blending-settings";
                    case "TEMPLATE_TRANSFORM" -> "history.target.template-transform";
                    case "DESIGN_LAYER" -> "history.target.design-layer";
                    case "MORPH_TEXTURE" -> "history.target.morph-texture";
                    case "MORPH_RELOCATOR" -> "history.target.morph-relocator";
                    case "MORPH_TAB" -> "history.target.morph-tab";
                    case "ANIME_ATTR" -> "history.target.anime-attr";
                    case "ANIME_SCENE" -> "history.target.anime-scene";
                    case "SWING_TABLE_CELL" -> "history.target.swing-table-cell";
                    case "SWING_TABLE" -> "history.target.swing-table";
                    case "SWING_STATE" -> "history.target.swing-state";
                    case "LEGACY_UI_EDIT" -> "history.target.legacy-ui-edit";
                    case "SWING.PHYSICS" -> "history.target.swing-physics";
                    case "SWING.TEMPLATE" -> "history.target.swing-template";
                    case "SWING.SCENE_BLENDING" -> "history.target.swing-scene-blending";
                    case "SWING.ATLAS_EDITOR" -> "history.target.swing-atlas-editor";
                    case "SWING.MOVIE_TRACK" -> "history.target.swing-movie-track";
                    case "SWING.MOVIE_EDITOR" -> "history.target.swing-movie-editor";
                    case "SWING.MORPH_EDITOR" -> "history.target.swing-morph-editor";
                    case "SWING.DESIGN_LAYER" -> "history.target.swing-design-layer";
                    case "SWING.ANIME" -> "history.target.swing-anime";
                    case "SWING.SWING_UI" -> "history.target.swing-ui";
                    case "SWING.SWING_CORE" -> "history.target.swing-core";
                    case "SWING.LEGACY_UI" -> "history.target.swing-legacy-ui";
                    case "SWING.COMPOUND" -> "history.target.swing-compound";
                    case "SWING.BRIDGE" -> "history.target.swing-bridge";
                    case "ALIAS" -> "history.target.alias";
                    case "ART_PATH_BRUSH" -> "history.target.art-path-brush";
                    case "SCENE" -> "history.target.scene";
                    case "TRACK" -> "history.target.track";
                    case "SWING.UNKNOWN" -> "history.target.swing-unknown";
                    default -> null;
                };
        if (key == null) {
            return Optional.empty();
        }
        final String type = localization.text(key);
        return Optional.of(target.displayName()
                .or(target::id)
                .map(name -> localization.format("history.entry.target.named", type, name))
                .orElse(type));
    }

    /** Returns the URL-safe action identifier bound to a stable history entry ID. */
    public static String moveActionId(final String entryId) {
        return "history.entry.move." + encodedEntryId(entryId);
    }

    private static String encodedEntryId(final String entryId) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(Objects.requireNonNull(entryId, "entryId").getBytes(StandardCharsets.UTF_8));
    }
}
