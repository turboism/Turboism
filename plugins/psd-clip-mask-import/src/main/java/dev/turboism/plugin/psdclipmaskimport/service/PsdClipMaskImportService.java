package dev.turboism.plugin.psdclipmaskimport.service;

import dev.turboism.plugin.psd.PsdSources;
import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskImportProgress;
import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskPlan;
import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskPlanner;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CollapsibleSectionContribution;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * PSD clip-mask import workflow: plan from every relationship of the active
 * model, preview once, then commit all confirmed assignments through exactly
 * one {@link CubismModel#replaceArtMeshClipMasks} batch call. Confirming the
 * preview is the explicit overwrite policy; cancelling performs zero writes.
 *
 * <p>The plan bundle carries the active document/model identity. After
 * confirmation a current generation-bound model is obtained; the identity is
 * re-verified on that model, the plan is rebuilt by value from that same
 * model and compared with the previewed bundle, and only then is the batch
 * applied on that model. Any change aborts with zero writes. Expected-state
 * verification, host thread, all-or-nothing application, the single Undo
 * step, and refresh are the contract of the SDK batch operation; the plugin
 * never writes per-item or builds its own rollback.</p>
 */
public final class PsdClipMaskImportService implements AutoCloseable {

    /** Action id. */
    public static final String ACTION_ID = "psd-clip-mask-import.import";
    /** Preview dialog id. */
    public static final String PREVIEW_DIALOG_ID = "psd-clip-mask-import.preview";
    /** Turboism panel id. */
    public static final String TURBOISM_PANEL_ID = "turboism.panel.main";
    /** Section id. */
    public static final String SECTION_ID = "clipping-mask.section";
    /** Section order. */
    public static final int SECTION_ORDER = 110;

    private static final int MAX_NO_WRITE_SKIP_ROWS = 10;

    /**
     * Confirmed PSD source selection returned by the UI chooser.
     *
     * @param sources chosen PSD sources
     * @param plan previewed clip-mask plan
     * @param included source relationships selected by the user
     */
    public record SourceSelection(PsdSources sources, PsdClipMaskPlan plan, Set<PsdClipMaskPlan.SourceRef> included) {}

    /** UI callback that prompts the user to select PSD sources and confirm relationships. */
    @FunctionalInterface
    public interface SourceChooser {
        /**
         * Prompts the user to select PSD sources and relationships to import.
         *
         * @param context plugin context
         * @param model active Cubism model
         * @param planner clip-mask planner
         * @param progress progress surface for this run
         * @return confirmed selection, or {@code null} when canceled
         */
        SourceSelection choose(
                PluginContext context,
                CubismModel model,
                PsdClipMaskPlanner planner,
                PsdClipMaskImportProgress progress);
    }

    private final CubismModelAccess models;
    private final PluginContext context;
    private final UiHostCapabilityService uiHost;
    private final PsdClipMaskPlanner planner = new PsdClipMaskPlanner();
    private final SourceChooser sourceChooser;
    private final PsdClipMaskImportRunner runner;

    /**
     * Creates a new {@code PsdClipMaskImportService} instance.
     *
     * @param models the models
     * @param context the context
     * @param uiHost the ui host
     */
    public PsdClipMaskImportService(
            final CubismModelAccess models, final PluginContext context, final UiHostCapabilityService uiHost) {
        this(models, context, uiHost, PsdClipMaskImportProgress::noop, (ctx, model, pl, progress) -> null);
    }

    /**
     * Creates a new {@code PsdClipMaskImportService} instance with explicit UI callbacks.
     *
     * @param models the models
     * @param context the context
     * @param uiHost the ui host
     * @param progressFactory creates a progress indicator for each asynchronous run
     * @param sourceChooser prompts the user to choose PSD sources
     */
    public PsdClipMaskImportService(
            final CubismModelAccess models,
            final PluginContext context,
            final UiHostCapabilityService uiHost,
            final Supplier<PsdClipMaskImportProgress> progressFactory,
            final SourceChooser sourceChooser) {
        this.models = Objects.requireNonNull(models, "models");
        this.context = Objects.requireNonNull(context, "context");
        this.uiHost = Objects.requireNonNull(uiHost, "uiHost");
        this.sourceChooser = Objects.requireNonNull(sourceChooser, "sourceChooser");
        this.runner = new PsdClipMaskImportRunner(
                this::chooseAndImport,
                Objects.requireNonNull(progressFactory, "progressFactory"),
                failure -> context.logger().error("PSD Clip Mask Import background operation failed safely.", failure));
    }

    /**
     * Starts one import asynchronously, or focuses the active progress window on a repeated click.
     *
     * @return {@code true} if a new import run was started
     */
    public boolean requestImport() {
        return runner.requestImport();
    }

    @Override
    public void close() {
        runner.close();
    }

    /**
     * Contributes this plugin's collapsible section, holding the single import button, to the shared
     * core Turboism panel rather than owning a side panel of its own.
     *
     * @return the contribution's registration; closing it removes the section
     */
    public Registration registerSection() {
        // Reuse the core Turboism tab (turboism.panel.main) like the clip-mask
        // viewer plugin instead of owning a side panel.
        return uiHost.contributeCollapsibleSection(new CollapsibleSectionContribution(
                EmbeddedPanelId.of(TURBOISM_PANEL_ID),
                SECTION_ID,
                context.localization().text("psd.clip-mask-import.title"),
                SECTION_ORDER,
                true,
                PanelView.column(PanelView.button(
                        "import-clip-masks",
                        context.localization().text("psd.clip-mask-import.button.import"),
                        ACTION_ID))));
    }

    /**
     * Runs the whole import: plan from the active model, show the preview, and on confirmation commit
     * every assignment in one batch.
     *
     * <p>Reports the outcome as a value and posts a matching status notification unless plugin
     * shutdown cancels the asynchronous run; it does not throw for an unavailable model or a failed
     * apply. Cancelling the preview performs zero writes, as
     * does {@code NO_WRITE} when the plan is empty. Confirmation is the explicit overwrite consent: the
     * identity and plan are re-verified against a freshly obtained model, and any change since the
     * preview aborts with zero writes.
     *
     * @return the outcome plus applied, skipped and failure counts
     */
    public ImportResult importClipMasks() {
        return importClipMasks(new PsdSources(java.util.Set.of(), List.of()));
    }

    /**
     * Runs the import workflow for the given PSD sources with a no-op progress surface.
     *
     * @param selection selected PSD sources
     * @return import result summary
     */
    public ImportResult importClipMasks(PsdSources selection) {
        return importClipMasks(PsdClipMaskImportProgress.noop(), selection, null);
    }

    /**
     * Runs the import workflow for the given PSD sources with an explicit progress surface.
     *
     * @param progress progress surface for this run
     * @param selection selected PSD sources
     * @return import result summary
     */
    public ImportResult importClipMasks(final PsdClipMaskImportProgress progress, PsdSources selection) {
        return importClipMasks(progress, selection, null);
    }

    /**
     * Prompts the user to choose PSD sources and commits the confirmed clip-mask plan.
     *
     * @param progress progress surface for this run
     */
    public void chooseAndImport(final PsdClipMaskImportProgress progress) {
        try {
            var model = models.active();
            var identity = currentIdentity(model);
            var selection = sourceChooser.choose(context, model, planner, progress);
            if (selection == null) {
                if (progress.cancellationRequested()) notifyCancelled();
                return;
            }
            importClipMasks(
                    progress,
                    selection.sources(),
                    new PlannedImport(identity, selection.plan(), Optional.of(selection.included())));
        } catch (RuntimeException failure) {
            if (progress.cancellationRequested()) notifyCancelled();
            else notifyFailed(new ImportResult(ImportOutcome.FAILED, 0, 0, 1));
        }
    }

    private ImportResult importClipMasks(
            final PsdClipMaskImportProgress progress, PsdSources selection, PlannedImport confirmed) {
        if (confirmed == null) progress.preparing();
        if (progress.cancellationRequested()) return notifyCancelled();
        final PlannedImport planned = confirmed == null ? buildPlannedImport(selection) : confirmed;
        if (progress.cancellationRequested()) return notifyCancelled();
        if (planned == null) {
            return notifyFailed(new ImportResult(ImportOutcome.FAILED, 0, 0, 1));
        }
        final PsdClipMaskPlan plan = planned.plan();
        if (plan.isEmpty()) {
            final ImportResult result =
                    new ImportResult(ImportOutcome.NO_WRITE, 0, plan.skips().size(), 0);
            notify("psd.clip-mask-import.no-write", "INFO", noWriteText(plan, result));
            return result;
        }
        if (confirmed == null) progress.awaitingConfirmation();
        if (progress.cancellationRequested()) return notifyCancelled();
        if (confirmed == null && !uiHost.confirmDialog(preview(plan))) {
            return notifyCancelled();
        }
        if (progress.cancellationRequested()) return notifyCancelled();
        progress.applying();
        progress.show();
        final ImportResult result = commit(planned, progress, selection);
        if (result.outcome() == ImportOutcome.CANCELLED) return notifyCancelled();
        if (result.outcome() == ImportOutcome.FAILED) {
            return notifyFailed(result);
        }
        // psd.clip-mask-import.overwrite-required only ever describes preview
        // conflicts; a confirmed, committed import reports .import.
        notify(
                "psd.clip-mask-import.import",
                "INFO",
                resultText(context.localization().text("psd.clip-mask-import.imported"), result));
        return result;
    }

    /** Builds the previewed plan bundle, or {@code null} when unavailable (caller reports). */
    private PlannedImport buildPlannedImport(PsdSources selection) {
        try {
            final CubismModel model = models.active();
            return revalidate(model, selection, Optional.empty());
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private DialogRequest preview(final PsdClipMaskPlan plan) {
        final StringBuilder body = new StringBuilder();
        body.append(context.localization()
                        .format(
                                "psd.clip-mask-import.preview.header",
                                plan.assignments().size() + plan.conflicts().size()))
                .append('\n');
        for (PsdClipMaskPlan.Assignment assignment : plan.assignments()) {
            body.append(context.localization()
                            .format(
                                    "psd.clip-mask-import.preview.relationship",
                                    assignment.targetArtMeshId().value(),
                                    ids(assignment.orderedMaskArtMeshIds()),
                                    sources(assignment.sourceLayers())))
                    .append('\n');
        }
        if (!plan.conflicts().isEmpty()) {
            body.append('\n')
                    .append(context.localization().text("psd.clip-mask-import.preview.overwrite-required"))
                    .append('\n');
            for (PsdClipMaskPlan.Conflict conflict : plan.conflicts()) {
                body.append(context.localization()
                                .format(
                                        "psd.clip-mask-import.preview.overwrite-row",
                                        conflict.targetArtMeshId().value(),
                                        ids(conflict.existingMaskArtMeshIds()),
                                        invertedWord(conflict.existingInverted()),
                                        ids(conflict.plannedMaskArtMeshIds()),
                                        invertedWord(false),
                                        sources(conflict.sourceLayers())))
                        .append('\n');
            }
            body.append(context.localization().text("psd.clip-mask-import.preview.overwrite-note"))
                    .append('\n');
        }
        if (!plan.skips().isEmpty()) {
            body.append('\n')
                    .append(context.localization()
                            .format(
                                    "psd.clip-mask-import.preview.skipped",
                                    plan.skips().size()))
                    .append('\n');
            for (PsdClipMaskPlan.Skip skip : plan.skips()) {
                appendSkip(body, skip);
            }
        }
        return new DialogRequest(
                PREVIEW_DIALOG_ID, context.localization().text("psd.clip-mask-import.preview.title"), body.toString());
    }

    /**
     * Deterministic NO_WRITE text: distinct wording for "no candidates" vs
     * "every candidate skipped", then one safe line per skip carrying target,
     * source refs, and the localized reason. All content is plugin-owned plan
     * data plus localized copy; raw host exception text and planner-owned
     * English detail strings never appear here.
     *
     * @param plan clip-mask plan with zero writable assignments
     * @param result import result counts
     * @return localized status message
     */
    public String noWriteText(final PsdClipMaskPlan plan, final ImportResult result) {
        final StringBuilder message = new StringBuilder();
        if (plan.skips().isEmpty()) {
            message.append(context.localization().text("psd.clip-mask-import.no-write.none"));
        } else {
            message.append(context.localization().text("psd.clip-mask-import.no-write.all-skipped"));
            final int visibleRows = Math.min(plan.skips().size(), MAX_NO_WRITE_SKIP_ROWS);
            for (int index = 0; index < visibleRows; index++) {
                message.append('\n');
                appendSkip(message, plan.skips().get(index));
            }
            final int omitted = plan.skips().size() - visibleRows;
            if (omitted > 0) {
                message.append(context.localization().format("psd.clip-mask-import.no-write.omitted", omitted));
            }
        }
        message.append(' ').append(counts(result));
        return message.toString();
    }

    private void appendSkip(final StringBuilder body, final PsdClipMaskPlan.Skip skip) {
        body.append(context.localization()
                        .format(
                                "psd.clip-mask-import.preview.skip-row",
                                skip.targetArtMeshId().value(),
                                sources(skip.sourceLayers()),
                                context.localization().text(skipReasonKey(skip.reason()))))
                .append('\n');
    }

    /**
     * Stable lowercase key for one skip reason; keeps the localized UI free
     * of planner-owned English detail strings.
     *
     * @param reason skip reason enum value
     * @return localization key for the skip reason
     */
    public static String skipReasonKey(final PsdClipMaskPlan.SkipReason reason) {
        return "psd.clip-mask-import.skip."
                + reason.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private String invertedWord(final boolean inverted) {
        return context.localization()
                .text(inverted ? "psd.clip-mask-import.preview.inverted" : "psd.clip-mask-import.preview.not-inverted");
    }

    private static String sources(final List<PsdClipMaskPlan.SourceRef> sourceLayers) {
        final StringBuilder joined = new StringBuilder();
        for (int index = 0; index < sourceLayers.size(); index++) {
            if (index > 0) {
                joined.append(", ");
            }
            final PsdClipMaskPlan.SourceRef ref = sourceLayers.get(index);
            joined.append(ref.documentId()).append('/').append(ref.layerId());
        }
        return joined.toString();
    }

    /**
     * Formats a list of ArtMesh identifiers as a comma-separated string.
     *
     * @param ids ordered ArtMesh identifiers
     * @return comma-separated identifier list
     */
    public static String ids(final List<ArtMeshId> ids) {
        final StringBuilder joined = new StringBuilder();
        for (int index = 0; index < ids.size(); index++) {
            if (index > 0) {
                joined.append(", ");
            }
            joined.append(ids.get(index).value());
        }
        return joined.toString();
    }

    /**
     * Commits the previewed plan as exactly one conditional replacement batch
     * on a current generation-bound model obtained after confirmation. The
     * document/model identity is re-verified on that model and the plan is
     * rebuilt and compared by value against the previewed bundle; any change
     * aborts with zero writes. Atomicity, expected-state verification, host
     * thread, and the single Undo step are the contract of
     * {@link CubismModel#replaceArtMeshClipMasks}.
     */
    private ImportResult commit(
            final PlannedImport previewed, final PsdClipMaskImportProgress progress, PsdSources selection) {
        try {
            if (progress.cancellationRequested()) return cancelledResult();
            final CubismModel model = models.active();
            if (progress.cancellationRequested()) return cancelledResult();
            if (!currentIdentity(model).equals(previewed.identity())) {
                return new ImportResult(ImportOutcome.FAILED, 0, 0, 1);
            }
            final PlannedImport revalidated = revalidate(model, selection, previewed.included());
            if (progress.cancellationRequested()) return cancelledResult();
            if (revalidated == null || !revalidated.equals(previewed)) {
                return new ImportResult(ImportOutcome.FAILED, 0, 0, 1);
            }
            final PsdClipMaskPlan plan = revalidated.plan();
            if (progress.cancellationRequested()) return cancelledResult();
            model.replaceArtMeshClipMasks(toReplacements(plan));
            return new ImportResult(
                    ImportOutcome.APPLIED,
                    plan.assignments().size() + plan.conflicts().size(),
                    plan.skips().size(),
                    0);
        } catch (RuntimeException failure) {
            return progress.cancellationRequested()
                    ? cancelledResult()
                    : new ImportResult(
                            ImportOutcome.FAILED, 0, previewed.plan().skips().size(), 1);
        }
    }

    /** Rebuilds the plan bundle by value from the given current model. */
    private PlannedImport revalidate(
            final CubismModel model, PsdSources selection, Optional<Set<PsdClipMaskPlan.SourceRef>> included) {
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            var identity = currentIdentity(model);
            var documents = model.psdDocuments();
            var drawables = model.drawables().all();
            var resolved = selection.resolve(documents, drawables);
            var state = PsdClipMaskPlanner.snapshot(resolved, drawables);
            var plan = planner.planSelection(
                    resolved, state, ref -> included.isEmpty() || included.get().contains(ref));
            return new PlannedImport(identity, plan, included);
        } catch (RuntimeException failure) {
            return null;
        }
    }

    /**
     * Assignments carry an empty expected state (the planner guarantees no
     * conflict); conflicts carry the existing masks/inversion as the expected
     * state. The backend must verify every expected state before any write.
     */
    private static List<ClipMaskReplacement> toReplacements(final PsdClipMaskPlan plan) {
        final List<ClipMaskReplacement> replacements = new ArrayList<>();
        for (PsdClipMaskPlan.Assignment assignment : plan.assignments()) {
            replacements.add(new ClipMaskReplacement(
                    assignment.targetArtMeshId(), List.of(), false, assignment.orderedMaskArtMeshIds(), false));
        }
        for (PsdClipMaskPlan.Conflict conflict : plan.conflicts()) {
            replacements.add(new ClipMaskReplacement(
                    conflict.targetArtMeshId(),
                    conflict.existingMaskArtMeshIds(),
                    conflict.existingInverted(),
                    conflict.plannedMaskArtMeshIds(),
                    false));
        }
        return List.copyOf(replacements);
    }

    private Identity currentIdentity(final CubismModel model) {
        final DocumentSnapshot document =
                context.cubism().activeDocument().orElseThrow(() -> new IllegalStateException("no active document"));
        if (document.model().isEmpty()) {
            throw new IllegalStateException("active document has no model");
        }
        // DocumentSnapshot.modelId is a runtime-generated snapshot identity, while
        // CubismModel.id is the Editor model-source GUID. They identify the same model
        // in different namespaces and must not be compared. Document identity plus the
        // Editor GUID detects binding changes here; the model itself remains generation-bound.
        return new Identity(new DocumentId(document.documentId()), model.id());
    }

    private static ImportResult cancelledResult() {
        return new ImportResult(ImportOutcome.CANCELLED, 0, 0, 0);
    }

    private ImportResult notifyCancelled() {
        final ImportResult result = cancelledResult();
        notify(
                "psd.clip-mask-import.cancelled",
                "WARNING",
                resultText(context.localization().text("psd.clip-mask-import.cancelled"), result));
        return result;
    }

    private ImportResult notifyFailed(final ImportResult result) {
        notify(
                "psd.clip-mask-import.stale-or-write",
                "WARNING",
                resultText(context.localization().text("psd.clip-mask-import.failed"), result));
        return result;
    }

    /** Localized message with the stable counts; never raw host exception text. */
    private String resultText(final String message, final ImportResult result) {
        return message + " " + counts(result);
    }

    private String counts(final ImportResult result) {
        return context.localization()
                .format("psd.clip-mask-import.counts", result.applied(), result.skipped(), result.failures());
    }

    private void notify(final String id, final String severity, final String message) {
        uiHost.notifyStatus(new StatusNotification(
                id,
                severity,
                message == null || message.isBlank()
                        ? context.localization().text("psd.clip-mask-import.failed")
                        : message));
    }

    /** Outcome of one import invocation. */
    public enum ImportOutcome {
        /** Applied. */
        APPLIED,
        /** Cancelled. */
        CANCELLED,
        /** No write. */
        NO_WRITE,
        /** Failed. */
        FAILED
    }

    /**
     * Stable typed result with applied/skipped/failure counts.
     *
     * @param outcome the outcome
     * @param applied the applied
     * @param skipped the skipped
     * @param failures the failures
     */
    public record ImportResult(ImportOutcome outcome, int applied, int skipped, int failures) {}

    /** The previewed plan plus the active document/model identity it was built from. */
    private record PlannedImport(
            Identity identity, PsdClipMaskPlan plan, Optional<Set<PsdClipMaskPlan.SourceRef>> included) {}

    private record Identity(DocumentId documentId, ModelId modelId) {}
}
