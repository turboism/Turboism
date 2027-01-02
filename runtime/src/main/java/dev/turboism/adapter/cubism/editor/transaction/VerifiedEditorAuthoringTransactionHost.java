package dev.turboism.adapter.cubism.editor.transaction;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Verified Editor-model implementation of the authoring coordinator host boundary.
 *
 * <p>The active native document/source/model are resolved through a generation-bound supplier on
 * every admission or refresh. The native edit object is retained only inside a private token so an
 * abort can still close the exact edit mode even if the active document changes.</p>
 */
public final class VerifiedEditorAuthoringTransactionHost implements EditorAuthoringTransactionCoordinator.Host {

    private final VerifiedMemberResolver resolver;
    private final Supplier<NativeBinding> current;
    private final AuthoringHistoryPort history;
    private final Object editLock = new Object();
    private final Map<Object, Object> editModes = new IdentityHashMap<>();
    private volatile GeneratedEditorTransactionCallSites callSites;

    /**
     * Creates a host over one reviewed Editor-model resolver.
     *
     * @param resolver verified member resolver for the active connection
     * @param current generation-bound native binding supplier
     * @param generation current model binding generation supplier
     * @param history recorder port supplied by the layer above; authoring transactions never
     *     import the history package
     */
    public VerifiedEditorAuthoringTransactionHost(
            final VerifiedMemberResolver resolver,
            final Supplier<NativeBinding> current,
            final LongSupplier generation,
            final AuthoringHistoryPort history) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.current = Objects.requireNonNull(current, "current");
        this.history = Objects.requireNonNull(history, "history");
        Objects.requireNonNull(generation, "generation");
    }

    /**
     * Resolves the current native binding for one owning plugin.
     *
     * @param pluginId owning plugin identity
     * @return current authoring binding, or empty when no stable native model is available
     */
    public Optional<EditorAuthoringTransactionCoordinator.Binding> binding(final String pluginId) {
        final String owner = Objects.requireNonNull(pluginId, "pluginId").strip();
        if (owner.isEmpty()) throw new IllegalArgumentException("pluginId must not be blank");
        try {
            final NativeBinding binding = Objects.requireNonNull(current.get(), "current binding");
            return Optional.of(new EditorAuthoringTransactionCoordinator.Binding(
                    owner,
                    binding.identity(),
                    binding.generation(),
                    binding.identity(),
                    binding.generation(),
                    Thread.currentThread()));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    @Override
    public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
        Objects.requireNonNull(expected, "expected");
        try {
            final NativeBinding active = Objects.requireNonNull(current.get(), "current binding");
            return expected.documentGeneration() == active.generation()
                    && expected.modelGeneration() == active.generation()
                    && expected.documentIdentity().equals(active.identity())
                    && expected.modelIdentity().equals(active.identity());
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    @Override
    public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
        if (!isCurrent(binding)) return HistorySnapshot.unavailable();
        final HistorySnapshot snapshot = history.snapshot();
        return snapshot.availability() == HistorySnapshot.Availability.AVAILABLE
                        && snapshot.generation() == binding.documentGeneration()
                ? snapshot
                : HistorySnapshot.unavailable();
    }

    private GeneratedEditorTransactionCallSites callSites() {
        GeneratedEditorTransactionCallSites bound = this.callSites;
        if (bound == null) {
            synchronized (editLock) {
                bound = this.callSites;
                if (bound == null) {
                    bound = GeneratedEditorTransactionCallSites.bind(resolver);
                    this.callSites = bound;
                }
            }
        }
        return bound;
    }

    private static VerifiedMethodCallSite require(final VerifiedMethodCallSite site, final String alias) {
        if (site == null) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host method could not be resolved.",
                    null);
        }
        return site;
    }

    @Override
    public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
        EditorHostThread.requireHostThread("Cubism authoring edit begin");
        final NativeBinding active = currentFor(binding);
        final GeneratedEditorTransactionCallSites sites = callSites();
        final Object editMode = require(
                        sites.modelingDocumentEditMode(), "cubism.editor-model.modeling-document.edit-mode")
                .invoke(active.document());
        final Object edit = require(sites.editModeBegin(), "cubism.editor-model.edit-mode.begin")
                .invoke(editMode, label);
        if (edit == null) {
            throw new IllegalStateException("Editor authoring edit did not begin");
        }
        synchronized (editLock) {
            if (editModes.put(edit, editMode) != null) {
                throw new IllegalStateException("Editor authoring edit identity was reused");
            }
        }
        return edit;
    }

    @Override
    public void endEdit(
            final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {
        EditorHostThread.requireHostThread("Cubism authoring edit end");
        final Object editMode;
        synchronized (editLock) {
            editMode = editModes.remove(Objects.requireNonNull(edit, "edit"));
        }
        if (editMode == null) {
            throw new IllegalArgumentException("Editor authoring edit token is invalid or closed");
        }
        final Object committed = require(callSites().editModeEnd(), "cubism.editor-model.edit-mode.end")
                .invoke(editMode, abort, null);
        if (!abort && Boolean.FALSE.equals(committed)) {
            throw new IllegalStateException("Editor authoring edit end returned false");
        }
    }

    @Override
    public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {
        EditorHostThread.requireHostThread("Cubism authoring edit group undo");
        currentFor(binding);
        synchronized (editLock) {
            if (!editModes.containsKey(Objects.requireNonNull(edit, "edit"))) {
                throw new IllegalArgumentException("Editor authoring edit token is invalid or closed");
            }
        }
        require(callSites().undoGroupUndo(), "cubism.editor-model.undo.group-undo")
                .invoke(edit);
    }

    @Override
    public void refresh(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final Set<EditorRefreshRequirement> requirements) {
        final NativeBinding active = currentFor(binding);
        final Set<EditorRefreshRequirement> requested =
                Set.copyOf(Objects.requireNonNull(requirements, "requirements"));
        final GeneratedEditorTransactionCallSites sites = callSites();
        final Object app = require(sites.appControllerInstance(), "cubism.editor-model.app-controller.instance")
                .invokeStatic();
        final Object completePack = require(
                        sites.appControllerCompletePack(), "cubism.editor-model.app-controller.complete-pack")
                .invoke(app);
        if (requested.contains(EditorRefreshRequirement.MODEL_SETUP_AND_VERIFY)) {
            setupAndVerifyModelSource(active.source());
        }
        if (requested.contains(EditorRefreshRequirement.MODEL_INSTANCES)) {
            require(sites.modelSourceUpdateInstances(), "cubism.editor-model.model-source.update-instances")
                    .invoke(active.source());
        }
        if (requested.contains(EditorRefreshRequirement.PARAMETER_PALETTE)
                || requested.contains(EditorRefreshRequirement.PARAMETER_STRUCTURE)) {
            require(sites.completePackUpdateParameter(), "cubism.editor-model.complete-pack.update-parameter")
                    .invoke(completePack, requested.contains(EditorRefreshRequirement.PARAMETER_STRUCTURE));
        }
        if (requested.contains(EditorRefreshRequirement.PROJECT_PALETTE)) {
            require(sites.completePackUpdateProject(), "cubism.editor-model.complete-pack.update-project")
                    .invoke(completePack);
        }
        if (requested.contains(EditorRefreshRequirement.PART_PALETTE)) {
            require(sites.completePackUpdatePartPalette(), "cubism.editor-model.complete-pack.update-part-palette")
                    .invoke(completePack, Boolean.TRUE);
        }
        if (requested.contains(EditorRefreshRequirement.DEFORMER_PALETTE)) {
            require(
                            sites.completePackUpdateDeformerPalette(),
                            "cubism.editor-model.complete-pack.update-deformer-palette")
                    .invoke(completePack, Boolean.TRUE);
        }
        if (requested.contains(EditorRefreshRequirement.INSPECTOR)) {
            refreshInspectorIfPresent(completePack);
        }
        if (requested.contains(EditorRefreshRequirement.MARK_DIRTY)) {
            require(sites.modelingDocumentMarkDirty(), "cubism.editor-model.modeling-document.mark-dirty")
                    .invoke(active.document());
        }
        if (requested.contains(EditorRefreshRequirement.CANVAS)) {
            require(sites.completePackRepaintCanvas(), "cubism.editor-model.complete-pack.repaint-canvas")
                    .invoke(completePack, Boolean.TRUE);
        }
    }

    private static void setupAndVerifyModelSource(final Object source) {
        if (source == null) {
            return;
        }
        try {
            final java.lang.reflect.Method setup =
                    HostHandleBinder.findMethod(source.getClass(), hostSymbol("modelSource.setup"));
            if (setup != null) {
                HostHandleBinder.invokeMethod(setup, source);
            }
            for (java.lang.reflect.Method method : source.getClass().getMethods()) {
                if ("verify$default".equals(method.getName()) && method.getParameterCount() == 5) {
                    HostHandleBinder.invokeMethod(method, null, source, Boolean.TRUE, null, 2, null);
                    break;
                }
            }
        } catch (java.lang.reflect.InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure.getCause() instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Editor model source setup/verify failed", failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Editor model source setup/verify failed", failure);
        }
    }

    private static void refreshInspectorIfPresent(final Object completePack) {
        if (completePack == null) {
            return;
        }
        try {
            final java.lang.reflect.Method updateInspector = HostHandleBinder.publicMethod(
                    completePack.getClass(), hostSymbol("iCInspector.updateInspector"), int.class);
            HostHandleBinder.invokeMethod(updateInspector, completePack, 0);
        } catch (NoSuchMethodException ignored) {
            // Fixtures or hosts without updateInspector(int) skip the optional inspector refresh.
        } catch (java.lang.reflect.InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure.getCause() instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Editor inspector refresh failed", failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Editor inspector refresh failed", failure);
        }
    }

    @Override
    public Optional<String> committedHistoryEntryId(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final HistorySnapshot before,
            final HistorySnapshot after,
            final String transactionId,
            final String label) {
        return committedHistoryEntryIdInternal(
                binding, before, after, transactionId, label, Optional.empty(), Optional.empty());
    }

    @Override
    public Optional<String> committedHistoryEntryId(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final HistorySnapshot before,
            final HistorySnapshot after,
            final String transactionId,
            final String label,
            final HistoryEntryDetail detail,
            final Optional<HistoryAction> action) {
        return committedHistoryEntryIdInternal(
                binding,
                before,
                after,
                transactionId,
                label,
                Optional.of(Objects.requireNonNull(detail, "detail")),
                Objects.requireNonNull(action, "action"));
    }

    private Optional<String> committedHistoryEntryIdInternal(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final HistorySnapshot before,
            final HistorySnapshot after,
            final String transactionId,
            final String label,
            final Optional<HistoryEntryDetail> detail,
            final Optional<HistoryAction> action) {
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(action, "action");
        if (!isCurrent(binding)
                || before.availability() != HistorySnapshot.Availability.AVAILABLE
                || after.availability() != HistorySnapshot.Availability.AVAILABLE
                || before.generation() != after.generation()
                || before.generation() != binding.documentGeneration()
                || !before.documentBindingId().equals(after.documentBindingId())
                || !before.managerBindingId().equals(after.managerBindingId())) {
            return Optional.empty();
        }
        final List<HistoryEntry> prior = before.entries();
        final List<HistoryEntry> committed = after.entries();
        if (before.position() < 0 || before.position() > prior.size()) {
            return Optional.empty();
        }
        if (committed.isEmpty()) return Optional.empty();
        final int retainedPosition = retainedPosition(
                prior, before.position(), committed.get(committed.size() - 1).significant());
        if (after.position() != committed.size() || !preservesHistory(prior, committed, retainedPosition)) {
            return Optional.empty();
        }
        final int appendedIndex = committed.size() - 1;
        final HistoryEntry appended = committed.get(appendedIndex);
        if (!label.equals(appended.label()) || appended.entryId().isEmpty()) {
            return Optional.empty();
        }
        final NativeBinding active = currentFor(binding);
        final GeneratedEditorTransactionCallSites sites = callSites();
        final var undoManagerSite = sites.historyDocumentUndoManager();
        final var entriesSite = sites.historyManagerEntries();
        final var presentationNameSite = sites.historyEntryPresentationName();
        if (undoManagerSite == null || entriesSite == null || presentationNameSite == null) {
            return Optional.empty();
        }
        final Object manager = undoManagerSite.invoke(active.document());
        final Object rawEntries = entriesSite.invoke(manager);
        if (!(rawEntries instanceof List<?> nativeEntries) || nativeEntries.size() != committed.size()) {
            return Optional.empty();
        }
        final Object nativeEntry = nativeEntries.get(appendedIndex);
        final Object nativeLabel = presentationNameSite.invoke(nativeEntry);
        if (!label.equals(nativeLabel)) return Optional.empty();
        if (detail.isPresent()) {
            history.registerTransaction(nativeEntry, transactionId, detail.orElseThrow(), action);
        } else {
            history.registerTransaction(nativeEntry, transactionId);
        }
        return Optional.of(appended.entryId().orElseThrow().value());
    }

    /** A full native Undo window can lose only its oldest entry on a single append. */
    static boolean preservesHistory(
            final List<HistoryEntry> prior, final List<HistoryEntry> committed, final int retained) {
        if (committed.isEmpty() || retained < 0 || retained > prior.size()) return false;
        final int last = committed.size() - 1;
        final var appendedId = committed.get(last).entryId();
        if (appendedId.isEmpty()) return false;
        for (int index = 0; index < prior.size(); index++) {
            if (prior.get(index).entryId().equals(appendedId)) return false;
        }
        if (last == retained) {
            for (int index = 0; index < retained; index++) {
                if (!Objects.equals(prior.get(index), committed.get(index))) {
                    return false;
                }
            }
            return true;
        }
        if (retained != prior.size() || committed.size() != retained) return false;
        for (int index = 0; index < last; index++) {
            final HistoryEntry old = prior.get(index + 1);
            final HistoryEntry current = committed.get(index);
            if (old.entryId().isEmpty()
                    || !old.entryId().equals(current.entryId())
                    || !old.label().equals(current.label())
                    || old.significant() != current.significant()
                    || !old.action().equals(current.action())
                    || !old.transactionId().equals(current.transactionId())
                    || !Objects.equals(old.detail(), current.detail())) return false;
        }
        return true;
    }

    static int retainedPosition(final List<HistoryEntry> prior, final int position, final boolean significant) {
        if (position < 0 || position > prior.size()) throw new IllegalArgumentException("invalid position");
        int retained = position;
        // Exact CUndoManager.addEdit only prunes this tail when currentPos > 1.
        if (significant && position > 1) {
            while (retained > 0 && !prior.get(retained - 1).significant()) retained--;
        }
        return retained;
    }

    @Override
    public Optional<String> prepareHistoryMetadata(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final Object edit,
            final String transactionId,
            final HistoryEntryDetail detail,
            final Optional<HistoryAction> action) {
        currentFor(binding);
        synchronized (editLock) {
            if (!editModes.containsKey(edit)) throw new IllegalStateException("root edit is not owned");
        }
        return Optional.of(history.prepareTransaction(edit, transactionId, detail, action));
    }

    @Override
    public String diagnosticId(final String code, final Throwable failure) {
        return describeFailure(code, failure);
    }

    /**
     * Host learning (job e12d35db): a bare code hid the true registration
     * callback failure behind ROLLED_BACK, forcing a blind re-run. Carries the
     * concrete failure type and message after the stable code token so host
     * reports name the cause; the code stays the leading token and the outcome
     * semantics are unchanged. Bounded so hostile messages cannot bloat reports.
     */
    static String describeFailure(final String code, final Throwable failure) {
        final String prefix = Objects.requireNonNull(code, "code");
        if (failure == null) return prefix;
        // SDK contract (AuthoringTransactionReceipt.MAX_ID_LENGTH): the diagnostic
        // must stay within 128 chars and carry no ISO control characters. Job
        // 08e1e2e2 (r4) exceeded the budget and masked the true callback cause.
        // For sanitized access failures the alias/kind IS the payload — the fixed
        // message carries no information — so it is dropped in favour of the
        // selector identity; other failures keep type + bounded message.
        final String raw = failure.getMessage();
        String detail;
        if (failure instanceof final VerifiedAccessException access) {
            detail = "VerifiedAccess[" + access.alias() + "/" + access.failureKind() + "]";
        } else {
            detail = failure.getClass().getSimpleName()
                    + (raw == null || raw.isBlank() ? " (no message)" : ": " + sanitize(raw));
        }
        final String combined = prefix + ": " + detail;
        return combined.length() <= MAX_DIAGNOSTIC_LENGTH ? combined : combined.substring(0, MAX_DIAGNOSTIC_LENGTH);
    }

    private static String sanitize(final String message) {
        final StringBuilder clean = new StringBuilder(message.length());
        for (int i = 0; i < message.length(); i++) {
            // Same predicate as the SDK validation (Character.isISOControl:
            // C0 + DEL + C1) so sanitized output can never be rejected again.
            char c = message.charAt(i);
            clean.append(Character.isISOControl(c) ? ' ' : c);
        }
        return clean.toString();
    }

    /** Mirrors {@link AuthoringTransactionReceipt#MAX_ID_LENGTH} without an SDK import cycle. */
    private static final int MAX_DIAGNOSTIC_LENGTH = AuthoringTransactionReceipt.MAX_ID_LENGTH;

    private NativeBinding currentFor(final EditorAuthoringTransactionCoordinator.Binding expected) {
        final NativeBinding active = Objects.requireNonNull(current.get(), "current binding");
        if (expected.documentGeneration() != active.generation()
                || expected.modelGeneration() != active.generation()
                || !expected.documentIdentity().equals(active.identity())
                || !expected.modelIdentity().equals(active.identity())) {
            throw new IllegalStateException("Editor authoring binding is stale");
        }
        return active;
    }

    /**
     * Exact native document/source/model tuple resolved by the Editor-backed model access.
     *
     * @param identity opaque generation-bound model identity
     * @param generation positive model generation
     * @param document active native Modeling document
     * @param source active native model source
     * @param model active native model instance
     */
    public record NativeBinding(String identity, long generation, Object document, Object source, Object model) {

        /**
         * Validates one native binding.
         *
         * @param identity the identity
         * @param generation the generation
         * @param document the document
         * @param source the source
         * @param model the model
         */
        public NativeBinding {
            identity = Objects.requireNonNull(identity, "identity").strip();
            if (identity.isEmpty()) {
                throw new IllegalArgumentException("identity must not be blank");
            }
            if (generation <= 0) {
                throw new IllegalArgumentException("generation must be positive");
            }
            document = Objects.requireNonNull(document, "document");
            source = Objects.requireNonNull(source, "source");
            model = Objects.requireNonNull(model, "model");
        }
    }
}
