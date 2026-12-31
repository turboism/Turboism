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
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    /** Panel id. */
    public static final String PANEL_ID = "history.panel";
    /** Toolbar id. */
    public static final String TOOLBAR_ID = "history.toolstrip";
    /** Toolbar button id. */
    public static final String TOOLBAR_BUTTON_ID = "history";
    /** Panel placement. */
    public static final String PANEL_PLACEMENT = "vertical-toolbar:" + TOOLBAR_ID + ":" + TOOLBAR_BUTTON_ID;
    /** Action identifier shared by all navigable history entry toggle controls. */
    public static final String MOVE_ACTION_ID = "history.panel.move";

    /** Prefix used to construct stable toggle control identifiers for history entries. */
    public static final String TOGGLE_ID_PREFIX = "history.entry.toggle.";

    private static final String PANEL_TITLE_KEY = "history.panel.title";
    private static final String PANEL_COUNT_KEY = "history.panel.count";
    /** Panel priority. */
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
    private static final HistoryVocabulary VOCABULARY = HistoryVocabulary.standard();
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
    private static final int MAX_VALUE_TOKEN_DEPTH = 4;

    private final PluginLocalization localization;
    private final HistoryRelationLabelFormatter relationLabelFormatter;
    private final Runnable onRefresh;

    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object presentationCacheLock = new Object();
    private Map<RowPresentationKey, RowPresentation> rowPresentationCache = new HashMap<>();
    private volatile Registration panel;
    private volatile String fingerprint = "";
    private volatile HistorySnapshot renderedSnapshot;
    private volatile List<HistorySnapshot> renderedSubEditorSnapshots = List.of();

    /**
     * Creates a new {@code HistoryPanelService} instance.
     *
     * @param history the history
     * @param uiHost the ui host
     * @param tasks the tasks
     * @param logger the logger
     * @param localization the localization
     */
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
     * @param history the history
     * @param uiHost the ui host
     * @param tasks the tasks
     * @param logger the logger
     * @param localization the localization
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

    /**
     * Provides the binding of the rows currently shown in the panel.
     *
     * @return the rendered snapshot
     */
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
            if (snapshot == renderedSnapshot && sameSnapshotReferences(subSnapshots, renderedSubEditorSnapshots)) {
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

    private static boolean sameSnapshotReferences(final List<HistorySnapshot> left, final List<HistorySnapshot> right) {
        if (sameReference(left, right)) {
            return true;
        }
        final int size = left.size();
        if (size != right.size()) {
            return false;
        }
        for (int index = 0; index < size; index++) {
            if (!sameReference(left.get(index), right.get(index))) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameReference(final Object left, final Object right) {
        return left == right;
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
                    .append(snapshot.documentBindingId())
                    .append(':')
                    .append(snapshot.managerBindingId())
                    .append(':')
                    .append(snapshot.position())
                    .append(':')
                    .append(snapshot.entries().size());
        }
        for (final HistorySnapshot sub : subSnapshots) {
            if (sub == null || sub.availability() != HistorySnapshot.Availability.AVAILABLE) {
                continue;
            }
            fp.append("|sub:")
                    .append(sub.generation())
                    .append(':')
                    .append(sub.revision())
                    .append(':')
                    .append(sub.documentBindingId())
                    .append(':')
                    .append(sub.managerBindingId())
                    .append(':')
                    .append(sub.position())
                    .append(':')
                    .append(sub.entries().size());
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
        final Map<RowPresentationKey, RowPresentation> previousCache;
        synchronized (presentationCacheLock) {
            previousCache = rowPresentationCache;
        }
        final Map<RowPresentationKey, RowPresentation> nextCache = new HashMap<>(Math.max(16, totalEntries * 2));
        final PanelView rows = renderRows(snapshot, subSnapshots, previousCache, nextCache);
        synchronized (presentationCacheLock) {
            rowPresentationCache = nextCache;
        }
        return PanelView.column(status, PanelView.separator(), PanelView.scroll(rows));
    }

    private PanelView renderRows(
            final HistorySnapshot snapshot,
            final List<HistorySnapshot> subSnapshots,
            final Map<RowPresentationKey, RowPresentation> previousCache,
            final Map<RowPresentationKey, RowPresentation> nextCache) {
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
                children.add(renderEntry(snapshot.position(), entry, previousCache, nextCache));
            }
        }
        for (final HistorySnapshot sub : activeSubs) {
            if (!children.isEmpty()) {
                children.add(PanelView.separator());
            }
            children.add(PanelView.text(subEditorHeader(sub)));
            for (final HistoryEntry entry : sub.entries()) {
                children.add(PanelView.separator());
                children.add(renderSubEditorEntry(sub.position(), entry, previousCache, nextCache));
            }
        }
        // The whole undo/redo list lives inside a scroll view; rows are
        // compact with no vertical padding between them.
        return PanelView.column(children.toArray(PanelView[]::new));
    }

    private String subEditorHeader(final HistorySnapshot sub) {
        HistoryVocabulary.SubEditorDomainEntry commonDomain = null;
        for (final HistoryEntry entry : sub.entries()) {
            final Optional<HistoryVocabulary.SubEditorDomainEntry> entryDomain = resolveSubEditorDomain(entry);
            if (entryDomain.isEmpty()) {
                return localization.format(
                        "history.panel.sub-editor.header", sub.entries().size());
            }
            if (commonDomain == null) {
                commonDomain = entryDomain.orElseThrow();
            } else if (!commonDomain.domain().equals(entryDomain.orElseThrow().domain())) {
                return localization.format(
                        "history.panel.sub-editor.header", sub.entries().size());
            }
        }
        if (commonDomain == null) {
            return localization.format(
                    "history.panel.sub-editor.header", sub.entries().size());
        }
        final String domainName = localization.text(commonDomain.i18nKey());
        return localization.format(
                "history.panel.sub-editor.domain-header",
                domainName,
                sub.entries().size());
    }

    private static Optional<HistoryVocabulary.SubEditorDomainEntry> resolveSubEditorDomain(final HistoryEntry entry) {
        final Optional<HistoryVocabulary.SubEditorDomainEntry> fromLabel = VOCABULARY.subEditorDomain(entry.label());
        if (fromLabel.isPresent()) {
            return fromLabel;
        }
        final Optional<HistoryVocabulary.SubEditorDomainEntry> fromSummary =
                VOCABULARY.subEditorDomain(entry.detail().summary());
        if (fromSummary.isPresent()) {
            return fromSummary;
        }
        HistoryVocabulary.SubEditorDomainEntry inferred = null;
        for (final HistoryTarget target : collectUniqueTargets(entry.detail())) {
            final Optional<HistoryVocabulary.SubEditorDomainEntry> candidate =
                    VOCABULARY.subEditorDomain(target.type());
            if (candidate.isEmpty()) {
                continue;
            }
            if (inferred == null) {
                inferred = candidate.orElseThrow();
            } else if (!inferred.domain().equals(candidate.orElseThrow().domain())) {
                return Optional.empty();
            }
        }
        return Optional.ofNullable(inferred);
    }

    private PanelView renderSubEditorEntry(
            final int cursor,
            final HistoryEntry entry,
            final Map<RowPresentationKey, RowPresentation> previousCache,
            final Map<RowPresentationKey, RowPresentation> nextCache) {
        final String entryId = entry.entryId().map(id -> id.value()).orElse(null);
        final RowPresentation presentation =
                cachedRowPresentation(entryId, entry.detail(), "", previousCache, nextCache);
        final boolean applied = entry.index() < cursor;
        if (presentation.inlineLabel().isPresent()) {
            return PanelView.text(presentation.inlineLabel().orElseThrow(), !applied);
        }
        return PanelView.text(presentation.plainLabel(), !applied);
    }

    /**
     * Returns the localized action label for a navigable history entry.
     *
     * @param entry the entry
     * @return the entry action label
     */
    public String entryActionLabel(final HistoryEntry entry) {
        Objects.requireNonNull(entry, "entry");
        final Optional<String> stableId = entry.entryId().map(id -> id.value());
        final RowPresentation presentation;
        if (stableId.isPresent()) {
            final RowPresentationKey key = new RowPresentationKey(stableId.orElseThrow(), entry.detail(), false);
            RowPresentation cached;
            synchronized (presentationCacheLock) {
                cached = rowPresentationCache.get(key);
            }
            presentation = cached != null ? cached : rowPresentation(entry.detail(), "");
        } else {
            presentation = rowPresentation(entry.detail(), "");
        }
        return presentation.inlineLabel().map(UiInlineLabel::fallbackText).orElse(presentation.plainLabel());
    }

    private PanelView renderEntry(
            final int cursor,
            final HistoryEntry entry,
            final Map<RowPresentationKey, RowPresentation> previousCache,
            final Map<RowPresentationKey, RowPresentation> nextCache) {
        final HistoryEntryDetail semantic = entry.detail();
        final Optional<String> stableId = entry.entryId().map(id -> id.value());
        final String identity =
                stableId.map(HistoryPanelService::encodedEntryId).orElse("unavailable." + entry.index());
        final String unavailable =
                stableId.isEmpty() ? " · " + localization.text("history.entry.navigation.unavailable") : "";
        final boolean applied = entry.index() < cursor;
        final boolean grayed = !applied || stableId.isEmpty();
        final String actionId = stableId.isPresent() ? MOVE_ACTION_ID : "history.entry.unavailable." + entry.index();
        final RowPresentation presentation =
                cachedRowPresentation(stableId.orElse(null), semantic, unavailable, previousCache, nextCache);
        if (presentation.inlineLabel().isPresent()) {
            return PanelView.toggle(
                    TOGGLE_ID_PREFIX + identity, presentation.inlineLabel().orElseThrow(), applied, grayed, actionId);
        }
        return PanelView.toggle(TOGGLE_ID_PREFIX + identity, presentation.plainLabel(), applied, grayed, actionId);
    }

    private RowPresentation cachedRowPresentation(
            final String entryId,
            final HistoryEntryDetail semantic,
            final String unavailable,
            final Map<RowPresentationKey, RowPresentation> previousCache,
            final Map<RowPresentationKey, RowPresentation> nextCache) {
        if (entryId == null) {
            return rowPresentation(semantic, unavailable);
        }
        final RowPresentationKey key = new RowPresentationKey(entryId, semantic, !unavailable.isEmpty());
        RowPresentation presentation = nextCache.get(key);
        if (presentation == null) {
            presentation = previousCache.get(key);
            if (presentation == null) {
                presentation = rowPresentation(semantic, unavailable);
            }
            nextCache.put(key, presentation);
        }
        return presentation;
    }

    private record RowPresentationKey(String entryId, HistoryEntryDetail detail, boolean unavailable) {}

    private RowPresentation rowPresentation(final HistoryEntryDetail semantic, final String unavailable) {
        final Optional<UiInlineLabel> richLabel = richInlineLabel(semantic, unavailable)
                .or(() -> promotedChildLabel(semantic, unavailable))
                .or(() -> groupedMultiTargetLabel(semantic, unavailable));
        if (richLabel.isPresent()) {
            return new RowPresentation(richLabel, richLabel.orElseThrow().fallbackText());
        }
        final List<HistoryTarget> targets = collectUniqueTargets(semantic);
        final boolean controlPoints = isKnownWarpControlEdit(semantic.origin())
                || collectGroupedChanges(semantic)
                        .filter(changes ->
                                changes.stream().allMatch(change -> isControlPointChange(change.change(), targets)))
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
                                || isIncompleteKeyformContext(change.context())))) {
            return Optional.empty();
        }
        final HistoryTarget target = detail.targets().get(0);
        final Optional<IconSpec> icon = iconFor(target.type());
        final Optional<String> displayName =
                target.displayName().map(this::localizeValue).filter(name -> !name.isBlank());
        final boolean vertexMove = isVertexMoveChange(change, detail.targets());
        final boolean controlPointMove = isControlPointChange(change, detail.targets());
        final Optional<String> action = vertexMove
                ? Optional.of(localization.text("history.entry.action.vertex-move"))
                : controlPointMove ? Optional.of(localization.text(CONTROL_POINT_EDIT_KEY)) : richAction(change);
        if (displayName.isEmpty()
                || action.isEmpty()
                || (icon.isEmpty() && target(target).isEmpty())) {
            return Optional.empty();
        }

        final Optional<UiInlineLabel> full =
                subjectActionLabel(icon, displayName.orElseThrow(), action.orElseThrow() + unavailable);
        if (full.isPresent()) {
            return full;
        }
        return conciseRichAction(change)
                .flatMap(concise -> subjectActionLabel(icon, displayName.orElseThrow(), concise + unavailable));
    }

    private Optional<UiInlineLabel> meshActionLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.targets().isEmpty()
                || detail.targets().stream().anyMatch(target -> !ART_MESH_TYPE.equals(target.type()))) {
            return Optional.empty();
        }
        final String actionKey;
        if (detail.changes().stream()
                .allMatch(change -> isSetProperty(change, PROPERTY_VERTEX_POSITIONS)
                        || isSetProperty(change, PROPERTY_KEYFORM_POSITIONS_BATCH))) {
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
        return singleProvenChild(detail).flatMap(proven -> richInlineLabel(proven, unavailable));
    }

    private static Optional<HistoryEntryDetail> singleProvenChild(final HistoryEntryDetail detail) {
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
        return Optional.ofNullable(proven);
    }

    /** Gives related edits one action so the timeline can retain their shared undo step. */
    private Optional<UiInlineLabel> groupedMultiTargetLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                || detail.group().isEmpty()) {
            return Optional.empty();
        }
        final List<HistoryTarget> targets = collectUniqueTargets(detail);
        if (targets.size() < 2
                || targets.stream()
                        .anyMatch(target -> iconFor(target.type()).isEmpty()
                                && VOCABULARY.target(target.type()).isEmpty())) {
            return Optional.empty();
        }
        final Optional<List<GroupedChange>> collected = collectGroupedChanges(detail);
        if (collected.isEmpty()) {
            return Optional.empty();
        }
        final List<GroupedChange> changes = collected.orElseThrow();
        final Optional<IconSpec> icon = commonIcon(detail.origin(), targets);
        if (changes.stream().allMatch(gc -> isControlPointChange(gc.change(), targets))) {
            return subjectActionLabel(
                    icon, deformerNames(targets), localization.text(CONTROL_POINT_EDIT_KEY) + unavailable);
        }
        final boolean anyRelation =
                changes.stream().anyMatch(gc -> gc.change().relation().isPresent());
        if (anyRelation) {
            if (!changes.stream().allMatch(gc -> gc.change().relation().isPresent())) {
                return Optional.empty();
            }
            return groupedRelationInlineLabel(changes, unavailable);
        }
        final String displayNames = targetNames(targets);
        final String subject = displayNames.isEmpty() ? targetNamesOrIds(targets) : displayNames;
        if (subject.isEmpty()) {
            return Optional.empty();
        }
        if (changes.stream().allMatch(gc -> isVertexMoveChange(gc.change(), targets))) {
            return subjectActionLabel(
                    icon, subject, localization.text("history.entry.action.vertex-move") + unavailable);
        }
        if (changes.stream()
                .allMatch(gc -> isSetProperty(gc.change(), PROPERTY_VERTEX_SELECTION)
                        || isSetProperty(gc.change(), PROPERTY_OBJECT_SELECTION))) {
            final String selectionKey =
                    changes.stream().anyMatch(gc -> isSetProperty(gc.change(), PROPERTY_VERTEX_SELECTION))
                            ? "history.entry.action.vertex-selection"
                            : "history.entry.action.selection";
            return subjectActionLabel(icon, subject, localization.text(selectionKey) + unavailable);
        }
        final HistoryChange first = changes.get(0).change();
        final boolean sameOperationAndProperty = changes.stream()
                .allMatch(gc -> gc.change().operation() == first.operation()
                        && gc.change().property().equals(first.property()));
        if (!sameOperationAndProperty) {
            return Optional.empty();
        }
        final boolean sameValuesAndContext = changes.stream()
                .allMatch(gc -> gc.change().before().equals(first.before())
                        && gc.change().after().equals(first.after())
                        && gc.change().context().equals(first.context()));
        if (sameValuesAndContext) {
            final Optional<String> action = richAction(first);
            if (action.isEmpty()) {
                return Optional.empty();
            }
            final Optional<UiInlineLabel> full = subjectActionLabel(icon, subject, action.orElseThrow() + unavailable);
            if (full.isPresent()) {
                return full;
            }
        }
        return conciseRichAction(first).flatMap(concise -> subjectActionLabel(icon, subject, concise + unavailable));
    }

    private record GroupedChange(HistoryEntryDetail owner, HistoryChange change) {}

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

    private static Optional<List<GroupedChange>> collectGroupedChanges(final HistoryEntryDetail detail) {
        final List<GroupedChange> accumulator = new ArrayList<>();
        if (!collectGroupedChangesInto(detail, accumulator, 0) || accumulator.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(accumulator);
    }

    private static boolean collectGroupedChangesInto(
            final HistoryEntryDetail detail, final List<GroupedChange> accumulator, final int depth) {
        if (depth > MAX_GROUP_TRAVERSAL_DEPTH) {
            return false;
        }
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY) {
            return true;
        }
        final Optional<HistoryGroup> group = detail.group();
        if (group.isPresent()) {
            final HistoryGroup historyGroup = group.orElseThrow();
            if (historyGroup.truncated()) {
                return false;
            }
            if (!historyGroup.children().isEmpty() && depth == MAX_GROUP_TRAVERSAL_DEPTH) {
                return false;
            }
            final int beforeSize = accumulator.size();
            for (final HistoryEntryDetail child : historyGroup.children()) {
                if (!collectGroupedChangesInto(child, accumulator, depth + 1)) {
                    return false;
                }
            }
            if (accumulator.size() == beforeSize) {
                for (final HistoryChange change : detail.changes()) {
                    accumulator.add(new GroupedChange(detail, change));
                }
            }
            return true;
        }
        for (final HistoryChange change : detail.changes()) {
            accumulator.add(new GroupedChange(detail, change));
        }
        return true;
    }

    private Optional<UiInlineLabel> groupedRelationInlineLabel(
            final List<GroupedChange> changes, final String unavailable) {
        final List<HistoryRelationLabelFormatter.RelationEntry> entries = new ArrayList<>(changes.size());
        for (final GroupedChange groupedChange : changes) {
            final HistoryChange change = groupedChange.change();
            final Optional<Integer> targetIndex = change.targetIndex();
            final List<HistoryTarget> ownerTargets = groupedChange.owner().targets();
            if (targetIndex.isEmpty() || targetIndex.orElseThrow() >= ownerTargets.size()) {
                return Optional.empty();
            }
            final Optional<HistoryRelationChange> relation = change.relation();
            if (relation.isEmpty()) {
                return Optional.empty();
            }
            entries.add(new HistoryRelationLabelFormatter.RelationEntry(
                    relation.orElseThrow(), ownerTargets.get(targetIndex.orElseThrow())));
        }
        return relationLabelFormatter
                .formatGroup(entries)
                .flatMap(label -> appendUnavailableSuffix(label, unavailable));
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
        return relationLabelFormatter
                .format(relation.orElseThrow(), detail.targets().get(targetIndex.orElseThrow()))
                .flatMap(label -> appendUnavailableSuffix(label, unavailable));
    }

    private static Optional<UiInlineLabel> appendUnavailableSuffix(
            final UiInlineLabel label, final String unavailable) {
        if (unavailable.isEmpty()) {
            return Optional.of(label);
        }
        if (label.fallbackText().length() > UiInlineLabel.MAX_TOTAL_TEXT_LENGTH - unavailable.length()) {
            return Optional.empty();
        }
        final List<UiInlineLabel.Run> runs = new ArrayList<>(label.runs());
        appendBoundedTextRuns(runs, unavailable);
        return runs.size() <= UiInlineLabel.MAX_RUNS ? Optional.of(UiInlineLabel.of(runs)) : Optional.empty();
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
                change.property().flatMap(this::property).map(property -> formatRichSetAction(property, change));
            case ADD ->
                change.property().isEmpty()
                                || change.property().flatMap(this::property).isPresent()
                        ? Optional.of(localization.text("history.entry.action.add"))
                        : Optional.empty();
            case REMOVE ->
                change.property().isEmpty()
                                || change.property().flatMap(this::property).isPresent()
                        ? Optional.of(localization.text("history.entry.action.remove"))
                        : Optional.empty();
            case MOVE -> Optional.of(localization.text("history.entry.action.move"));
            case UNKNOWN -> Optional.empty();
        };
    }

    private Optional<String> conciseRichAction(final HistoryChange change) {
        return switch (change.operation()) {
            case SET ->
                change.property()
                        .flatMap(this::property)
                        .map(property -> localization.format("history.entry.action.set", property));
            case ADD ->
                change.property().isEmpty()
                                || change.property().flatMap(this::property).isPresent()
                        ? Optional.of(localization.text("history.entry.action.add"))
                        : Optional.empty();
            case REMOVE ->
                change.property().isEmpty()
                                || change.property().flatMap(this::property).isPresent()
                        ? Optional.of(localization.text("history.entry.action.remove"))
                        : Optional.empty();
            case MOVE -> Optional.of(localization.text("history.entry.action.move"));
            case UNKNOWN -> Optional.empty();
        };
    }

    private String formatRichSetAction(final String property, final HistoryChange change) {
        final String base;
        if (change.before().isPresent() && change.after().isPresent()) {
            base = localization.format(
                    "history.entry.action.set-range",
                    property,
                    localizeValue(change.before().orElseThrow()),
                    localizeValue(change.after().orElseThrow()));
        } else if (change.after().isPresent()) {
            base = localization.format(
                    "history.entry.action.set-after",
                    property,
                    localizeValue(change.after().orElseThrow()));
        } else if (change.before().isPresent()) {
            base = localization.format(
                    "history.entry.action.set-before",
                    property,
                    localizeValue(change.before().orElseThrow()));
        } else {
            base = localization.format("history.entry.action.set", property);
        }
        return actionContext(change.context())
                .map(ctx -> localization.format("history.entry.action.with-context", base, ctx))
                .orElse(base);
    }

    private Optional<String> actionContext(final HistoryEditContext context) {
        return switch (context.kind()) {
            case OBJECT, DOCUMENT, UNKNOWN -> Optional.empty();
            case DEFAULT_FORM -> Optional.of(localization.text("history.entry.action.context.default-form"));
            case KEYFORM, MORPH_KEYFORM ->
                formattedKeyformCoordinates(context)
                        .map(joined -> localization.format("history.entry.action.context.keyform", joined));
        };
    }

    private Optional<String> formattedKeyformCoordinates(final HistoryEditContext context) {
        if (context.coordinates().isEmpty()) {
            return Optional.empty();
        }
        final List<String> coordinates = new ArrayList<>();
        for (final var coordinate : context.coordinates()) {
            final Optional<String> parameter =
                    coordinate.parameter().displayName().or(coordinate.parameter()::id);
            if (parameter.isEmpty()) {
                return Optional.empty();
            }
            coordinates.add(localization.format(
                    "history.entry.context.coordinate", parameter.orElseThrow(), coordinate.value()));
        }
        return Optional.of(String.join(", ", coordinates));
    }

    private String localizeValue(final String raw) {
        return localizeValue(raw, 0);
    }

    private String localizeValue(final String raw, final int depth) {
        if (raw == null || raw.isEmpty() || depth >= MAX_VALUE_TOKEN_DEPTH) {
            return raw == null ? "" : raw;
        }
        final Optional<HistoryVocabulary.ParsedValueToken> parsed = VOCABULARY.parseValueToken(raw);
        if (parsed.isEmpty()) {
            return raw;
        }
        final HistoryVocabulary.ParsedValueToken token = parsed.orElseThrow();
        final List<String> rawArgs = token.arguments();
        final String[] localizedArgs = new String[rawArgs.size()];
        for (int i = 0; i < rawArgs.size(); i++) {
            localizedArgs[i] = localizeValue(rawArgs.get(i), depth + 1);
        }
        if (token.entry().arity() == -1) {
            final String separator = localization.text(token.entry().i18nKey());
            return String.join(separator, localizedArgs);
        }
        if (localizedArgs.length == 0) {
            return localization.text(token.entry().i18nKey());
        }
        return localization.format(token.entry().i18nKey(), (Object[]) localizedArgs);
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
        // A group detail only carries root changes when the decoder hoisted a proven
        // single-subject or single-child edit; an unhoisted group with exactly one proven
        // child still formats that child's structured change instead of falling back to
        // a generic grouped-edit label when the target has no displayName.
        final HistoryEntryDetail effective =
                detail.changes().isEmpty() ? singleProvenChild(detail).orElse(detail) : detail;
        final boolean hoisted =
                effective.group().isEmpty() || effective.changes().size() == 1;
        final Optional<String> semanticChange;
        if (labelOnly || !hoisted) {
            semanticChange = Optional.empty();
        } else if (named) {
            final boolean singleChange = effective.changes().size() == 1;
            semanticChange = effective.changes().stream()
                    .map(change -> namedSemanticAction(effective, change, singleChange))
                    .flatMap(Optional::stream)
                    .findFirst();
        } else {
            semanticChange = effective.changes().stream()
                    .map(change -> change(effective, change))
                    .flatMap(Optional::stream)
                    .findFirst();
        }
        final StringBuilder result = new StringBuilder(semanticChange.orElseGet(() -> fallbackHeadline(detail)));
        if (detail.detailLevel() != HistoryAction.DetailLevel.PARTIAL) {
            result.append(LABEL_SEPARATOR)
                    .append(localization.text(
                            "history.entry.level." + detail.detailLevel().name().toLowerCase(Locale.ROOT)));
        }
        if (!named) {
            result.append(LABEL_SEPARATOR).append(localization.format("history.entry.affected", affected));
        }
        if (semanticChange.isPresent() && effective.changes().size() > 1) {
            result.append(" +").append(effective.changes().size() - 1);
        } else if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY) {
            result.append(LABEL_SEPARATOR).append(localization.text("history.entry.no-detail"));
        }
        return result.toString();
    }

    String fallbackHeadline(final HistoryEntryDetail detail) {
        final String code = detail.degradationCode().orElse("");
        final boolean grouped = detail.group().isPresent();
        final boolean truncated = detail.group().map(HistoryGroup::truncated).orElse(false);
        final Optional<HistoryVocabulary.DegradationEntry> entry = VOCABULARY.degradation(code);
        if (entry.isPresent()) {
            final HistoryVocabulary.DegradationEntry degradation = entry.orElseThrow();
            if (degradation.preferDomainTarget()) {
                final String domainName = detail.targets().stream()
                        .map(HistoryTarget::type)
                        .filter(type -> type.startsWith("SWING."))
                        .map(VOCABULARY::target)
                        .flatMap(Optional::stream)
                        .map(targetEntry -> localization.text(targetEntry.i18nKey()))
                        .findFirst()
                        .orElseGet(() -> localization.text("history.target.swing.unknown"));
                return localization.format(degradation.i18nKey(), domainName);
            }
            final HistoryVocabulary.GroupFallbackBehavior groupBehavior = degradation.groupBehavior();
            final String key =
                    switch (groupBehavior) {
                        case GROUP_OR_TRUNCATED ->
                            truncated ? "history.entry.fallback.group-truncated" : degradation.i18nKey();
                        case GROUP_IF_GROUPED ->
                            grouped
                                    ? (truncated
                                            ? "history.entry.fallback.group-truncated"
                                            : "history.entry.fallback.group")
                                    : degradation.i18nKey();
                        case NONE -> degradation.i18nKey();
                    };
            return localization.text(key);
        }
        final String key;
        if (grouped) {
            key = truncated ? "history.entry.fallback.group-truncated" : "history.entry.fallback.group";
        } else if (detail.detailLevel() == HistoryAction.DetailLevel.PARTIAL) {
            key = "history.entry.fallback.partial";
        } else if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY) {
            key = "history.entry.fallback.unmapped";
        } else {
            key = "history.entry.fallback.edit";
        }
        return localization.text(key);
    }

    private static boolean isDeformer(final HistoryTarget target) {
        return switch (target.type()) {
            case DEFORMER_TYPE, WARP_DEFORMER_TYPE, ROTATION_DEFORMER_TYPE -> true;
            default -> false;
        };
    }

    private String deformerNames(final List<HistoryTarget> targets) {
        return targetNames(
                targets.stream().filter(HistoryPanelService::isDeformer).toList());
    }

    private String targetNames(final List<HistoryTarget> targets) {
        return targets.stream()
                .map(HistoryTarget::displayName)
                .flatMap(Optional::stream)
                .map(this::localizeValue)
                .filter(name -> !name.isBlank())
                .collect(java.util.stream.Collectors.joining(TARGET_NAME_SEPARATOR));
    }

    private String targetNamesOrIds(final List<HistoryTarget> targets) {
        return targets.stream()
                .map(target -> target.displayName().or(target::id))
                .flatMap(Optional::stream)
                .filter(name -> !name.isBlank())
                .map(this::localizeValue)
                .collect(java.util.stream.Collectors.joining(TARGET_NAME_SEPARATOR));
    }

    private Optional<String> namedSemanticAction(
            final HistoryEntryDetail detail, final HistoryChange change, final boolean detailed) {
        final Optional<HistoryTarget> target = change.targetIndex()
                .filter(index -> index < detail.targets().size())
                .map(detail.targets()::get)
                .or(() -> detail.targets().isEmpty()
                        ? Optional.empty()
                        : Optional.of(detail.targets().get(0)));
        if (target.isEmpty() || VOCABULARY.target(target.orElseThrow().type()).isEmpty()) {
            return Optional.empty();
        }
        if (change.operation() != HistoryChange.Operation.MOVE
                && ((change.context().kind() == HistoryEditContext.Kind.UNKNOWN
                                && detail.group().isEmpty())
                        || isIncompleteKeyformContext(change.context()))) {
            return Optional.empty();
        }
        if (isVertexMoveChange(change, detail.targets())) {
            return Optional.of(localization.text("history.entry.action.vertex-move"));
        }
        if (isControlPointChange(change, detail.targets())) {
            return Optional.of(localization.text(CONTROL_POINT_EDIT_KEY));
        }
        return detailed ? richAction(change) : conciseRichAction(change);
    }

    private static boolean isIncompleteKeyformContext(final HistoryEditContext context) {
        return (context.kind() == HistoryEditContext.Kind.KEYFORM
                        || context.kind() == HistoryEditContext.Kind.MORPH_KEYFORM)
                && context.coordinates().isEmpty();
    }

    private static boolean isVertexMoveChange(final HistoryChange change, final List<HistoryTarget> targets) {
        return isSetProperty(change, PROPERTY_VERTEX_POSITIONS)
                || (isSetProperty(change, PROPERTY_KEYFORM_POSITIONS_BATCH)
                        && !targets.isEmpty()
                        && targets.stream().allMatch(target -> ART_MESH_TYPE.equals(target.type())));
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
                        localizeValue(change.before().orElseThrow()),
                        localizeValue(change.after().orElseThrow())));
            }
            if (change.after().isPresent()) {
                return Optional.of(localization.format(
                        "history.entry.change.set-after",
                        targetText.orElseThrow(),
                        contextText.orElseThrow(),
                        propertyText.orElseThrow(),
                        localizeValue(change.after().orElseThrow())));
            }
            if (change.before().isPresent()) {
                return Optional.of(localization.format(
                        "history.entry.change.set-before",
                        targetText.orElseThrow(),
                        contextText.orElseThrow(),
                        propertyText.orElseThrow(),
                        localizeValue(change.before().orElseThrow())));
            }
            return Optional.of(localization.format(
                    "history.entry.change.set-property",
                    targetText.orElseThrow(),
                    contextText.orElseThrow(),
                    propertyText.orElseThrow()));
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
                amount = " " + localizeValue(change.before().orElseThrow()) + "→"
                        + localizeValue(change.after().orElseThrow());
            } else {
                amount = change.after().map(value -> " " + localizeValue(value)).orElse("");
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
            case KEYFORM, MORPH_KEYFORM ->
                formattedKeyformCoordinates(context)
                        .map(joined -> localization.format("history.entry.context.keyform", joined));
            case UNKNOWN -> Optional.empty();
        };
    }

    Optional<String> property(final String property) {
        return VOCABULARY
                .property(property)
                .map(HistoryVocabulary.PropertyEntry::i18nKey)
                .map(localization::text);
    }

    Optional<String> target(final HistoryTarget target) {
        final Optional<HistoryVocabulary.TargetEntry> entry = VOCABULARY.target(target.type());
        if (entry.isEmpty()) {
            return Optional.empty();
        }
        final String type = localization.text(entry.orElseThrow().i18nKey());
        return Optional.of(target.displayName()
                .or(target::id)
                .map(this::localizeValue)
                .map(name -> localization.format("history.entry.target.named", type, name))
                .orElse(type));
    }

    /**
     * Returns the URL-safe action identifier bound to a stable history entry ID.
     *
     * @param entryId the entry id
     * @return the move action id
     */
    public static String moveActionId(final String entryId) {
        return "history.entry.move." + encodedEntryId(entryId);
    }

    /**
     * Returns the stable toggle control identifier for a history entry ID.
     *
     * @param entryId stable history entry identifier
     * @return toggle control identifier encoding {@code entryId}
     */
    public static String toggleControlId(final String entryId) {
        return TOGGLE_ID_PREFIX + encodedEntryId(entryId);
    }

    /**
     * Decodes the stable history entry ID from a toggle control's {@code sourceId}.
     *
     * @param sourceId toggle control source identifier
     * @return decoded stable history entry identifier, or empty if {@code sourceId} is not a valid entry toggle ID
     */
    public static Optional<String> decodeToggleEntryId(final String sourceId) {
        if (sourceId == null || !sourceId.startsWith(TOGGLE_ID_PREFIX)) {
            return Optional.empty();
        }
        final String encoded = sourceId.substring(TOGGLE_ID_PREFIX.length());
        if (encoded.isEmpty() || encoded.startsWith("unavailable.")) {
            return Optional.empty();
        }
        try {
            return Optional.of(new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static String encodedEntryId(final String entryId) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(Objects.requireNonNull(entryId, "entryId").getBytes(StandardCharsets.UTF_8));
    }
}
