package dev.turboism.adapter.cubism.editor.object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorObjectPropertyWriteSupport.UndoKind;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Focused unit tests for the shared undo transaction template in {@link EditorObjectPropertyWriteSupport}. */
final class EditorObjectUndoTemplateTest {

    private static final String M = "cubism.editor-model.";

    @ParameterizedTest
    @CsvSource({
        "warpKeyforms, Warp Undo admission failed",
        "rotationKeyforms, Rotation Undo admission failed",
        "warpGridHandler, Warp grid Undo admission failed",
        "warpGridBezier, Warp grid Undo admission failed",
        "rotationForm, Rotation form Undo admission failed",
        "artMeshProperty, Artmesh Undo admission failed",
        "artPathProperty, ArtPath Undo admission failed",
        "glueKeyformProperty, Glue Undo admission failed"
    })
    void undoAdmissionRejectionThrowsExactMessageForEachWritePath(final String path, final String expectedMessage) {
        onEdt(f -> {
            f.host.rejectAdmission = true;
            final AtomicReference<IllegalStateException> caught = new AtomicReference<>();
            final var result =
                    f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("reject " + path), () -> {
                        final IllegalStateException ex =
                                assertThrows(IllegalStateException.class, () -> invokeWritePath(f, path));
                        caught.set(ex);
                        throw ex;
                    });
            assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome(), result.toString());
            assertNotNull(caught.get());
            assertEquals(expectedMessage, caught.get().getMessage());
            assertEquals(0, f.host.listeners);
        });
    }

    @Test
    void deferPanelsUsesEvaluateStoredSourceWithoutPrematureRefresh() {
        onEdt(f -> {
            final var result =
                    f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("defer panels batch"), () -> {
                        f.coordinator.batchStoredSourceWrites(f.binding, () -> {
                            final AtomicBoolean meshApplied = new AtomicBoolean();
                            f.writeAccess.writeArtMeshProperty(
                                    UndoKind.KEYFORM_EDIT,
                                    f.model,
                                    f.source,
                                    f.source,
                                    "drawOrder",
                                    "Set ArtMesh draw order",
                                    () -> meshApplied.set(true),
                                    meshApplied::get,
                                    () -> meshApplied.set(false),
                                    () -> !meshApplied.get());

                            final AtomicBoolean pathApplied = new AtomicBoolean();
                            f.writeAccess.writeArtPathProperty(
                                    UndoKind.KEYFORM_EDIT,
                                    f.model,
                                    f.source,
                                    "drawOrder",
                                    "Set ArtPath draw order",
                                    () -> pathApplied.set(true),
                                    pathApplied::get,
                                    () -> pathApplied.set(false),
                                    () -> !pathApplied.get());

                            final AtomicBoolean glueApplied = new AtomicBoolean();
                            f.writeAccess.writeGlueKeyformProperty(
                                    UndoKind.KEYFORM_EDIT,
                                    f.model,
                                    f.source,
                                    "keyformValuesBatch",
                                    "Set Glue keyforms",
                                    () -> glueApplied.set(true),
                                    glueApplied::get,
                                    () -> glueApplied.set(false),
                                    () -> !glueApplied.get());

                            // Deferred source batch: no immediate updateInstances or panel refresh during writes.
                            assertEquals(0, f.host.updates);
                            assertEquals(0, f.host.partPaletteRefreshes);
                            assertEquals(0, f.host.deformerPaletteRefreshes);
                            assertEquals(0, f.host.canvasRepaints);
                        });
                        // Closing source batch flushes evaluateStoredSource once, still without panel refresh.
                        assertEquals(1, f.host.updates);
                        assertEquals(0, f.host.partPaletteRefreshes);
                        assertEquals(0, f.host.deformerPaletteRefreshes);
                        assertEquals(0, f.host.canvasRepaints);
                        return null;
                    });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome(), result.toString());
            assertTrue(f.host.coalescedRefreshes.contains(EditorRefreshRequirement.PART_PALETTE));
            assertTrue(f.host.coalescedRefreshes.contains(EditorRefreshRequirement.DEFORMER_PALETTE));
            assertTrue(f.host.coalescedRefreshes.contains(EditorRefreshRequirement.CANVAS));
            assertTrue(f.host.coalescedRefreshes.contains(EditorRefreshRequirement.MARK_DIRTY));
        });
    }

    @Test
    void nonDeferredPropertyWriteCallsImmediateUpdateAndRefreshAndRegistersUndoListener() {
        onEdt(f -> {
            final var result =
                    f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("immediate refresh"), () -> {
                        final AtomicBoolean applied = new AtomicBoolean();
                        f.writeAccess.writeArtMeshProperty(
                                UndoKind.BASIC_SETTING,
                                f.model,
                                f.source,
                                f.source,
                                "multiplyColor",
                                "Set ArtMesh multiply color",
                                () -> applied.set(true),
                                applied::get,
                                () -> applied.set(false),
                                () -> !applied.get());
                        assertEquals(1, f.host.updates);
                        assertEquals(1, f.host.partPaletteRefreshes);
                        assertEquals(1, f.host.deformerPaletteRefreshes);
                        assertEquals(1, f.host.canvasRepaints);
                        return null;
                    });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome(), result.toString());
            assertEquals(1, f.host.registeredListeners.size());
            // Invoking the registered UndoListener proxy runs update.run() again.
            f.host.registeredListeners.get(0).onUndo();
            assertEquals(2, f.host.updates);
            assertEquals(2, f.host.partPaletteRefreshes);
            assertEquals(2, f.host.deformerPaletteRefreshes);
            assertEquals(2, f.host.canvasRepaints);
        });
    }

    @Test
    void writeArtMeshPropertyCaptureAfterDetectsBindingChange() {
        onEdt(f -> {
            // Control case: unchanged binding keeps pending detail ("history.capture.before-unavailable").
            final var unchanged =
                    f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("unchanged binding"), () -> {
                        final AtomicBoolean applied = new AtomicBoolean();
                        f.writeAccess.writeArtMeshProperty(
                                UndoKind.KEYFORM_EDIT,
                                f.model,
                                f.source,
                                f.source,
                                "drawOrder",
                                "Set ArtMesh draw order",
                                () -> applied.set(true),
                                applied::get,
                                () -> applied.set(false),
                                () -> !applied.get());
                        return null;
                    });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, unchanged.outcome(), unchanged.toString());
            assertNotNull(f.host.lastCommittedDetail);
            assertEquals(
                    Optional.of("history.capture.before-unavailable"), f.host.lastCommittedDetail.degradationCode());

            // Binding changed before commit-time captureAfter: lambda throws
            // IllegalStateException("Artmesh capture binding changed"), which EditorUndoContribution.captureActual
            // catches and degrades to "history.capture.after-unavailable".
            f.host.lastCommittedDetail = null;
            final var changed =
                    f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("binding change"), () -> {
                        final AtomicBoolean applied = new AtomicBoolean();
                        f.writeAccess.writeArtMeshProperty(
                                UndoKind.KEYFORM_EDIT,
                                f.model,
                                f.source,
                                f.source,
                                "drawOrder",
                                "Set ArtMesh draw order",
                                () -> {
                                    applied.set(true);
                                    f.bindingRef.set(new Binding(
                                            "other-plugin",
                                            "other-doc",
                                            2L,
                                            "other-model",
                                            2L,
                                            Thread.currentThread()));
                                },
                                applied::get,
                                () -> applied.set(false),
                                () -> !applied.get());
                        return null;
                    });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, changed.outcome(), changed.toString());
            assertNotNull(f.host.lastCommittedDetail);
            assertEquals(
                    Optional.of("history.capture.after-unavailable"), f.host.lastCommittedDetail.degradationCode());
        });
    }

    private static void invokeWritePath(final Fixture f, final String path) {
        final AtomicBoolean applied = new AtomicBoolean();
        switch (path) {
            case "warpKeyforms" ->
                f.writeAccess.writeWarpKeyforms(
                        f.model,
                        f.source,
                        "Set Warp keyforms",
                        () -> applied.set(true),
                        applied::get,
                        () -> applied.set(false),
                        () -> !applied.get());
            case "rotationKeyforms" ->
                f.writeAccess.writeRotationKeyforms(
                        f.model,
                        f.source,
                        "Set Rotation keyforms",
                        () -> applied.set(true),
                        applied::get,
                        () -> applied.set(false),
                        () -> !applied.get());
            case "warpGridHandler" ->
                f.writeAccess.writeWarpGrid(
                        f.model,
                        f.source,
                        Optional.empty(),
                        () -> applied.set(true),
                        applied::get,
                        () -> applied.set(false),
                        () -> !applied.get());
            case "warpGridBezier" ->
                f.writeAccess.writeWarpGrid(
                        f.model,
                        f.source,
                        Optional.of(new StubExtension()),
                        () -> applied.set(true),
                        applied::get,
                        () -> applied.set(false),
                        () -> !applied.get());
            case "rotationForm" ->
                f.writeAccess.writeRotationForm(
                        f.model,
                        f.source,
                        () -> applied.set(true),
                        applied::get,
                        () -> applied.set(false),
                        () -> !applied.get());
            case "artMeshProperty" ->
                f.writeAccess.writeArtMeshProperty(
                        UndoKind.KEYFORM_EDIT,
                        f.model,
                        f.source,
                        f.source,
                        "drawOrder",
                        "Set ArtMesh draw order",
                        () -> applied.set(true),
                        applied::get,
                        () -> applied.set(false),
                        () -> !applied.get());
            case "artPathProperty" ->
                f.writeAccess.writeArtPathProperty(
                        UndoKind.KEYFORM_EDIT,
                        f.model,
                        f.source,
                        "drawOrder",
                        "Set ArtPath draw order",
                        () -> applied.set(true),
                        applied::get,
                        () -> applied.set(false),
                        () -> !applied.get());
            case "glueKeyformProperty" ->
                f.writeAccess.writeGlueKeyformProperty(
                        UndoKind.KEYFORM_EDIT,
                        f.model,
                        f.source,
                        "keyformValuesBatch",
                        "Set Glue keyforms",
                        () -> applied.set(true),
                        applied::get,
                        () -> applied.set(false),
                        () -> !applied.get());
            default -> throw new IllegalArgumentException("Unknown write path: " + path);
        }
    }

    private static void onEdt(final Consumer<Fixture> test) {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final Fixture f = new Fixture();
                StubHost.CURRENT.set(f.host);
                try {
                    test.accept(f);
                } catch (Throwable t) {
                    failure.set(t);
                } finally {
                    f.writeAccess.close();
                    f.core.close();
                    StubHost.CURRENT.remove();
                }
            });
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        if (failure.get() instanceof Error err) throw err;
        if (failure.get() instanceof RuntimeException rt) throw rt;
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private static final class Fixture {
        final StubModel model = new StubModel();
        final StubSource source = new StubSource("obj-1");
        final StubHost host = new StubHost();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(host);
        final Binding binding = new Binding("plugin-a", "doc-a", 1L, "model-a", 1L, Thread.currentThread());
        final AtomicReference<Binding> bindingRef = new AtomicReference<>(binding);
        final VerifiedMemberResolver resolver = createResolver();
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null, null, null);
        final EditorObjectWriteAccess writeAccess =
                new EditorObjectWriteAccess(resolver, core, null, coordinator, bindingRef::get, null);
    }

    private static VerifiedMemberResolver createResolver() {
        final var selectors = new LinkedHashMap<String, StaticSelector>();
        final List<StaticSelector> wired = List.of(
                StaticSelector.staticMethod(
                        M + "app-controller.instance",
                        internal(StubHost.class),
                        "instance",
                        "()L" + internal(StubHost.class) + ";",
                        StaticSelector.ACCESS_PUBLIC),
                method(M + "app-controller.complete-pack", StubHost.class, "completePack"),
                method(M + "complete-pack.update-part-palette", StubHost.class, "updatePartPalette", boolean.class),
                method(
                        M + "complete-pack.update-deformer-palette",
                        StubHost.class,
                        "updateDeformerPalette",
                        boolean.class),
                method(M + "complete-pack.repaint-canvas", StubHost.class, "repaintCanvas", boolean.class),
                method(M + "model-source.update-instances", StubModel.class, "updateInstances"),
                method(M + "parameter-controllable-source.id", StubSource.class, "id"),
                method(M + "id.value", StubId.class, "value"),
                method(M + "parameter-controllable-source.handler", StubSource.class, "handler"),
                method(
                        M + "parameter-controllable-handler.create-undo-for-all-edit",
                        StubSource.class,
                        "createUndo",
                        String.class),
                method(
                        M + "parameter-controllable-handler.create-undo-for-basic-setting",
                        StubSource.class,
                        "createUndo",
                        String.class),
                method(
                        M + "parameter-controllable-handler.create-undo-for-keyform-edit",
                        StubSource.class,
                        "createUndo",
                        String.class),
                method(M + "undo.add", StubEdit.class, "add", StubUndo.class, boolean.class),
                method(M + "undo.add-listener", StubUndo.class, "addListener", StubListener.class),
                StaticSelector.classSelector(M + "undo-listener.class", internal(StubListener.class)),
                StaticSelector.constructor(
                        M + "simple-undo.create",
                        internal(StubSimpleUndo.class),
                        "(Ljava/lang/String;L" + internal(StubExtension.class) + ";Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC));
        wired.forEach(s -> selectors.put(s.alias(), s));
        for (final String alias : EditorHistoryReadSelectorContract.REQUIRED_ALIASES) {
            selectors.putIfAbsent(alias, method(alias, Unused.class, "fail"));
        }
        final Set<String> capabilities = new HashSet<>();
        capabilities.add(EditorObjectReadSelectorContract.CAPABILITY_ID);
        capabilities.add("cubism.editor-history.read");
        return TestVerifiedResolvers.create(
                "5.3.02",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                List.copyOf(selectors.values()),
                EditorObjectUndoTemplateTest.class.getClassLoader());
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final Class<?>... params) {
        try {
            final Method m = owner.getMethod(name, params);
            final StringBuilder desc = new StringBuilder("(");
            for (final Class<?> p : params) desc.append(typeDesc(p));
            desc.append(")").append(typeDesc(m.getReturnType()));
            return StaticSelector.method(alias, internal(owner), name, desc.toString(), StaticSelector.ACCESS_PUBLIC);
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static String typeDesc(final Class<?> type) {
        if (type == void.class) return "V";
        if (type == boolean.class) return "Z";
        if (type == int.class) return "I";
        if (type == float.class) return "F";
        return "L" + internal(type) + ";";
    }

    public static final class Unused {
        public Object fail() {
            throw new AssertionError("unexpected unused selector invocation");
        }
    }

    public interface StubListener {
        void onUndo();
    }

    public static final class StubId {
        private final String value;

        StubId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class StubExtension {}

    public static class StubUndo {
        public void addListener(final StubListener listener) {
            final StubHost host = StubHost.instance();
            host.listeners++;
            host.registeredListeners.add(listener);
        }
    }

    public static final class StubSimpleUndo extends StubUndo {
        public StubSimpleUndo(final String label, final StubExtension extension, final Object extra) {
            assertNotNull(label);
            assertNotNull(extension);
        }
    }

    public static final class StubSource {
        private final StubId id;

        StubSource(final String id) {
            this.id = new StubId(id);
        }

        public StubId id() {
            return id;
        }

        public StubSource handler() {
            return this;
        }

        public StubUndo createUndo(final String label) {
            return new StubUndo();
        }
    }

    public static final class StubModel {
        public void updateInstances() {
            StubHost.instance().updates++;
        }
    }

    public static final class StubEdit {
        public boolean add(final StubUndo undo, final boolean accepted) {
            assertTrue(accepted);
            return !StubHost.instance().rejectAdmission;
        }
    }

    public static final class StubHost implements EditorAuthoringTransactionCoordinator.Host {
        static final ThreadLocal<StubHost> CURRENT = new ThreadLocal<>();

        boolean rejectAdmission;
        int updates;
        int partPaletteRefreshes;
        int deformerPaletteRefreshes;
        int canvasRepaints;
        int listeners;
        int commits;
        final List<HistoryEntry> entries = new ArrayList<>();
        final List<StubListener> registeredListeners = new ArrayList<>();
        final Set<EditorRefreshRequirement> coalescedRefreshes = new HashSet<>();
        final List<Throwable> diagnosticFailures = new ArrayList<>();
        HistoryEntryDetail lastCommittedDetail;

        public static StubHost instance() {
            return CURRENT.get();
        }

        public StubHost completePack() {
            return this;
        }

        public void updatePartPalette(final boolean flag) {
            partPaletteRefreshes++;
        }

        public void updateDeformerPalette(final boolean flag) {
            deformerPaletteRefreshes++;
        }

        public void repaintCanvas(final boolean flag) {
            canvasRepaints++;
        }

        @Override
        public boolean isCurrent(final Binding binding) {
            return binding.hostThread() == Thread.currentThread() && "model-a".equals(binding.modelIdentity());
        }

        @Override
        public HistorySnapshot history(final Binding binding) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    commits,
                    entries.size(),
                    List.copyOf(entries),
                    !entries.isEmpty(),
                    false,
                    "doc-a",
                    "mgr-a");
        }

        @Override
        public Object beginEdit(final Binding binding, final String label) {
            return new StubEdit();
        }

        @Override
        public void endEdit(final Binding binding, final Object edit, final boolean abort) {
            if (!abort) {
                commits++;
                entries.add(new HistoryEntry(entries.size(), "commit-" + commits, true));
            }
        }

        @Override
        public void undoEditGroup(final Binding binding, final Object edit) {}

        @Override
        public void refresh(final Binding binding, final Set<EditorRefreshRequirement> requirements) {
            coalescedRefreshes.addAll(requirements);
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return entries.isEmpty() ? Optional.empty() : Optional.of("entry-" + entries.size());
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label,
                final HistoryEntryDetail detail,
                final Optional<HistoryAction> action) {
            lastCommittedDetail = detail;
            return committedHistoryEntryId(binding, before, after, transactionId, label);
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            if (failure != null) {
                diagnosticFailures.add(failure);
            }
            return code;
        }
    }
}
