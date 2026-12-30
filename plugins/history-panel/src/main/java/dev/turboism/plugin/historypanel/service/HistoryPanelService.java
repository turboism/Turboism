package dev.turboism.plugin.historypanel.service;

import dev.turboism.plugin.historypanel.service.HistoryEntryPresentationFormatter.RowPresentation;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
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

    private static final HistoryVocabulary VOCABULARY = HistoryVocabulary.standard();

    private final CubismHistory history;
    private final UiHostCapabilityService uiHost;
    private final PluginLogger logger;
    private final PluginLocalization localization;
    private final HistoryEntryPresentationFormatter presentationFormatter;
    private final Runnable onRefresh;

    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object presentationCacheLock = new Object();
    private Map<RowPresentationKey, HistoryEntryPresentationFormatter.RowPresentation> rowPresentationCache =
            new HashMap<>();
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
        this.presentationFormatter = new HistoryEntryPresentationFormatter(this.localization);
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
        for (final HistoryTarget target : HistoryEntryPresentationFormatter.collectUniqueTargets(entry.detail())) {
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
        final HistoryEntryPresentationFormatter.RowPresentation presentation;
        if (stableId.isPresent()) {
            final RowPresentationKey key = new RowPresentationKey(stableId.orElseThrow(), entry.detail(), false);
            HistoryEntryPresentationFormatter.RowPresentation cached;
            synchronized (presentationCacheLock) {
                cached = rowPresentationCache.get(key);
            }
            presentation = cached != null ? cached : presentationFormatter.format(entry.detail(), "");
        } else {
            presentation = presentationFormatter.format(entry.detail(), "");
        }
        return presentation.inlineLabel().map(UiInlineLabel::fallbackText).orElse(presentation.plainLabel());
    }

    private PanelView renderEntry(
            final int cursor,
            final HistoryEntry entry,
            final Map<RowPresentationKey, HistoryEntryPresentationFormatter.RowPresentation> previousCache,
            final Map<RowPresentationKey, HistoryEntryPresentationFormatter.RowPresentation> nextCache) {
        final HistoryEntryDetail semantic = entry.detail();
        final Optional<String> stableId = entry.entryId().map(id -> id.value());
        final String identity =
                stableId.map(HistoryPanelService::encodedEntryId).orElse("unavailable." + entry.index());
        final String unavailable =
                stableId.isEmpty() ? " · " + localization.text("history.entry.navigation.unavailable") : "";
        final boolean applied = entry.index() < cursor;
        final boolean grayed = !applied || stableId.isEmpty();
        final String actionId = stableId.isPresent() ? MOVE_ACTION_ID : "history.entry.unavailable." + entry.index();
        final HistoryEntryPresentationFormatter.RowPresentation presentation =
                cachedRowPresentation(stableId.orElse(null), semantic, unavailable, previousCache, nextCache);
        if (presentation.inlineLabel().isPresent()) {
            return PanelView.toggle(
                    TOGGLE_ID_PREFIX + identity, presentation.inlineLabel().orElseThrow(), applied, grayed, actionId);
        }
        return PanelView.toggle(TOGGLE_ID_PREFIX + identity, presentation.plainLabel(), applied, grayed, actionId);
    }

    private HistoryEntryPresentationFormatter.RowPresentation cachedRowPresentation(
            final String entryId,
            final HistoryEntryDetail semantic,
            final String unavailable,
            final Map<RowPresentationKey, HistoryEntryPresentationFormatter.RowPresentation> previousCache,
            final Map<RowPresentationKey, HistoryEntryPresentationFormatter.RowPresentation> nextCache) {
        if (entryId == null) {
            return presentationFormatter.format(semantic, unavailable);
        }
        final RowPresentationKey key = new RowPresentationKey(entryId, semantic, !unavailable.isEmpty());
        HistoryEntryPresentationFormatter.RowPresentation presentation = nextCache.get(key);
        if (presentation == null) {
            presentation = previousCache.get(key);
            if (presentation == null) {
                presentation = presentationFormatter.format(semantic, unavailable);
            }
            nextCache.put(key, presentation);
        }
        return presentation;
    }

    private record RowPresentationKey(String entryId, HistoryEntryDetail detail, boolean unavailable) {}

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

    /** Delimits a literal name span for the native history renderer. */
    static void appendObjectName(final List<UiInlineLabel.Run> runs, final String name) {
        runs.add(UiInlineLabel.textRun(""));
        appendBoundedTextRuns(runs, name);
        runs.add(UiInlineLabel.textRun(""));
    }

    String fallbackHeadline(final HistoryEntryDetail detail) {
        return presentationFormatter.fallbackHeadline(detail);
    }

    Optional<String> property(final String property) {
        return presentationFormatter.property(property);
    }

    Optional<String> target(final HistoryTarget target) {
        return presentationFormatter.target(target);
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
