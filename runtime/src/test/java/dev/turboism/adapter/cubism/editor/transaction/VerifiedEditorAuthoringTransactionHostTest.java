package dev.turboism.adapter.cubism.editor.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

final class VerifiedEditorAuthoringTransactionHostTest {
    private static final int HISTORY_CAPACITY = 400;
    private static final String EDIT_LABEL = "Edit";

    @Test
    void fullHistoryAcceptsOnlyFifoRollover() {
        final var before = historyWindow(0);
        final var after = historyWindow(1);
        assertTrue(VerifiedEditorAuthoringTransactionHost.preservesHistory(before, after, HISTORY_CAPACITY));
        assertTrue(VerifiedEditorAuthoringTransactionHost.preservesHistory(after, historyWindow(2), HISTORY_CAPACITY));
        assertFalse(VerifiedEditorAuthoringTransactionHost.preservesHistory(before, before, HISTORY_CAPACITY));
        assertFalse(
                VerifiedEditorAuthoringTransactionHost.preservesHistory(before, historyWindow(2), HISTORY_CAPACITY));
    }

    private static List<HistoryEntry> historyWindow(final int firstId) {
        return IntStream.range(0, HISTORY_CAPACITY)
                .mapToObj(index -> new HistoryEntry(
                        index,
                        EDIT_LABEL,
                        true,
                        Optional.empty(),
                        Optional.of(new HistoryEntryId(Integer.toString(firstId + index))),
                        Optional.empty()))
                .toList();
    }

    @Test
    void reproducesExactManagerInsignificantTailBoundary() {
        final var insignificant = List.of(new HistoryEntry(0, "Select", false), new HistoryEntry(1, "Select", false));
        assertEquals(0, VerifiedEditorAuthoringTransactionHost.retainedPosition(insignificant, 0, true));
        assertEquals(1, VerifiedEditorAuthoringTransactionHost.retainedPosition(insignificant, 1, true));
        assertEquals(0, VerifiedEditorAuthoringTransactionHost.retainedPosition(insignificant, 2, true));
        assertEquals(2, VerifiedEditorAuthoringTransactionHost.retainedPosition(insignificant, 2, false));
    }

    @Test
    void stopsAtLastSignificantEntryAndIgnoresRedoTail() {
        final var entries = List.of(
                new HistoryEntry(0, "Edit", true),
                new HistoryEntry(1, "Select", false),
                new HistoryEntry(2, "Redo", true));
        assertEquals(1, VerifiedEditorAuthoringTransactionHost.retainedPosition(entries, 2, true));
        assertEquals(3, VerifiedEditorAuthoringTransactionHost.retainedPosition(entries, 3, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> VerifiedEditorAuthoringTransactionHost.retainedPosition(entries, 4, true));
    }

    @Test
    void diagnosticCarriesConcreteFailureTypeAndMessageAfterStableCode() {
        // Host learning (job e12d35db): the bare code hid the registration
        // callback cause; the diagnostic must name it while keeping the code first.
        final var cause = new IllegalStateException("Core evaluated data is unavailable: x");
        assertEquals(
                "authoring.callback-failed: IllegalStateException: Core evaluated data is unavailable: x",
                VerifiedEditorAuthoringTransactionHost.describeFailure("authoring.callback-failed", cause));
        assertEquals(
                "authoring.scope-rejected",
                VerifiedEditorAuthoringTransactionHost.describeFailure("authoring.scope-rejected", null));
        assertEquals(
                "authoring.callback-failed: NullPointerException (no message)",
                VerifiedEditorAuthoringTransactionHost.describeFailure(
                        "authoring.callback-failed", new NullPointerException()));
        assertThrows(
                NullPointerException.class, () -> VerifiedEditorAuthoringTransactionHost.describeFailure(null, cause));
    }

    @Test
    void accessFailureDiagnosticNamesSelectorWithinSdkLengthBudget() {
        // Host learning (jobs ad4d4e75 + 08e1e2e2): the diagnostic must name the
        // failing selector and stay within the SDK's 128-char receipt budget —
        // the fixed sanitized message is dropped in favour of alias/kind.
        final var access = new dev.turboism.mapping.verification.resolver.VerifiedAccessException(
                "cubism.editor-model.model-image.create",
                dev.turboism.mapping.verification.resolver.VerifiedAccessException.FailureKind.INVOCATION,
                "Verified host method execution failed safely.",
                null);
        assertEquals(
                "authoring.callback-failed: VerifiedAccess[cubism.editor-model.model-image.create/INVOCATION]",
                VerifiedEditorAuthoringTransactionHost.describeFailure("authoring.callback-failed", access));
        // Longest realistic alias plus the RESOLUTION kind must still fit.
        final var longest = new dev.turboism.mapping.verification.resolver.VerifiedAccessException(
                "cubism.editor-model.parameter-controllable-source.all-parent-deformers",
                dev.turboism.mapping.verification.resolver.VerifiedAccessException.FailureKind.RESOLUTION,
                "Verified host selector resolution failed safely.",
                null);
        final String longForm =
                VerifiedEditorAuthoringTransactionHost.describeFailure("authoring.callback-failed", longest);
        assertTrue(longForm.length() <= 128, "must fit the SDK diagnostic budget: " + longForm);
        assertTrue(longForm.endsWith("/RESOLUTION]"));
        // Non-access failures stay bounded and strip ISO control characters.
        final String bounded = VerifiedEditorAuthoringTransactionHost.describeFailure(
                "authoring.callback-failed", new IllegalStateException("x".repeat(600)));
        assertTrue(bounded.length() <= 128);
        final String withControls = VerifiedEditorAuthoringTransactionHost.describeFailure(
                "authoring.callback-failed", new IllegalStateException("line1\nline2\ttab"));
        assertFalse(withControls.chars().anyMatch(Character::isISOControl));
        assertTrue(withControls.contains("line1 line2 tab"));
        // DEL and C1 are ISO control too (review r5): the sanitize predicate must
        // match the SDK validation exactly or exotic host messages get rejected
        // at result construction again.
        final String delC1 = VerifiedEditorAuthoringTransactionHost.describeFailure(
                "authoring.callback-failed", new IllegalStateException("a\u007Fb\u0085c"));
        assertFalse(delC1.chars().anyMatch(Character::isISOControl));
        assertTrue(delC1.contains("a b c"));
    }

    @Test
    void endEditThrowsWhenHostReturnsFalseOnCommitAndAllowsFalseOnAbort() {
        dev.turboism.adapter.cubism.editor.host.EditorHostThread.dispatch("endEdit-verification-test", () -> {
            final FakeEditMode editMode = new FakeEditMode();
            final FakeDocument document = new FakeDocument(editMode);
            final VerifiedEditorAuthoringTransactionHost host = createTransactionHost(document);
            final EditorAuthoringTransactionCoordinator.Binding binding =
                    host.binding("test-plugin").orElseThrow();

            // 1. Commit returning true succeeds
            editMode.endResult = true;
            final Object edit1 = host.beginEdit(binding, "Commit Success");
            host.endEdit(binding, edit1, false);
            assertEquals(1, editMode.endCallCount);
            assertFalse(editMode.lastCancelFlag);

            // 2. Commit returning false throws IllegalStateException
            editMode.endResult = false;
            final Object edit2 = host.beginEdit(binding, "Commit Dropped");
            final IllegalStateException dropped =
                    assertThrows(IllegalStateException.class, () -> host.endEdit(binding, edit2, false));
            assertTrue(dropped.getMessage().contains("returned false"));
            assertEquals(2, editMode.endCallCount);
            assertFalse(editMode.lastCancelFlag);

            // 3. Abort returning false does NOT throw (native ACEditMode.endEdit(true, null) always returns false)
            editMode.endResult = false;
            final Object edit3 = host.beginEdit(binding, "Abort Edit");
            host.endEdit(binding, edit3, true);
            assertEquals(3, editMode.endCallCount);
            assertTrue(editMode.lastCancelFlag);
            return null;
        });
    }

    private static VerifiedEditorAuthoringTransactionHost createTransactionHost(final FakeDocument document) {
        final String cap = "cubism.editor-model.write";
        final List<dev.turboism.mapping.verification.contract.StaticSelector> selectors = List.of(
                dev.turboism.mapping.verification.contract.StaticSelector.method(
                        "cubism.editor-model.modeling-document.edit-mode",
                        FakeDocument.class.getName().replace('.', '/'),
                        "getEditMode",
                        "()Ljava/lang/Object;",
                        dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC),
                dev.turboism.mapping.verification.contract.StaticSelector.method(
                        "cubism.editor-model.edit-mode.begin",
                        FakeEditMode.class.getName().replace('.', '/'),
                        "beginEdit",
                        "(Ljava/lang/String;)Ljava/lang/Object;",
                        dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC),
                dev.turboism.mapping.verification.contract.StaticSelector.method(
                        "cubism.editor-model.edit-mode.end",
                        FakeEditMode.class.getName().replace('.', '/'),
                        "endEdit",
                        "(ZLjava/lang/Object;)Z",
                        dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
        final dev.turboism.mapping.verification.resolver.VerifiedMemberResolver resolver =
                dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                        "5.3.05",
                        "adapter.editor-model.readwrite",
                        java.util.Set.of(cap),
                        java.util.Map.of(
                                cap,
                                selectors.stream()
                                        .map(dev.turboism.mapping.verification.contract.StaticSelector::alias)
                                        .toList()),
                        selectors,
                        VerifiedEditorAuthoringTransactionHostTest.class.getClassLoader());
        final VerifiedEditorAuthoringTransactionHost.NativeBinding nativeBinding =
                new VerifiedEditorAuthoringTransactionHost.NativeBinding(
                        "doc-1", 1L, document, new Object(), new Object());
        return new VerifiedEditorAuthoringTransactionHost(
                resolver, () -> nativeBinding, () -> 1L, new AuthoringHistoryPort() {
                    @Override
                    public dev.turboism.sdk.cubism.history.HistorySnapshot snapshot() {
                        return dev.turboism.sdk.cubism.history.HistorySnapshot.unavailable();
                    }

                    @Override
                    public void registerTransaction(final Object nativeEntry, final String transactionId) {}

                    @Override
                    public void registerTransaction(
                            final Object nativeEntry,
                            final String transactionId,
                            final dev.turboism.sdk.cubism.history.HistoryEntryDetail detail,
                            final Optional<dev.turboism.sdk.cubism.history.HistoryAction> action) {}

                    @Override
                    public String prepareTransaction(
                            final Object nativeEntry,
                            final String transactionId,
                            final dev.turboism.sdk.cubism.history.HistoryEntryDetail detail,
                            final Optional<dev.turboism.sdk.cubism.history.HistoryAction> action) {
                        return transactionId;
                    }
                });
    }

    public static final class FakeDocument {
        private final FakeEditMode editMode;

        public FakeDocument(final FakeEditMode editMode) {
            this.editMode = editMode;
        }

        public Object getEditMode() {
            return editMode;
        }
    }

    public static final class FakeEditMode {
        boolean endResult = true;
        int endCallCount;
        boolean lastCancelFlag;

        public Object beginEdit(final String label) {
            return new Object();
        }

        public boolean endEdit(final boolean cancel, final Object callback) {
            endCallCount++;
            lastCancelFlag = cancel;
            return endResult;
        }
    }
}
