package dev.turboism.plugin.externalpsdedit.service;

import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.closeRegistrationQuietly;
import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.closeTaskHandle;
import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.stopFileQuietly;
import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdTargetResolver.currentRawImage;
import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdTargetResolver.targetSeed;
import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdTargetResolver.uniqueRawForModelImages;

import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.ResolvedTarget;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.Session;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.SessionKey;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.State;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.TargetResolution;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.TargetSeed;
import dev.turboism.plugin.externalpsdedit.ui.ExternalPsdEditSettings;
import dev.turboism.plugin.externalpsdedit.ui.ExternalPsdEditUiFeedback;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.TextureSourceQuery;
import dev.turboism.sdk.cubism.model.TextureSourcesSnapshot;
import dev.turboism.sdk.cubism.psd.PsdEditFile;
import dev.turboism.sdk.cubism.psd.PsdExportResult;
import dev.turboism.sdk.cubism.psd.PsdFileOperationResult;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.JDialog;

/**
 * Owns external PSD edit sessions for one plugin instance. One session exists per stable
 * document/model/generation/model-image anchor; its current raw image is re-resolved from the
 * live relation graph before every replacement. A session owns the runtime-issued
 * {@link PsdEditFile}, subscribes to stable saves before the file is opened in the default
 * application, and converts each save revision into a Cubism native explicit-target replacement.
 *
 * <p>Sessions are bound to the document/model binding captured when their context menu was
 * built ({@link ContextMenuSelection#documentId()}). Any generation, document, or model change
 * detected at action time or on a save event invalidates the session instead of writing into a
 * different binding.</p>
 */
public final class ExternalPsdEditSessionManager {

    private final PluginContext context;
    private final ExternalPsdEditUiFeedback ui;
    private final Map<SessionKey, Session> sessions = new LinkedHashMap<>();
    private final AtomicLong taskSequence = new AtomicLong();
    private final AtomicInteger pendingExportOperations = new AtomicInteger();
    private final ExternalPsdRelationRefresher relationRefresher;
    private final ExternalPsdReplacementCoordinator replacementCoordinator;
    private volatile boolean stopped;

    /**
     * Creates a session manager coordinating external PSD exports and live reloads.
     *
     * @param context plugin context
     * @param localization plugin localization bundle
     */
    public ExternalPsdEditSessionManager(final PluginContext context, final PluginLocalization localization) {
        this.context = Objects.requireNonNull(context, "context");
        this.ui = new ExternalPsdEditUiFeedback(context, Objects.requireNonNull(localization, "localization"));
        this.relationRefresher = new ExternalPsdRelationRefresher(
                context, ui, sessions, taskSequence, () -> stopped, this::sourceQuery, this::invalidateIfAtTransition);
        this.replacementCoordinator =
                new ExternalPsdReplacementCoordinator(context, ui, taskSequence, this::resolveTarget, this::invalidate);
    }

    /**
     * Entry point for the ArtMesh context-menu action.
     *
     * @param actionContext context-menu invocation context
     */
    public void openFromContextMenu(final ActionRegistry.ActionContext actionContext) {
        Objects.requireNonNull(actionContext, "actionContext");
        ContextMenuSelection selection;
        try {
            selection = actionContext.contextMenuSelection().orElse(null);
        } catch (RuntimeException unavailable) {
            selection = null;
        }
        if (selection == null) {
            ui.notifyStatus(
                    "external-psd-edit.error.no-selection", "ERROR", ui.text("external-psd-edit.error.no-selection"));
            return;
        }
        final LinkedHashSet<ArtMeshId> artMeshes = new LinkedHashSet<>();
        final List<String> skipped = new ArrayList<>();
        for (final ContextMenuSelection.Item item : selection.items()) {
            if (item.kind() == ContextMenuRegistry.ObjectKind.ART_MESH
                    && !item.id().isBlank()) {
                artMeshes.add(new ArtMeshId(item.id()));
            } else {
                skipped.add(item.kind() + ":" + item.id());
            }
        }
        if (artMeshes.isEmpty()) {
            ui.notifyStatus(
                    "external-psd-edit.error.unsupported", "ERROR", ui.text("external-psd-edit.error.unsupported"));
            return;
        }

        ui.notifyStatus("external-psd-edit.status.preparing", "INFO", ui.text("external-psd-edit.status.preparing"));
        final CubismModel model;
        final TextureSourcesSnapshot relations;
        final ModelId modelId;
        String preparationStage = "active-model";
        try {
            model = context.cubism().model().active();
            preparationStage = "model-textures";
            final ModelTextures textures = model.textures();
            preparationStage = "texture-relations";
            relations = textures.sources(sourceQuery(artMeshes));
            preparationStage = "model-id";
            modelId = model.id();
        } catch (RuntimeException unavailable) {
            context.logger().error("External PSD model preparation failed; stage=" + preparationStage, unavailable);
            ui.notifyStatus(
                    "external-psd-edit.error.model-unavailable",
                    "ERROR",
                    ui.text("external-psd-edit.error.model-unavailable"));
            return;
        }
        if (!relations.isAvailable()) {
            ui.notifyStatus(
                    "external-psd-edit.error.relations-unavailable",
                    "ERROR",
                    ui.text("external-psd-edit.error.relations-unavailable"));
            return;
        }
        if (!selection.documentId().equals(relations.binding())) {
            ui.notifyStatus(
                    "external-psd-edit.error.document-changed",
                    "ERROR",
                    ui.text("external-psd-edit.error.document-changed"));
            return;
        }

        final Map<RawImageId, TargetSeed> targets = new LinkedHashMap<>();
        final Map<SessionKey, RawImageId> targetAnchors = new LinkedHashMap<>();
        final List<String> unresolved = new ArrayList<>(skipped);
        boolean targetCollision = false;
        for (final ArtMeshId artMesh : artMeshes) {
            final Optional<RawImageId> raw = currentRawImage(relations, artMesh);
            if (raw.isPresent()) {
                final Optional<TargetSeed> target = targetSeed(relations, modelId, raw.orElseThrow());
                if (target.isEmpty()) {
                    unresolved.add(artMesh.value());
                    continue;
                }
                final TargetSeed resolvedTarget = target.orElseThrow();
                targets.putIfAbsent(resolvedTarget.rawImageId(), resolvedTarget);
                final RawImageId priorRaw =
                        targetAnchors.putIfAbsent(resolvedTarget.key(), resolvedTarget.rawImageId());
                if (priorRaw != null && !priorRaw.equals(resolvedTarget.rawImageId())) {
                    targetCollision = true;
                }
            } else {
                unresolved.add(artMesh.value());
            }
        }
        if (!unresolved.isEmpty()) {
            ui.notifyStatus(
                    "external-psd-edit.warn.unresolved",
                    "WARNING",
                    ui.format("external-psd-edit.warn.unresolved", unresolved.size(), String.join(", ", unresolved)));
        }
        if (targets.isEmpty() || targetCollision) {
            ui.notifyStatus(
                    "external-psd-edit.error.unresolved", "ERROR", ui.text("external-psd-edit.error.unresolved"));
            return;
        }

        final String binding = relations.binding();
        final long generation = relations.generation();
        final List<Session> reopenSessions = new ArrayList<>();
        final List<Session> inFlightSessions = new ArrayList<>();
        final List<Session> staleSessions = new ArrayList<>();
        final List<TargetSeed> fresh = new ArrayList<>();
        final Map<RawImageId, Session> currentSessionsByRaw = new LinkedHashMap<>();
        boolean currentSessionCollision = false;
        synchronized (sessions) {
            if (stopped) {
                return;
            }
            for (final Session existing : sessions.values()) {
                if (!existing.matchesContext(binding, modelId, generation)) {
                    staleSessions.add(existing);
                    continue;
                }
                if (!existing.isLive()) {
                    continue;
                }
                final Optional<RawImageId> current = uniqueRawForModelImages(relations, existing.key.modelImageIds());
                if (current.isEmpty()) {
                    staleSessions.add(existing);
                    continue;
                }
                if (currentSessionsByRaw.putIfAbsent(current.orElseThrow(), existing) != null) {
                    currentSessionCollision = true;
                }
            }
            for (final TargetSeed target : targets.values()) {
                final Session existing = currentSessionsByRaw.get(target.rawImageId());
                if (existing == null || !existing.isLive()) {
                    fresh.add(target);
                } else if (existing.isReopenable()) {
                    reopenSessions.add(existing);
                } else {
                    inFlightSessions.add(existing);
                }
            }
        }
        for (final Session stale : staleSessions) {
            invalidate(stale, "document or model binding changed");
        }
        if (currentSessionCollision) {
            ui.notifyStatus(
                    "external-psd-edit.error.unresolved", "ERROR", ui.text("external-psd-edit.error.unresolved"));
            return;
        }
        if (reopenSessions.isEmpty() && fresh.isEmpty()) {
            ui.notifyStatus(
                    "external-psd-edit.status.already-open", "INFO", ui.text("external-psd-edit.status.already-open"));
            return;
        }
        final int openCount = reopenSessions.size() + fresh.size();
        if (openCount > 1 && !ui.confirmMultiple(openCount)) {
            return;
        }
        for (final Session inFlight : inFlightSessions) {
            ui.notifyStatus(
                    "external-psd-edit.status.already-open", "INFO", ui.text("external-psd-edit.status.already-open"));
        }
        for (final Session existing : reopenSessions) {
            ui.notifyStatus(
                    "external-psd-edit.status.already-open", "INFO", ui.text("external-psd-edit.status.already-open"));
            reopenSession(existing);
        }
        openFreshWithProgress(model.textures(), fresh);
    }

    /**
     * Creates the progress dialog on the EDT so Swing hierarchy construction stays thread-safe.
     *
     * @param count number of PSD targets being exported
     * @return newly created progress dialog, or {@code null} if creation failed
     */
    public JDialog createExportProgressDialog(final int count) {
        return ui.createExportProgressDialog(count);
    }

    /** Allows new sessions after a disable/stop cycle; called from plugin enable. */
    public void reopen() {
        synchronized (sessions) {
            stopped = false;
        }
    }

    /** Validates every live session binding after a model-open lifecycle event. */
    public void onModelOpened() {
        validateActiveModelBinding("model opened");
    }

    /** Validates every live session binding after a model-close lifecycle event. */
    public void onModelClosed() {
        validateActiveModelBinding("model closed");
    }

    /** Triggers one coalesced, single-shot relation refresh when live refresh-candidate sessions exist. */
    public void requestRelationRefresh() {
        relationRefresher.requestRelationRefresh();
    }

    /**
     * Stops every session: unsubscribes saves and stops each file without deleting it.
     *
     * @param reason human-readable stop reason for diagnostics
     */
    public void stopAll(final String reason) {
        final List<Session> snapshot;
        final TaskHandle refreshToClose;
        synchronized (sessions) {
            stopped = true;
            refreshToClose = relationRefresher.resetForStopLocked();
            snapshot = new ArrayList<>(sessions.values());
            sessions.clear();
        }
        closeTaskHandle(refreshToClose);
        for (final Session session : snapshot) {
            session.stop();
        }
        if (!snapshot.isEmpty()) {
            context.logger().info("ExternalPsdEditPlugin stopped " + snapshot.size() + " session(s): " + reason);
        }
    }

    /**
     * Returns the number of currently live (non-stopped) sessions.
     *
     * @return count of live sessions
     */
    public int liveSessionCount() {
        synchronized (sessions) {
            return (int) sessions.values().stream().filter(Session::isLive).count();
        }
    }

    private void openFreshWithProgress(final ModelTextures textures, final List<TargetSeed> fresh) {
        if (fresh.isEmpty()) {
            return;
        }
        ui.beginExportProgress(fresh.size());
        for (final TargetSeed target : fresh) {
            try {
                beginSession(textures, target);
            } catch (RuntimeException exportRefused) {
                context.logger()
                        .error(
                                "External PSD export request rejected for raw image "
                                        + target.rawImageId().value(),
                                exportRefused);
                final String message = ui.format(
                        "external-psd-edit.error.export-failed",
                        target.rawImageId().value());
                ui.notifyStatus("external-psd-edit.error.session-failed", "ERROR", message);
                ui.showErrorDialog("external-psd-edit.error.session-failed", message);
            }
        }
        if (pendingExportOperations.get() <= 0) {
            ui.dismissExportProgress();
        }
    }

    private void onExportSettled() {
        if (pendingExportOperations.decrementAndGet() > 0) {
            return;
        }
        ui.dismissExportProgress();
    }

    private void validateActiveModelBinding(final String reason) {
        final List<Session> snapshot;
        synchronized (sessions) {
            snapshot = new ArrayList<>(sessions.values());
        }
        if (snapshot.isEmpty()) {
            return;
        }
        String currentBinding = null;
        ModelId currentModel = null;
        long currentGeneration = -1L;
        try {
            final CubismModel model = context.cubism().model().active();
            final TextureSourcesSnapshot relations =
                    model.textures().sources(new TextureSourceQuery(Set.of(), Set.of()));
            if (relations.isAvailable()) {
                currentBinding = relations.binding();
                currentModel = model.id();
                currentGeneration = relations.generation();
            }
        } catch (RuntimeException unavailable) {
            // No live binding to compare against: every session is suspect.
        }
        for (final Session session : snapshot) {
            if (currentBinding == null
                    || currentModel == null
                    || !session.matchesContext(currentBinding, currentModel, currentGeneration)) {
                invalidate(session, reason);
            }
        }
    }

    private void beginSession(final ModelTextures textures, final TargetSeed target) {
        final Session session = new Session(target);
        synchronized (sessions) {
            if (stopped) {
                return;
            }
            sessions.put(target.key(), session);
        }
        ui.notifyStatus(
                "external-psd-edit.status.exporting",
                "INFO",
                ui.format(
                        "external-psd-edit.status.exporting",
                        target.rawImageId().value()));
        try {
            final CompletionStage<PsdExportResult> export = textures.exportRawImagePsd(target.rawImageId());
            if (export == null) {
                throw new IllegalStateException("export returned no completion");
            }
            pendingExportOperations.incrementAndGet();
            export.whenComplete((result, failure) -> {
                onExportSettled();
                onExportComplete(session, result, failure);
            });
        } catch (RuntimeException exportFailure) {
            context.logger()
                    .error(
                            "External PSD export threw synchronously for raw image "
                                    + target.rawImageId().value(),
                            exportFailure);
            failSession(
                    session,
                    ui.format(
                            "external-psd-edit.error.export-failed",
                            target.rawImageId().value()));
        }
    }

    private CompletionStage<PsdFileOperationResult> openFile(final PsdEditFile file) {
        final String application = new ExternalPsdEditSettings(context).applicationPath();
        return application.isBlank() ? file.openInDefaultApplication() : file.openInApplication(application);
    }

    private void reopenSession(final Session session) {
        final PsdEditFile file;
        synchronized (sessions) {
            if (stopped || sessions.get(session.key) != session) {
                return;
            }
            file = session.reopenableFile();
        }
        if (file == null) {
            return;
        }
        try {
            openFile(file).whenComplete((result, failure) -> onReopenComplete(session, result, failure));
        } catch (RuntimeException failure) {
            onReopenComplete(session, null, failure);
        }
    }

    private void onReopenComplete(final Session session, final PsdFileOperationResult result, final Throwable failure) {
        synchronized (sessions) {
            if (stopped || sessions.get(session.key) != session) {
                return;
            }
        }
        if (failure != null || result == null || result.status() != PsdFileOperationResult.Status.OPENED) {
            logOperationFailure("reopen", session.rawImageId().value(), result, failure);
            final String message = ui.format(
                    "external-psd-edit.error.open-failed", session.rawImageId().value());
            ui.notifyStatus("external-psd-edit.error.open-failed", "ERROR", message);
            ui.showErrorDialog("external-psd-edit.error.open-failed", message);
        }
    }

    private void onExportComplete(final Session session, final PsdExportResult result, final Throwable failure) {
        if (failure != null) {
            context.logger()
                    .error(
                            "External PSD export failed with exception for raw image "
                                    + session.rawImageId().value(),
                            failure);
            failSession(
                    session,
                    ui.format(
                            "external-psd-edit.error.export-failed",
                            session.rawImageId().value()));
            return;
        }
        if (result == null || result.status() != PsdExportResult.Status.EXPORTED) {
            context.logger()
                    .error("External PSD export did not succeed for raw image "
                            + session.rawImageId().value()
                            + ": status="
                            + (result == null ? "null" : result.status())
                            + " diagnostic="
                            + (result == null ? "none" : result.diagnostic()));
            failSession(
                    session,
                    ui.format(
                            "external-psd-edit.error.export-failed",
                            session.rawImageId().value() + (result == null ? "" : " (" + result.status() + ")")));
            return;
        }
        final PsdEditFile exportedFile = result.file().orElse(null);
        if (exportedFile == null) {
            context.logger()
                    .error("External PSD export returned no file handle for raw image "
                            + session.rawImageId().value());
            failSession(
                    session,
                    ui.format(
                            "external-psd-edit.error.export-handle-unavailable",
                            session.rawImageId().value()));
            return;
        }
        final boolean retainedForSubscription;
        synchronized (session) {
            if (!session.isLive()) {
                retainedForSubscription = false;
            } else {
                session.file = exportedFile;
                retainedForSubscription = true;
            }
        }
        if (!retainedForSubscription) {
            stopFileQuietly(exportedFile);
            return;
        }

        final Registration registration;
        try {
            registration = exportedFile.observeSaves(revision -> replacementCoordinator.onSave(session, revision));
            if (registration == null) {
                throw new IllegalStateException("save observation returned no registration");
            }
        } catch (RuntimeException subscribeFailure) {
            context.logger()
                    .error(
                            "External PSD save observation failed for raw image "
                                    + session.rawImageId().value(),
                            subscribeFailure);
            failSession(
                    session,
                    ui.format(
                            "external-psd-edit.error.subscribe-failed",
                            session.rawImageId().value()));
            return;
        }

        final boolean retainedForOpen;
        synchronized (session) {
            retainedForOpen = session.isLive() && session.file == exportedFile && session.state == State.EXPORTING;
            if (retainedForOpen) {
                session.saveRegistration = registration;
                session.state = State.OPENING;
            }
        }
        if (!retainedForOpen) {
            closeRegistrationQuietly(registration);
            stopFileQuietly(exportedFile);
            return;
        }

        try {
            final CompletionStage<PsdFileOperationResult> open = openFile(exportedFile);
            if (open == null) {
                throw new IllegalStateException("open returned no completion");
            }
            open.whenComplete((openResult, openFailure) -> onOpenComplete(session, openResult, openFailure));
        } catch (RuntimeException openFailure) {
            context.logger()
                    .error(
                            "External PSD open threw synchronously for raw image "
                                    + session.rawImageId().value(),
                            openFailure);
            failSession(
                    session,
                    ui.format(
                            "external-psd-edit.error.open-failed",
                            session.rawImageId().value()));
        }
    }

    private void onOpenComplete(final Session session, final PsdFileOperationResult result, final Throwable failure) {
        synchronized (session) {
            if (!session.isLive()) {
                return;
            }
        }
        if (failure != null || result == null || result.status() != PsdFileOperationResult.Status.OPENED) {
            logOperationFailure("open", session.rawImageId().value(), result, failure);
            failSession(
                    session,
                    ui.format(
                            "external-psd-edit.error.open-failed",
                            session.rawImageId().value()));
            return;
        }
        final boolean transitionedToActive;
        synchronized (session) {
            transitionedToActive = session.state == State.OPENING;
            if (transitionedToActive) {
                session.state = State.ACTIVE;
            }
        }
        if (!transitionedToActive) {
            return;
        }
        ui.notifyStatus(
                "external-psd-edit.status.editing",
                "INFO",
                ui.format(
                        "external-psd-edit.status.editing", session.rawImageId().value()));
    }

    private void invalidate(final Session session, final String reason) {
        final boolean removed;
        synchronized (sessions) {
            removed = sessions.remove(session.key, session);
        }
        session.stop();
        if (removed) {
            context.logger()
                    .info("ExternalPsdEditPlugin session invalidated for "
                            + session.rawImageId().value() + ": " + reason);
            ui.notifyStatus(
                    "external-psd-edit.warn.session-invalidated",
                    "WARNING",
                    ui.format(
                            "external-psd-edit.warn.session-invalidated",
                            session.rawImageId().value()));
        }
        relationRefresher.stopRefreshIfNoLiveSessions();
    }

    private void invalidateIfAtTransition(final Session session, final long expectedVersion, final String reason) {
        synchronized (session) {
            if (!session.isLive() || session.transitionVersion != expectedVersion || session.inFlightRevision != null) {
                return;
            }
            session.transitionVersion++;
        }
        invalidate(session, reason);
    }

    private void failSession(final Session session, final String message) {
        synchronized (sessions) {
            sessions.remove(session.key, session);
        }
        session.stop();
        ui.notifyStatus("external-psd-edit.error.session-failed", "ERROR", message);
        ui.showErrorDialog("external-psd-edit.error.session-failed", message);
        relationRefresher.stopRefreshIfNoLiveSessions();
    }

    private void logOperationFailure(
            final String phase, final String rawImageId, final PsdFileOperationResult result, final Throwable failure) {
        if (failure != null) {
            context.logger()
                    .error("External PSD " + phase + " failed with exception for raw image " + rawImageId, failure);
            return;
        }
        context.logger()
                .error("External PSD " + phase + " did not succeed for raw image "
                        + rawImageId
                        + ": status="
                        + (result == null ? "null" : result.status())
                        + " diagnostic="
                        + (result == null ? "none" : result.diagnostic()));
    }

    private TextureSourceQuery sourceQuery(final Set<ArtMeshId> selected) {
        final Set<ModelImageId> anchors = new LinkedHashSet<>();
        synchronized (sessions) {
            for (final Session session : sessions.values()) {
                if (session.isLive()) {
                    anchors.addAll(session.key.modelImageIds());
                }
            }
        }
        return new TextureSourceQuery(selected, anchors);
    }

    private TargetResolution resolveTarget(final Session session) {
        try {
            final CubismModel model = context.cubism().model().active();
            final TextureSourcesSnapshot relations = model.textures().sources(sourceQuery(Set.of()));
            if (!relations.isAvailable()) {
                return TargetResolution.unavailable("relations unavailable");
            }
            if (!session.matchesContext(relations.binding(), model.id(), relations.generation())) {
                return TargetResolution.unavailable("document, model, or generation changed");
            }
            final Optional<RawImageId> raw = uniqueRawForModelImages(relations, session.key.modelImageIds());
            if (raw.isEmpty()) {
                return TargetResolution.unavailable("model-image relation is missing or ambiguous");
            }
            if (hasLiveSessionCollision(session, relations, raw.orElseThrow())) {
                return TargetResolution.unavailable("multiple live sessions resolve the same current raw image");
            }
            return TargetResolution.available(new ResolvedTarget(model, relations, raw.orElseThrow()));
        } catch (RuntimeException unavailable) {
            return TargetResolution.unavailable("model unavailable");
        }
    }

    private boolean hasLiveSessionCollision(
            final Session session, final TextureSourcesSnapshot relations, final RawImageId raw) {
        synchronized (sessions) {
            for (final Session other : sessions.values()) {
                if (other == session
                        || !other.isLive()
                        || !other.matchesRelationContext(relations.binding(), relations.generation())) {
                    continue;
                }
                if (uniqueRawForModelImages(relations, other.key.modelImageIds())
                        .filter(raw::equals)
                        .isPresent()) {
                    return true;
                }
            }
        }
        return false;
    }
}
