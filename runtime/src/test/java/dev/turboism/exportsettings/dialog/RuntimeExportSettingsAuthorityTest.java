package dev.turboism.exportsettings.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.exportsettings.host.ProtectedExportHostOperations;
import dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator;
import dev.turboism.exportsettings.orchestration.ProtectedExportStaging;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.export.ExportSettingsContribution;
import dev.turboism.sdk.cubism.export.ExportSettingsDecision;
import dev.turboism.sdk.cubism.export.ExportSettingsDecisionCallback;
import dev.turboism.sdk.cubism.export.ProtectedExportContribution;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanResult;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanner;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Shared authority tests: plugin-scoped registry aggregation, immutable localized
 * snapshots, dialog-scoped state lifecycle and bounded confirm routing.
 */
class RuntimeExportSettingsAuthorityTest {

    private static final String DOCUMENT_ID = "doc-1";
    private static final String MODEL_ID = "model-1";

    @Test
    void materializesLocalizedOptionsOnceAndCancelRemovesStateWithoutCallbacks() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);

        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));

        assertEquals(
                3,
                optionsOf(container).getComponentCount(),
                "one owned panel must be appended after the native options");
        final JCheckBox box = checkbox(container, "Localized protect");
        assertFalse(box.isSelected(), "contributed option must default off");
        assertEquals(0, context.callbackCalls.size(), "attach must never invoke callbacks");

        authority.cancel(owner);
        assertEquals(0, context.callbackCalls.size(), "cancel must never invoke callbacks");
        flushEdt();
        assertEquals(
                2,
                optionsOf(container).getComponentCount(),
                "cancel must remove the owned panel, leaving the native options");
        assertSame(
                Boolean.TRUE,
                authority.decide(owner),
                "a cancelled dialog must proceed unchanged without invoking callbacks");
        assertEquals(0, context.callbackCalls.size());
    }

    @Test
    void unselectedConfirmProceedsWithoutInvokingCallbacks() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));

        assertSame(Boolean.TRUE, authority.decide(owner));
        assertEquals(0, context.callbackCalls.size(), "unselected confirm must bypass callbacks");
    }

    @Test
    void selectedConfirmInvokesOwningCallbackExactlyOnceAndFailsClosedUntilProtectedWorkExists() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);

        // The frozen S2A registry contract converts a selected callback's proceed into a
        // bounded rejection rather than implying execution, so this slice's selected path
        // always prevents native export continuation.
        assertSame(Boolean.FALSE, authority.decide(owner));
        assertEquals(1, context.callbackCalls.size(), "selected confirm must invoke the callback exactly once");
        assertNotNull(context.callbackArguments.get());
        assertTrue(context.callbackArguments.get().selected());
        assertEquals(DOCUMENT_ID, context.callbackArguments.get().documentId());
        assertEquals(new ModelId(MODEL_ID), context.callbackArguments.get().modelId());
        assertEquals(
                0L,
                context.registry.generation(),
                "the captured plugin generation must be routed to the owning registry");
    }

    @Test
    void selectedCallbackRejectionPreventsContinuation() {
        final TestContext context =
                new TestContext((selected, documentId, modelId) -> ExportSettingsDecision.reject("custom.reason"));
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);

        assertSame(
                Boolean.FALSE,
                authority.decide(owner),
                "a rejected selected callback must prevent native export continuation");
        assertEquals(1, context.callbackCalls.size());
    }

    @Test
    void vetoedConfirmTombstonesTheDialogOwner() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);

        assertSame(Boolean.FALSE, authority.decide(owner), "a checked confirm must veto");
        // The consumed owner must never regain native continuation: a second
        // confirm on a still-open dialog after the veto must fail closed rather
        // than fall through to the unknown-owner passthrough — otherwise the
        // original document would be exported natively past the veto.
        assertSame(Boolean.FALSE, authority.decide(owner), "a re-confirmed vetoed owner must stay vetoed");
        assertEquals(1, context.callbackCalls.size(), "the tombstoned re-confirm must not reach the plugin callback");
    }

    @Test
    void attachFailureFailsClosedAtConfirm() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final Object owner = new Object();
        // A dialog content tree without a native options container cannot host the
        // contribution: the mount resolution fails the materialization.
        final Container hostile = new JPanel(new BorderLayout());
        assertNullResult(authority.attach(owner, hostile));
        assertSame(
                Boolean.FALSE,
                authority.decide(owner),
                "an attach failure must reject the confirm instead of silently proceeding");
        assertEquals(0, context.callbackCalls.size());
    }

    @Test
    void noContributionProceedsByteIdentically() {
        final RuntimeExportSettingsAuthority authority = new RuntimeExportSettingsAuthority(
                () -> Optional.of(new ExportSettingsIdentity(DOCUMENT_ID, new ModelId(MODEL_ID))));
        authority.hostGeneration(7L);
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, new JPanel()));
        assertSame(Boolean.TRUE, authority.decide(owner), "a dialog without contributions must proceed unchanged");
        assertSame(
                Boolean.TRUE, authority.decide(new Object()), "an unknown owner without state must proceed unchanged");
    }

    @Test
    void duplicatePluginRegistrationFailsClosedButCrossPluginLocalOptionIdsRemainIndependent() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        assertThrows(
                IllegalStateException.class,
                () -> authority.register("plugin-a", 0L, context.registry, key -> key),
                "duplicate plugin registration must fail closed");

        final List<Boolean> otherCalls = new ArrayList<>();
        final RuntimeExportSettingsContributionRegistry other =
                new RuntimeExportSettingsContributionRegistry("plugin-b", 0L);
        final Registration otherBinding = authority.register("plugin-b", 0L, other, key -> "Other protect");
        other.contribute(new ExportSettingsContribution("protect", "other.label", (selected, documentId, modelId) -> {
            otherCalls.add(selected);
            return ExportSettingsDecision.reject("other.rejected");
        }));
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        assertEquals(
                3,
                optionsOf(container).getComponentCount(),
                "one owned panel must materialize for the two plugin-local options");
        checkbox(container, "Localized protect");
        checkbox(container, "Other protect").setSelected(true);
        assertSame(
                Boolean.FALSE,
                authority.decide(owner),
                "the selected plugin-local contribution still fails closed in this inert slice");
        assertEquals(
                List.of(Boolean.TRUE),
                otherCalls,
                "selection must route by plugin owner, generation, and local option id");
        assertEquals(0, context.callbackCalls.size(), "the same local id owned by another plugin must not be invoked");
        otherBinding.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"hostGeneration", "documentIdentity"})
    void staleAuthorityStateRejectsTheSelectedPath(final String staleState) {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);
        switch (staleState) {
            case "hostGeneration" -> authority.hostGeneration(8L);
            case "documentIdentity" ->
                context.identity = Optional.of(new ExportSettingsIdentity("doc-2", new ModelId(MODEL_ID)));
            default -> throw new IllegalArgumentException(staleState);
        }
        assertSame(Boolean.FALSE, authority.decide(owner), "a stale " + staleState + " must reject the selected path");
        assertEquals(0, context.callbackCalls.size());
    }

    @Test
    void missingIdentityRejectsOnlyTheSelectedPath() {
        final TestContext context = new TestContext();
        context.identity = Optional.empty();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        assertSame(Boolean.TRUE, authority.decide(owner), "an unselected dialog must proceed even without identity");
        final JPanel second = dialogContent();
        final Object secondOwner = new Object();
        assertNullResult(authority.attach(secondOwner, second));
        checkbox(second, "Localized protect").setSelected(true);
        assertSame(Boolean.FALSE, authority.decide(secondOwner), "a selected dialog without identity must reject");
        assertEquals(0, context.callbackCalls.size());
    }

    @Test
    void selectedConfirmRejectsWhenIdentitySourceThrows() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = new RuntimeExportSettingsAuthority(() -> {
            throw new AssertionError("identity unavailable");
        });
        context.authorityRef.set(authority);
        context.binding =
                authority.register("plugin-a", 0L, context.registry, key -> "Localized " + key.replace("export.", ""));
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);

        assertSame(
                Boolean.FALSE,
                authority.decide(owner),
                "a selected option must not be converted to unselected when identity resolution throws");
        assertEquals(0, context.callbackCalls.size());
    }

    @Test
    void selectionReadFailureRejectsRatherThanProceedingAsUnselected() {
        final TestContext context = new TestContext();
        final AtomicBoolean failSelectionRead = new AtomicBoolean();
        final RuntimeExportSettingsAuthority authority = new RuntimeExportSettingsAuthority(
                () -> context.identity,
                () -> new ExportSettingsAttachBackend(label -> new JCheckBox(label) {
                    @Override
                    public boolean isSelected() {
                        if (failSelectionRead.get()) {
                            throw new AssertionError("selection unavailable");
                        }
                        return super.isSelected();
                    }
                }));
        context.authorityRef.set(authority);
        context.binding =
                authority.register("plugin-a", 0L, context.registry, key -> "Localized " + key.replace("export.", ""));
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);
        failSelectionRead.set(true);

        assertSame(
                Boolean.FALSE,
                authority.decide(owner),
                "an unreadable selected state must not be converted to an empty selection");
        assertEquals(0, context.callbackCalls.size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"hostReset", "pluginUnregister"})
    void dialogInvalidationRejectsDelayedConfirms(final String invalidation) {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);

        switch (invalidation) {
            case "hostReset" -> {
                authority.resetHost();
                flushEdt();
                assertEquals(
                        2,
                        optionsOf(container).getComponentCount(),
                        "reset must detach the owned panel, leaving the native options");
            }
            case "pluginUnregister" -> context.binding.close();
            default -> throw new IllegalArgumentException(invalidation);
        }

        assertSame(
                Boolean.FALSE,
                authority.decide(owner),
                "an invalidated dialog must never become an unchecked native passthrough");
        assertEquals(0, context.callbackCalls.size(), invalidation);
        assertSame(
                Boolean.FALSE,
                authority.decide(owner),
                "a second delayed confirm after the invalidation must remain rejected");
    }

    @Test
    void recursionRejectsAndTheGuardClears() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);
        context.recursiveCallback = true;
        assertSame(Boolean.FALSE, authority.decide(owner), "family recursion must reject instead of re-entering");
        context.recursiveCallback = false;
        final JPanel second = dialogContent();
        final Object secondOwner = new Object();
        assertNullResult(authority.attach(secondOwner, second));
        checkbox(second, "Localized protect").setSelected(true);
        assertSame(
                Boolean.FALSE,
                authority.decide(secondOwner),
                "the selected path stays fail-closed after the recursion rejection");
        assertEquals(
                2,
                context.callbackCalls.size(),
                "the recursion guard must clear so the next selected confirm invokes the callback again");
    }

    @Test
    void clearDialogsAndCloseInvalidateEveryDialogScopedState() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);

        authority.clearDialogs();
        flushEdt();
        assertEquals(
                2,
                optionsOf(container).getComponentCount(),
                "clearDialogs must detach the owned panel, leaving the native options");
        assertSame(Boolean.FALSE, authority.decide(owner), "a delayed confirm after clearDialogs must remain rejected");

        final JPanel again = dialogContent();
        final Object secondOwner = new Object();
        assertNullResult(authority.attach(secondOwner, again));
        authority.close();
        flushEdt();
        assertEquals(
                2,
                optionsOf(again).getComponentCount(),
                "close must detach the owned panel, leaving the native options");
        assertSame(Boolean.FALSE, authority.decide(secondOwner), "a delayed confirm after close must remain rejected");
        assertEquals(0, context.callbackCalls.size());
    }

    @Test
    void snapshotResolvesLabelsBeforeTheNativeBoundaryAndIsImmutable() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        final var snapshot = authority.snapshot();
        assertEquals(1, snapshot.options().size());
        assertEquals("protect", snapshot.options().get(0).optionId());
        assertEquals("Localized protect", snapshot.options().get(0).label());
        assertEquals("plugin-a", snapshot.options().get(0).pluginId());
        assertEquals(0L, snapshot.options().get(0).pluginGeneration());
        assertThrows(
                UnsupportedOperationException.class,
                () -> snapshot.options().add(null),
                "snapshot options must be immutable");
    }

    @Test
    void checkedPluginRejectionReportsTheVetoWhenOrchestrationIsUnwired() {
        final TestContext context =
                new TestContext((selected, documentId, modelId) -> ExportSettingsDecision.reject("custom.reason"));
        final RuntimeExportSettingsAuthority authority = context.authority();
        final List<ExportSettingsVetoDiagnostic> vetoes = new ArrayList<>();
        authority.vetoReporter(vetoes::add);
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);

        assertSame(Boolean.FALSE, authority.decide(owner));
        assertEquals(1, vetoes.size(), "an unwired checked veto must reach the visible sink");
        assertEquals("custom.reason", vetoes.get(0).key());
        assertEquals(
                "Localized custom.reason",
                vetoes.get(0).detail(),
                "the plugin's resolved message must travel with the diagnostic");
    }

    @Test
    void uncheckedConfirmReportsNoVeto() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        final List<ExportSettingsVetoDiagnostic> vetoes = new ArrayList<>();
        authority.vetoReporter(vetoes::add);
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));

        assertSame(Boolean.TRUE, authority.decide(owner));
        assertTrue(vetoes.isEmpty(), "a clean unchecked confirm must stay silent");
    }

    @Test
    void structuralVetoesReportTheirBoundedKey() {
        // attach failure: no options container in the dialog tree
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        final List<ExportSettingsVetoDiagnostic> vetoes = new ArrayList<>();
        authority.vetoReporter(vetoes::add);
        authority.hostGeneration(7L);
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, new JPanel(new BorderLayout())));
        assertSame(Boolean.FALSE, authority.decide(owner));
        assertEquals(1, vetoes.size());
        assertEquals(
                ExportSettingsAttachBackend.OPTIONS_CONTAINER_KEY,
                vetoes.get(0).key(),
                "the backend's typed attach key must survive into the diagnostic");

        // stale host generation
        final TestContext stale = new TestContext();
        final RuntimeExportSettingsAuthority staleAuthority = stale.authority();
        final List<ExportSettingsVetoDiagnostic> staleVetoes = new ArrayList<>();
        staleAuthority.vetoReporter(staleVetoes::add);
        staleAuthority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object staleOwner = new Object();
        assertNullResult(staleAuthority.attach(staleOwner, container));
        checkbox(container, "Localized protect").setSelected(true);
        staleAuthority.hostGeneration(8L);
        assertSame(Boolean.FALSE, staleAuthority.decide(staleOwner));
        assertEquals(1, staleVetoes.size());
        assertEquals(
                RuntimeExportSettingsAuthority.STALE_HOST_KEY,
                staleVetoes.get(0).key());

        // identity drift on the selected path
        final TestContext drift = new TestContext();
        final RuntimeExportSettingsAuthority driftAuthority = drift.authority();
        final List<ExportSettingsVetoDiagnostic> driftVetoes = new ArrayList<>();
        driftAuthority.vetoReporter(driftVetoes::add);
        driftAuthority.hostGeneration(7L);
        final JPanel driftContainer = dialogContent();
        final Object driftOwner = new Object();
        assertNullResult(driftAuthority.attach(driftOwner, driftContainer));
        checkbox(driftContainer, "Localized protect").setSelected(true);
        drift.identity = Optional.of(new ExportSettingsIdentity("doc-2", new ModelId(MODEL_ID)));
        assertSame(Boolean.FALSE, driftAuthority.decide(driftOwner));
        assertEquals(1, driftVetoes.size());
        assertEquals(
                RuntimeExportSettingsAuthority.IDENTITY_MISMATCH_KEY,
                driftVetoes.get(0).key());
    }

    @Test
    void tombstoneVetoReportsTheInvalidationReason() {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        final List<ExportSettingsVetoDiagnostic> vetoes = new ArrayList<>();
        authority.vetoReporter(vetoes::add);
        authority.hostGeneration(7L);
        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);

        authority.resetHost();
        flushEdt();
        assertSame(
                Boolean.FALSE, authority.decide(owner), "a delayed confirm on an invalidated dialog must still veto");
        assertEquals(1, vetoes.size(), "the tombstone veto must name the invalidation reason");
        assertEquals(
                RuntimeExportSettingsAuthority.STALE_HOST_KEY, vetoes.get(0).key());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void orchestrationHandoffReportsThroughTheOwningReporter(final boolean seamInstalled) throws Exception {
        final TestContext context = new TestContext(
                (selected, documentId, modelId) -> ExportSettingsDecision.reject("protected-export.unavailable"),
                census -> new ProtectedExportPlanResult.Rejected("protected-export.not-admitted"));
        final RuntimeExportSettingsAuthority authority = context.authority();
        final List<ExportSettingsVetoDiagnostic> vetoes = new ArrayList<>();
        final List<ExportSettingsVetoDiagnostic> refusals = new ArrayList<>();
        authority.vetoReporter(vetoes::add);
        authority.hostGeneration(7L);

        final Object owner = new Object();
        final List<ExportSettingsVetoDiagnostic> sessionReports = new ArrayList<>();
        final ProtectedExportOrchestrator orchestrator = orchestratorFixture(owner, seamInstalled, sessionReports);
        orchestrator.refusalReporter((key, detail) -> refusals.add(new ExportSettingsVetoDiagnostic(key, detail)));
        if (seamInstalled) {
            authority.markProtectedExportRedirectSeamInstalled();
        }
        // Without the redirect seam the handoff is deliberately refused by the orchestrator.
        authority.protectedExportOrchestrator(orchestrator);
        try {
            final JPanel container = dialogContent();
            assertNullResult(authority.attach(owner, container));
            checkbox(container, "Localized protect").setSelected(true);

            assertSame(Boolean.FALSE, authority.decide(owner), "the handoff still vetoes the outer export");
            assertTrue(vetoes.isEmpty(), "the authority never reports the handoff itself");
            if (seamInstalled) {
                assertTrue(refusals.isEmpty(), "the armed session reports itself, not the orchestrator refusal sink");
            } else {
                assertEquals(1, refusals.size());
                assertEquals(
                        ProtectedExportOrchestrator.NOT_ADMITTED_KEY,
                        refusals.get(0).key());
                assertEquals("redirect-seam-missing", refusals.get(0).detail());
            }
        } finally {
            orchestrator.close();
        }
    }

    @Test
    void orchestrationHandoffWithoutAContributedPlannerRefusesInsteadOfArming() throws Exception {
        // A plain contribution for the orchestrated option carries no planner: nothing can
        // plan the census, so the session must refuse rather than arm an unplannable run.
        final TestContext context = new TestContext(
                (selected, documentId, modelId) -> ExportSettingsDecision.reject("protected-export.unavailable"));
        final RuntimeExportSettingsAuthority authority = context.authority();
        final List<ExportSettingsVetoDiagnostic> refusals = new ArrayList<>();
        authority.hostGeneration(7L);
        authority.markProtectedExportRedirectSeamInstalled();

        final Object owner = new Object();
        final List<ExportSettingsVetoDiagnostic> sessionReports = new ArrayList<>();
        final ProtectedExportOrchestrator orchestrator = orchestratorFixture(owner, true, sessionReports);
        orchestrator.refusalReporter((key, detail) -> refusals.add(new ExportSettingsVetoDiagnostic(key, detail)));
        authority.protectedExportOrchestrator(orchestrator);
        try {
            final JPanel container = dialogContent();
            assertNullResult(authority.attach(owner, container));
            checkbox(container, "Localized protect").setSelected(true);

            assertSame(Boolean.FALSE, authority.decide(owner), "the handoff still vetoes the outer export");
            assertEquals(1, refusals.size());
            assertEquals(
                    ProtectedExportOrchestrator.NOT_ADMITTED_KEY,
                    refusals.get(0).key());
            assertEquals("planner-missing", refusals.get(0).detail());
            assertTrue(sessionReports.isEmpty(), "no session may arm without a planner");
        } finally {
            orchestrator.close();
        }
    }

    /**
     * A real orchestrator over a proxy host admitting exactly {@code owner}. With the
     * redirect seam installed the request arms; the fake host then fails the session
     * on the orchestrator worker, which only the test's report sink observes.
     */
    private static ProtectedExportOrchestrator orchestratorFixture(
            final Object owner, final boolean seamInstalled, final List<ExportSettingsVetoDiagnostic> sessionFailures)
            throws Exception {
        final Path stagingRoot = Files.createTempDirectory("veto-orchestrator");
        final Object modelSource = new Object();
        final Object document = new Object();
        final File sourceFile = stagingRoot.resolve("source.cmo3").toFile();
        Files.writeString(sourceFile.toPath(), "fixture-cmo3");
        final ProtectedExportHostOperations host =
                (ProtectedExportHostOperations) java.lang.reflect.Proxy.newProxyInstance(
                        RuntimeExportSettingsAuthorityTest.class.getClassLoader(),
                        new Class<?>[] {ProtectedExportHostOperations.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "isExportDialog" -> args[0] == owner;
                            case "dialogModelSource" -> modelSource;
                            case "modelSourceDocument" -> document;
                            case "documentFile" -> sourceFile;
                            case "isModelingDocument" -> args[0] == document;
                            case "currentDocument" -> document;
                            case "projectContains" -> args[0] == document;
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "toString" -> "admitting-host-proxy";
                            default ->
                                switch (method.getReturnType().getName()) {
                                    case "boolean" -> Boolean.FALSE;
                                    case "int", "float", "long" -> 0;
                                    default -> null;
                                };
                        });
        return new ProtectedExportOrchestrator(
                host,
                new ProtectedExportStaging(data -> null),
                stagingRoot,
                () -> Optional.of("plugin-a"),
                "protect",
                () -> seamInstalled,
                () -> true,
                () -> 7L,
                new ProtectedExportOrchestrator.EdtDispatcher() {
                    @Override
                    public <T> T call(final java.util.concurrent.Callable<T> action) throws Exception {
                        return action.call();
                    }

                    @Override
                    public void submit(final Runnable task) {
                        task.run();
                    }
                },
                report -> sessionFailures.add(new ExportSettingsVetoDiagnostic(
                        report.failureKey() == null ? "protected-export.failed" : report.failureKey(),
                        report.failureDetail())),
                400L,
                400L);
    }

    /**
     * Stand-in for the reviewed native dialog content pane: a component-order
     * options list carrying the host's own check-box leaves (JCheckBox
     * subclasses, like {@code CCheckBox$a}), plus a separate button row.
     */
    private static JPanel dialogContent() {
        final JPanel content = new JPanel(new BorderLayout());
        final JPanel options = new JPanel();
        options.add(new NativeOptionCheckBox("native.1"));
        options.add(new NativeOptionCheckBox("native.2"));
        content.add(options, BorderLayout.CENTER);
        final JPanel buttons = new JPanel();
        buttons.add(new JButton("OK"));
        buttons.add(new JButton("Cancel"));
        content.add(buttons, BorderLayout.SOUTH);
        return content;
    }

    /** The options-list child of a {@link #dialogContent()} stand-in. */
    private static JPanel optionsOf(final Container content) {
        return (JPanel) ((BorderLayout) content.getLayout()).getLayoutComponent(BorderLayout.CENTER);
    }

    /** Stands in for the host's native option leaves; never the exact JCheckBox class. */
    private static final class NativeOptionCheckBox extends JCheckBox {
        private NativeOptionCheckBox(final String text) {
            super(text);
        }
    }

    private static JCheckBox checkbox(final Container container, final String label) {
        final JCheckBox found = findCheckbox(container, label);
        if (found != null) {
            return found;
        }
        throw new AssertionError("owned checkbox not found: " + label);
    }

    @Test
    void attachesEditSettingsButtonBelowOptionWhenSettingsBridgeIsWiredAndRemovesOnCancel() throws Exception {
        final TestContext context = new TestContext();
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);
        final AtomicReference<String> openedPlugin = new AtomicReference<>();
        authority.pluginSettingsBridge("plugin-a"::equals, (ownerWindow, pluginId) -> openedPlugin.set(pluginId));

        final JPanel container = dialogContent();
        final Object owner = new Object();
        assertNullResult(authority.attach(owner, container));

        final JPanel ownedPanel = (JPanel) optionsOf(container).getComponent(2);
        assertEquals(
                2, ownedPanel.getComponentCount(), "owned panel must hold checkbox followed by settings button row");
        assertTrue(ownedPanel.getComponent(0) instanceof JCheckBox);
        final JButton editButton =
                findButtonByName(ownedPanel, ExportSettingsAttachBackend.SETTINGS_BUTTON_NAME_PREFIX + "plugin-a");
        assertNotNull(editButton, "settings button must appear below the option checkbox");

        SwingUtilities.invokeAndWait(editButton::doClick);
        assertEquals("plugin-a", openedPlugin.get(), "clicking the settings button must open that plugin's settings");

        // Unselected confirm still proceeds cleanly (button does not affect checkbox selection state).
        authority.cancel(owner);
        flushEdt();
        assertEquals(
                2,
                optionsOf(container).getComponentCount(),
                "cancel must remove both checkbox and settings button cleanly");
    }

    @Test
    void exportLifecycleBeforeVetoCancelsUncheckedNativeConfirmAndTombstonesOwner() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final var vetoOwner = broker.pluginOwner("test.veto");
            final var obsOwner = broker.pluginOwner("test.observe");
            broker.subscribe(vetoOwner, ExportLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto:" + e.descriptor().origin() + ":"
                        + e.descriptor().kind());
                e.cancel("export-blocked-by-policy");
            });
            broker.subscribe(obsOwner, ExportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(obsOwner, ExportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(obsOwner, ExportLifecycleEvent.After.class, e -> phases.add("After"));

            final TestContext context = new TestContext();
            final RuntimeExportSettingsAuthority authority = context.authority();
            authority.exportLifecycleCoordinator(coordinator);
            authority.hostGeneration(7L);

            final JPanel container = dialogContent();
            final Object owner = new Object();
            assertNullResult(authority.attach(owner, container));

            assertSame(Boolean.FALSE, authority.decide(owner), "BeforeVeto cancel must veto native confirm");
            assertSame(Boolean.FALSE, authority.decide(owner), "vetoed owner must remain tombstoned");
            assertEquals(0, context.callbackCalls.size(), "unchecked veto must not invoke checkbox callbacks");
            assertEquals(List.of("BeforeVeto:NATIVE_EMBEDDED_DIALOG:EMBEDDED_MODEL"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void exportLifecyclePublishesFourPhasesForPermittedNativeConfirmEvenWithoutContributions() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            final var vetoOwner = broker.pluginOwner("test.veto");
            final var obsOwner = broker.pluginOwner("test.observe");
            broker.subscribe(vetoOwner, ExportLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
            broker.subscribe(obsOwner, ExportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(
                    obsOwner,
                    ExportLifecycleEvent.On.class,
                    e -> phases.add("On:" + e.descriptor().targetName().orElse("")));
            broker.subscribe(obsOwner, ExportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded() + ":"
                        + e.descriptor().documentId().orElse("") + ":"
                        + e.descriptor().targetName().orElse(""));
                settled.countDown();
            });

            final RuntimeExportSettingsAuthority authority = new RuntimeExportSettingsAuthority(
                    () -> Optional.of(new ExportSettingsIdentity(DOCUMENT_ID, new ModelId(MODEL_ID))));
            authority.exportLifecycleCoordinator(coordinator);
            authority.hostGeneration(7L);
            authority.markProtectedExportRedirectSeamInstalled();

            final Object owner = new Object();
            assertNullResult(authority.attach(owner, new JPanel()));
            assertSame(Boolean.TRUE, authority.decide(owner));
            // Confirmation gate must NOT eagerly publish On/After before the native exporter finishes.
            assertEquals(List.of("BeforeVeto", "Before"), phases);
            assertEquals(1L, settled.getCount());

            final java.io.File picked = new java.io.File("/secret/private/dir/hero.moc3");
            assertSame(picked, authority.redirectChooser(picked));
            authority.settleNativeExport(Boolean.TRUE, null);
            // Subsequent settlement from outer entry method return must be a strict no-op.
            authority.settleNativeExport(Boolean.FALSE, null);

            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(
                    List.of("BeforeVeto", "Before", "On:hero.moc3", "After:true:" + DOCUMENT_ID + ":hero.moc3"),
                    phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void exportLifecycleFallsBackToImmediateCompletionWhenSettlementSeamIsNotInstalled() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            final var obsOwner = broker.pluginOwner("test.observe.noseam");
            broker.subscribe(obsOwner, ExportLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
            broker.subscribe(obsOwner, ExportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(obsOwner, ExportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(obsOwner, ExportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                settled.countDown();
            });

            final RuntimeExportSettingsAuthority authority = new RuntimeExportSettingsAuthority(
                    () -> Optional.of(new ExportSettingsIdentity(DOCUMENT_ID, new ModelId(MODEL_ID))));
            authority.exportLifecycleCoordinator(coordinator);
            authority.hostGeneration(7L);
            assertFalse(authority.protectedExportRedirectSeamInstalled());

            assertSame(Boolean.TRUE, authority.decide(new Object()));
            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void exportLifecycleSettlesNativeCancelFailureAbortAndFallbackWithoutLeakingPaths() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final List<ExportLifecycleEvent> events = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));
            final var obsOwner = broker.pluginOwner("test.observe.settlement");
            broker.subscribe(obsOwner, ExportLifecycleEvent.Before.class, events::add);
            broker.subscribe(obsOwner, ExportLifecycleEvent.On.class, events::add);
            broker.subscribe(obsOwner, ExportLifecycleEvent.After.class, e -> {
                events.add(e);
                afterLatch.get().countDown();
            });

            final RuntimeExportSettingsAuthority authority = new RuntimeExportSettingsAuthority(
                    () -> Optional.of(new ExportSettingsIdentity(DOCUMENT_ID, new ModelId(MODEL_ID))));
            authority.exportLifecycleCoordinator(coordinator);
            authority.hostGeneration(1L);
            authority.markProtectedExportRedirectSeamInstalled();

            // 1. Chooser cancelled -> After(false, "native-export-cancelled"), no On.
            assertSame(Boolean.TRUE, authority.decide(new Object()));
            assertNull(authority.redirectChooser(null));
            authority.settleNativeExport(Boolean.FALSE, null);
            assertTrue(afterLatch.get().await(2, TimeUnit.SECONDS));
            assertEquals(2, events.size());
            final ExportLifecycleEvent.After cancelAfter = (ExportLifecycleEvent.After) events.get(1);
            assertFalse(cancelAfter.succeeded());
            assertEquals(Optional.of("native-export-cancelled"), cancelAfter.failureSummary());
            assertTrue(cancelAfter.descriptor().targetName().isEmpty());

            // 2. Exporter throws after chooser pick -> After(false, "IOException") with sanitized targetName.
            events.clear();
            afterLatch.set(new CountDownLatch(1));
            assertSame(Boolean.TRUE, authority.decide(new Object()));
            final java.io.File picked = new java.io.File("/Users/secret/model_out.moc3");
            assertSame(picked, authority.redirectChooser(picked));
            authority.settleNativeExport(Boolean.FALSE, new java.io.IOException("/Users/secret/disk full"));
            assertTrue(afterLatch.get().await(2, TimeUnit.SECONDS));
            assertEquals(2, events.size());
            final ExportLifecycleEvent.After failAfter = (ExportLifecycleEvent.After) events.get(1);
            assertFalse(failAfter.succeeded());
            assertEquals(Optional.of("IOException"), failAfter.failureSummary());
            assertEquals(Optional.of("model_out.moc3"), failAfter.descriptor().targetName());
            assertFalse(failAfter.toString().contains("/Users/secret"));

            // 3. Event-driven fallback on hostGeneration change settles dangling pending export.
            events.clear();
            afterLatch.set(new CountDownLatch(1));
            assertSame(Boolean.TRUE, authority.decide(new Object()));
            authority.hostGeneration(2L);
            assertTrue(afterLatch.get().await(2, TimeUnit.SECONDS));
            assertEquals(2, events.size());
            final ExportLifecycleEvent.After staleAfter = (ExportLifecycleEvent.After) events.get(1);
            assertFalse(staleAfter.succeeded());
            assertEquals(Optional.of(RuntimeExportSettingsAuthority.STALE_HOST_KEY), staleAfter.failureSummary());

            // 4. Dialog cancel settles pending export for matching owner (and ignores unrelated owners).
            events.clear();
            afterLatch.set(new CountDownLatch(1));
            final Object activeOwner = new Object();
            assertSame(Boolean.TRUE, authority.decide(activeOwner));
            authority.cancel(new Object());
            assertEquals(1L, afterLatch.get().getCount(), "unrelated owner cancel must not settle pending export");
            authority.cancel(activeOwner);
            assertTrue(afterLatch.get().await(2, TimeUnit.SECONDS));
            assertEquals(2, events.size());
            final ExportLifecycleEvent.After ownerCancelAfter = (ExportLifecycleEvent.After) events.get(1);
            assertFalse(ownerCancelAfter.succeeded());
            assertEquals(Optional.of("native-export-cancelled"), ownerCancelAfter.failureSummary());

            // 5. clearDialogs settles dangling pending export.
            events.clear();
            afterLatch.set(new CountDownLatch(1));
            assertSame(Boolean.TRUE, authority.decide(new Object()));
            authority.clearDialogs();
            assertTrue(afterLatch.get().await(2, TimeUnit.SECONDS));
            assertEquals(2, events.size());
            final ExportLifecycleEvent.After clearAfter = (ExportLifecycleEvent.After) events.get(1);
            assertFalse(clearAfter.succeeded());
            assertEquals(Optional.of(RuntimeExportSettingsAuthority.STALE_HOST_KEY), clearAfter.failureSummary());

            // 6. Event-driven fallback on authority close settles dangling pending export.
            events.clear();
            afterLatch.set(new CountDownLatch(1));
            assertSame(Boolean.TRUE, authority.decide(new Object()));
            authority.close();
            assertTrue(afterLatch.get().await(2, TimeUnit.SECONDS));
            assertEquals(2, events.size());
            final ExportLifecycleEvent.After closedAfter = (ExportLifecycleEvent.After) events.get(1);
            assertFalse(closedAfter.succeeded());
            assertEquals(Optional.of("export-settings.authority-closed"), closedAfter.failureSummary());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void tombstonedDialogOwnerRemainsCollectibleWhileLiveTombstoneStillVetoes() throws Exception {
        final TestContext context =
                new TestContext((selected, documentId, modelId) -> ExportSettingsDecision.reject("export.blocked"));
        final RuntimeExportSettingsAuthority authority = context.authority();
        authority.hostGeneration(7L);

        final ReferenceQueue<Object> queue = new ReferenceQueue<>();
        Object owner = new Object();
        final WeakReference<Object> ownerRef = new WeakReference<>(owner, queue);
        final JPanel container = dialogContent();
        assertNullResult(authority.attach(owner, container));
        checkbox(container, "Localized protect").setSelected(true);
        assertSame(Boolean.FALSE, authority.decide(owner));
        flushEdt();
        assertSame(Boolean.FALSE, authority.decide(owner), "live tombstoned dialog must remain vetoed");

        owner = null;
        for (int attempt = 0; attempt < 20 && ownerRef.get() != null; attempt++) {
            System.gc();
            queue.remove(50L);
        }
        assertNull(ownerRef.get(), "tombstoned dialog owner must not be strongly pinned by invalidDialogs");
    }

    private static JButton findButtonByName(final Container container, final String name) {
        for (Component component : container.getComponents()) {
            if (component instanceof JButton button && name.equals(button.getName())) {
                return button;
            }
            if (component instanceof Container nested) {
                final JButton found = findButtonByName(nested, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JCheckBox findCheckbox(final Container container, final String label) {
        for (Component component : container.getComponents()) {
            if (component instanceof JCheckBox box && label.equals(box.getText())) {
                return box;
            }
            if (component instanceof Container nested) {
                final JCheckBox found = findCheckbox(nested, label);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void assertNullResult(final Object result) {
        assertNull(result);
    }

    /** Flushes the queued EDT removal events posted by the attach backend teardown. */
    private static void flushEdt() {
        try {
            SwingUtilities.invokeAndWait(() -> {});
        } catch (Exception failure) {
            throw new AssertionError("EDT flush failed", failure);
        }
    }

    private static final class TestContext {
        private final RuntimeExportSettingsContributionRegistry registry =
                new RuntimeExportSettingsContributionRegistry("plugin-a", 0L);
        private final List<Boolean> callbackCalls = new ArrayList<>();
        private final AtomicReference<CallbackArguments> callbackArguments = new AtomicReference<>();
        private final AtomicReference<RuntimeExportSettingsAuthority> authorityRef = new AtomicReference<>();
        private Optional<ExportSettingsIdentity> identity =
                Optional.of(new ExportSettingsIdentity(DOCUMENT_ID, new ModelId(MODEL_ID)));
        private boolean recursiveCallback;
        private Registration binding;
        private final ExportSettingsDecisionCallback registryCallback;

        private TestContext() {
            this((selected, documentId, modelId) -> ExportSettingsDecision.proceedUnchanged());
        }

        private TestContext(final ExportSettingsDecisionCallback callback) {
            this(callback, null);
        }

        /**
         * {@code planner} registers the option as a protected-export contribution; without
         * it the option is a plain contribution, which can never arm an orchestrated
         * session.
         */
        private TestContext(final ExportSettingsDecisionCallback callback, final ProtectedExportPlanner planner) {
            this.registryCallback = (selected, documentId, modelId) -> {
                callbackCalls.add(selected);
                callbackArguments.set(new CallbackArguments(selected, documentId, modelId));
                if (recursiveCallback && authorityRef.get() != null) {
                    authorityRef.get().decide(new Object());
                }
                return callback.decide(selected, documentId, modelId);
            };
            if (planner == null) {
                registry.contribute(new ExportSettingsContribution("protect", "export.protect", registryCallback));
            } else {
                registry.contributeProtectedExport(
                        new ProtectedExportContribution("protect", "export.protect", registryCallback, planner));
            }
        }

        private RuntimeExportSettingsAuthority authority() {
            final RuntimeExportSettingsAuthority authority = new RuntimeExportSettingsAuthority(() -> identity);
            authorityRef.set(authority);
            binding = authority.register("plugin-a", 0L, registry, key -> "Localized " + key.replace("export.", ""));
            return authority;
        }
    }

    private record CallbackArguments(boolean selected, String documentId, ModelId modelId) {}
}
