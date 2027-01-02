package dev.turboism.shell.updates;

import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.PluginUpdateRow;
import dev.turboism.pluginmanagement.PluginCatalogClient;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.PluginReadmeRenderer;
import dev.turboism.shell.shared.ShellResultLocalizer;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JTable;

/** Manages asynchronous framework and plugin release-notes loading, caching, and HTML rendering. */
final class FrameworkUpdatesNotesPresenter {

    private record FrameworkNotesKey(String fromVersion, String toVersion, String language) {}

    private final PluginLocalization i18n;
    private final CoreUpdateService discovery;
    private final ExecutorService notesWorker;
    private final Function<PluginUpdateRow, String> notesLoader;
    private final FrameworkUpdatesWindow.FrameworkNotesLoader frameworkNotesLoader;
    private final JTable pluginTable;
    private final PluginSelectionTableModel pluginTableModel;
    private final JLabel notesTitle;
    private final JLabel notesComponentName;
    private final JEditorPane releaseNotes;
    private final BooleanSupplier closed;
    private final Supplier<String> selectedVersionSupplier;
    private final Runnable onNotesShown;
    private final Map<PluginUpdateRow, CompletableFuture<String>> notesCache = new HashMap<>();
    private final Map<FrameworkNotesKey, CompletableFuture<Optional<String>>> frameworkNotesCache = new HashMap<>();
    private long notesGeneration;
    private String displayedNotes;

    FrameworkUpdatesNotesPresenter(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final ExecutorService notesWorker,
            final Function<PluginUpdateRow, String> notesLoader,
            final FrameworkUpdatesWindow.FrameworkNotesLoader frameworkNotesLoader,
            final JTable pluginTable,
            final PluginSelectionTableModel pluginTableModel,
            final JLabel notesTitle,
            final JLabel notesComponentName,
            final JEditorPane releaseNotes,
            final BooleanSupplier closed,
            final Supplier<String> selectedVersionSupplier,
            final Runnable onNotesShown) {
        this.i18n = i18n;
        this.discovery = discovery;
        this.notesWorker = notesWorker;
        this.notesLoader = notesLoader;
        this.frameworkNotesLoader = frameworkNotesLoader;
        this.pluginTable = pluginTable;
        this.pluginTableModel = pluginTableModel;
        this.notesTitle = notesTitle;
        this.notesComponentName = notesComponentName;
        this.releaseNotes = releaseNotes;
        this.closed = closed;
        this.selectedVersionSupplier = selectedVersionSupplier;
        this.onNotesShown = onNotesShown;
    }

    void clearCaches() {
        notesCache.clear();
        frameworkNotesCache.clear();
    }

    boolean hasDisplayedNotes() {
        return displayedNotes != null;
    }

    void renderNotes() {
        if (closed.getAsBoolean()) return;
        final long generation = ++notesGeneration;
        final int index = pluginTable.getSelectedRow();
        notesTitle.setText(i18n.text("updates.install.notes"));
        if (index < 0 || index >= pluginTableModel.getRowCount()) {
            notesComponentName.setText("");
            showNotes(i18n.text("updates.install.notes.select"));
            return;
        }
        notesComponentName.setText(String.valueOf(pluginTableModel.getValueAt(index, 1)));
        if (pluginTableModel.isFramework(index)) {
            renderFrameworkNotes(generation);
            return;
        }
        final PluginUpdateRow row = pluginTableModel.pluginAt(index).withSelected(false);
        if (row.status() != CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE
                && row.plannedUpdate().isEmpty()) {
            showNotes(formatCompatibilityNotes(row));
            return;
        }
        final var future = notesCache.computeIfAbsent(
                row, key -> CompletableFuture.supplyAsync(() -> notesLoader.apply(key), notesWorker));
        if (!future.isDone()) showNotes(i18n.text("updates.install.notes.loading"));
        future.whenComplete((notes, failure) -> CoreDialogs.onEdt(() -> {
            if (closed.getAsBoolean() || generation != notesGeneration) return;
            showNotes(failure == null ? notes : i18n.text("updates.install.notes.failed"));
        }));
    }

    static String loadPlannedPluginNotes(
            final PluginCatalogClient client,
            final long catalogVersion,
            final PluginUpdateRow row,
            final Locale locale) {
        if (row.plannedUpdate().isEmpty()) {
            return "";
        }
        final var update = row.plannedUpdate().get();
        IOException catalogFailure = null;
        if (catalogVersion >= 1L) {
            try {
                final Optional<String> catalogChangelog = client.fetchCatalogChangelog(
                        catalogVersion, update.plugin().id(), update.release().version(), locale);
                if (catalogChangelog.isPresent() && !catalogChangelog.get().isBlank()) {
                    return catalogChangelog.get();
                }
            } catch (IOException failure) {
                catalogFailure = failure;
            }
        }
        if (update.plugin().isOfficial()) {
            try {
                final String fallback = client.fetchReleaseNotes(update, locale);
                if (!fallback.isBlank()) {
                    return fallback;
                }
            } catch (IOException fallbackFailure) {
                throw new CompletionException(fallbackFailure);
            }
        }
        if (catalogFailure != null) {
            throw new CompletionException(catalogFailure);
        }
        return "";
    }

    String statusText(final CoordinatedPluginUpdateService.CompatibilityStatus status) {
        return i18n.text("updates.plugins.status." + status.name().toLowerCase(Locale.ROOT));
    }

    private String formatCompatibilityNotes(final PluginUpdateRow row) {
        final String status = statusText(row.status());
        final String explanation = ShellResultLocalizer.formatCoordinatedUpdateNote(i18n, row);
        if (explanation == null || explanation.isBlank()) {
            return "### " + status;
        }
        return "### " + status + "\n\n" + explanation;
    }

    private void renderFrameworkNotes(final long generation) {
        final CoreUpdateService.Snapshot snap = discovery.snapshot();
        final Optional<String> latest = snap.availableVersion();
        final String selectedVersion = selectedVersionSupplier.get();
        final Optional<String> target = selectedVersion.isBlank() ? latest : Optional.of(selectedVersion);
        final String fallback = target.filter(value -> latest.map(value::equals).orElse(false))
                .map(value -> snap.notesFor(i18n.locale()))
                .orElse("");
        final String current = snap.localVersion();
        if (CoreUpdateService.CHANNEL_NIGHTLY.equals(discovery.updateChannel())
                || target.isEmpty()
                || current == null
                || current.isBlank()
                || current.equals(target.orElseThrow())) {
            showNotes(fallback);
            return;
        }
        final Locale locale = i18n.locale();
        final FrameworkNotesKey key = new FrameworkNotesKey(current, target.orElseThrow(), locale.getLanguage());
        final CompletableFuture<Optional<String>> future = frameworkNotesCache.computeIfAbsent(
                key,
                lookup -> CompletableFuture.supplyAsync(
                        () -> frameworkNotesLoader.load(lookup.fromVersion(), lookup.toVersion(), locale),
                        notesWorker));
        if (!future.isDone()) {
            showNotes(i18n.text("updates.install.notes.loading"));
        }
        final String unavailable = fallback == null || fallback.isBlank()
                ? i18n.text("updates.install.notes.failed")
                : "> " + i18n.text("updates.install.notes.fallback") + "\n\n---\n\n" + fallback;
        future.whenComplete((notes, failure) -> CoreDialogs.onEdt(() -> {
            if (closed.getAsBoolean() || generation != notesGeneration) return;
            final String resolved = (failure == null && notes != null)
                    ? notes.filter(text -> !text.isBlank()).orElse(unavailable)
                    : unavailable;
            showNotes(resolved);
        }));
    }

    private void showNotes(final String notes) {
        final String shown = notes == null || notes.isBlank() ? i18n.text("updates.install.notes.empty") : notes;
        final String themed = PluginReadmeRenderer.render(
                        shown, releaseNotes.getForeground(), releaseNotes.getBackground())
                .replace(
                        "</style>",
                        "body{margin:0;padding:0;}h1,h2,h3{margin:0 0 4px;}p{margin:0 0 4px;}"
                                + "ul,ol{margin-top:0;margin-bottom:4px;}li{margin:0;}</style>");
        if (themed.equals(displayedNotes)) return;
        displayedNotes = themed;
        releaseNotes.setText(themed);
        releaseNotes.setCaretPosition(0);
        onNotesShown.run();
    }
}
