package dev.turboism.plugin.parameterbatchtransfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parameterbatchtransfer.service.ParameterBatchTransferService;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.RecordingUiHost;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ParameterBatchTransferPluginTest {

    @Test
    void enableRegistersOneActionAndThreeContextMenuEntries() {
        final Fixture fixture = new Fixture();
        fixture.plugin.init(fixture.context);
        fixture.plugin.enable();

        assertEquals(List.of(ParameterBatchTransferPlugin.ACTION_ID), fixture.actions.ids());
        assertEquals(3, fixture.contextMenus.contributions.size());

        final ContextMenuRegistry.ContextMenuContribution deformer =
                fixture.contextMenus.byId(ParameterBatchTransferPlugin.CONTEXT_MENU_DEFORMER_ID);
        final ContextMenuRegistry.ContextMenuContribution part =
                fixture.contextMenus.byId(ParameterBatchTransferPlugin.CONTEXT_MENU_PART_ID);

        final ContextMenuRegistry.ContextMenuContribution workspace =
                fixture.contextMenus.byId(ParameterBatchTransferPlugin.CONTEXT_MENU_WORKSPACE_ID);

        assertEquals(ContextMenuRegistry.Location.WORKSPACE_OBJECT, workspace.location());
        assertEquals(ContextMenuRegistry.Location.DEFORMER_TAB, deformer.location());
        assertEquals(ContextMenuRegistry.Location.PART_TAB, part.location());
        for (final ContextMenuRegistry.ContextMenuContribution contribution : fixture.contextMenus.contributions) {
            assertEquals(ParameterBatchTransferPlugin.ACTION_ID, contribution.actionId());
            assertEquals(
                    Set.of(
                            ContextMenuRegistry.ObjectKind.ART_MESH,
                            ContextMenuRegistry.ObjectKind.WARP_DEFORMER,
                            ContextMenuRegistry.ObjectKind.ROTATION_DEFORMER),
                    contribution.objectKinds());
            assertSame(ParameterBatchTransferPlugin.NON_EMPTY_SELECTION, contribution.visibleWhen());
        }
        assertEquals("menu.batchTransfer", deformer.label());
    }

    @Test
    void nonEmptySelectionPredicateAcceptsSingleAndMultipleItems() {
        final ContextMenuSelection empty =
                new ContextMenuSelection(1L, "document-a", ContextMenuRegistry.Location.DEFORMER_TAB, List.of());
        final ContextMenuSelection single = new ContextMenuSelection(
                1L,
                "document-a",
                ContextMenuRegistry.Location.DEFORMER_TAB,
                List.of(new ContextMenuSelection.Item(ContextMenuRegistry.ObjectKind.ART_MESH, "mesh-1")));
        final ContextMenuSelection multiple = new ContextMenuSelection(
                1L,
                "document-a",
                ContextMenuRegistry.Location.DEFORMER_TAB,
                List.of(
                        new ContextMenuSelection.Item(ContextMenuRegistry.ObjectKind.WARP_DEFORMER, "warp-1"),
                        new ContextMenuSelection.Item(ContextMenuRegistry.ObjectKind.WARP_DEFORMER, "warp-2")));

        assertFalse(ParameterBatchTransferPlugin.NON_EMPTY_SELECTION.test(null));
        assertFalse(ParameterBatchTransferPlugin.NON_EMPTY_SELECTION.test(empty));
        assertTrue(ParameterBatchTransferPlugin.NON_EMPTY_SELECTION.test(single));
        assertTrue(ParameterBatchTransferPlugin.NON_EMPTY_SELECTION.test(multiple));
    }

    @Test
    void actionWithoutSelectionNotifiesNoSelection() {
        final Fixture fixture = new Fixture();
        fixture.plugin.init(fixture.context);
        fixture.plugin.enable();

        fixture.actions
                .byId(ParameterBatchTransferPlugin.ACTION_ID)
                .handler()
                .accept(new ActionRegistry.ActionContext() {});

        assertEquals(
                List.of(new StatusNotification(
                        "parameter.batchTransfer.status.noSelection", "INFO", "status.noSelection")),
                fixture.uiHost.notifications);
        assertFalse(fixture.cubism.accessed);
    }

    @Test
    void actionWithMultiSelectionPreparesSessionAndNotifiesWhenUnbound() {
        final Fixture fixture = new Fixture();
        fixture.plugin.init(fixture.context);
        fixture.plugin.enable();

        fixture.actions
                .byId(ParameterBatchTransferPlugin.ACTION_ID)
                .handler()
                .accept(new ActionRegistry.ActionContext() {
                    @Override
                    public Optional<ContextMenuSelection> contextMenuSelection() {
                        return Optional.of(new ContextMenuSelection(
                                1L,
                                "document-a",
                                ContextMenuRegistry.Location.PART_TAB,
                                List.of(
                                        new ContextMenuSelection.Item(
                                                ContextMenuRegistry.ObjectKind.WARP_DEFORMER, "warp-1"),
                                        new ContextMenuSelection.Item(
                                                ContextMenuRegistry.ObjectKind.WARP_DEFORMER, "warp-2"))));
                    }
                });

        assertEquals(
                List.of(new StatusNotification(
                        "parameter.batchTransfer.status.noBoundParameters", "INFO", "status.noBoundParameters")),
                fixture.uiHost.notifications);
        assertTrue(fixture.cubism.accessed);
    }

    @Test
    void actionWithSingleUnboundObjectNotifiesNoBoundParameters() {
        final Fixture fixture = new Fixture();
        fixture.plugin.init(fixture.context);
        fixture.plugin.enable();

        fixture.actions
                .byId(ParameterBatchTransferPlugin.ACTION_ID)
                .handler()
                .accept(new ActionRegistry.ActionContext() {
                    @Override
                    public Optional<ContextMenuSelection> contextMenuSelection() {
                        return Optional.of(new ContextMenuSelection(
                                1L,
                                "document-a",
                                ContextMenuRegistry.Location.DEFORMER_TAB,
                                List.of(new ContextMenuSelection.Item(
                                        ContextMenuRegistry.ObjectKind.ART_MESH, "mesh-1"))));
                    }
                });

        assertEquals(
                List.of(new StatusNotification(
                        "parameter.batchTransfer.status.noBoundParameters", "INFO", "status.noBoundParameters")),
                fixture.uiHost.notifications);
        assertTrue(fixture.cubism.accessed);
    }

    @Test
    void disabledPluginIgnoresContextMenuActionWithoutPreparingOrScheduling() {
        final Fixture fixture = new Fixture();
        fixture.plugin.init(fixture.context);
        fixture.plugin.enable();
        fixture.plugin.disable();

        fixture.actions
                .byId(ParameterBatchTransferPlugin.ACTION_ID)
                .handler()
                .accept(new ActionRegistry.ActionContext() {
                    @Override
                    public Optional<ContextMenuSelection> contextMenuSelection() {
                        return Optional.of(new ContextMenuSelection(
                                1L,
                                "document-a",
                                ContextMenuRegistry.Location.DEFORMER_TAB,
                                List.of(new ContextMenuSelection.Item(
                                        ContextMenuRegistry.ObjectKind.ART_MESH, "mesh-1"))));
                    }
                });

        assertTrue(fixture.uiHost.notifications.isEmpty());
        assertTrue(fixture.uiScheduler.scheduled.isEmpty());
        assertFalse(fixture.cubism.accessed);
    }

    @Test
    void enableFailureClosesTheDisposableScope() {
        final Fixture fixture = new Fixture();
        fixture.plugin.init(fixture.context);
        fixture.contextMenus.failOnContribute = true;

        assertThrows(IllegalStateException.class, fixture.plugin::enable);

        // A closed disposable scope rejects further registrations.
        assertThrows(IllegalStateException.class, () -> fixture.scope.register(() -> {}));
    }

    @Test
    void actionPreparationRunsInlineWhenAlreadyOnEdt() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.plugin.init(fixture.context);
        fixture.plugin.enable();

        SwingUtilities.invokeAndWait(() -> fixture.actions
                .byId(ParameterBatchTransferPlugin.ACTION_ID)
                .handler()
                .accept(singleSelectionContext()));

        assertEquals(0, fixture.uiScheduler.callCount.get(), "EDT reentrancy must run inline without re-queuing");
        assertTrue(fixture.cubism.accessed);
        assertEquals(
                List.of(new StatusNotification(
                        "parameter.batchTransfer.status.noBoundParameters", "INFO", "status.noBoundParameters")),
                fixture.uiHost.notifications);
    }

    @Test
    void actionPreparationHandlesUiDispatchTimeoutSafely() {
        final Fixture fixture = new Fixture();
        fixture.uiScheduler.callFailure = () -> new IllegalStateException("UI work was not accepted within 30000ms");
        fixture.plugin.init(fixture.context);
        fixture.plugin.enable();

        fixture.actions.byId(ParameterBatchTransferPlugin.ACTION_ID).handler().accept(singleSelectionContext());

        assertEquals(1, fixture.uiScheduler.callCount.get());
        assertFalse(fixture.cubism.accessed);
        assertTrue(fixture.uiHost.notifications.isEmpty());
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test
    void actionPreparationPreservesInterruptStatusOnInterruptedDispatch() {
        final Fixture fixture = new Fixture();
        fixture.uiScheduler.callFailure = () -> {
            Thread.currentThread().interrupt();
            return new IllegalStateException("UI work was interrupted while queued");
        };
        fixture.plugin.init(fixture.context);
        fixture.plugin.enable();

        try {
            fixture.actions
                    .byId(ParameterBatchTransferPlugin.ACTION_ID)
                    .handler()
                    .accept(singleSelectionContext());

            assertEquals(1, fixture.uiScheduler.callCount.get());
            assertFalse(fixture.cubism.accessed);
            assertTrue(Thread.currentThread().isInterrupted(), "interrupt status must be preserved");
        } finally {
            Thread.interrupted();
        }
    }

    private static ActionRegistry.ActionContext singleSelectionContext() {
        return new ActionRegistry.ActionContext() {
            @Override
            public Optional<ContextMenuSelection> contextMenuSelection() {
                return Optional.of(new ContextMenuSelection(
                        1L,
                        "document-a",
                        ContextMenuRegistry.Location.DEFORMER_TAB,
                        List.of(new ContextMenuSelection.Item(ContextMenuRegistry.ObjectKind.ART_MESH, "mesh-1"))));
            }
        };
    }

    private static final class Fixture {
        final RecordingActions actions = new RecordingActions();
        final RecordingContextMenus contextMenus = new RecordingContextMenus();
        final RecordingUiHost uiHost = new RecordingUiHost();
        final RecordingCubism cubism = new RecordingCubism();
        final RecordingUiScheduler uiScheduler = new RecordingUiScheduler();
        final DisposableScope scope = new DisposableScope();
        final PluginContext context = new RecordingContext(actions, contextMenus, uiHost, cubism, uiScheduler, scope);
        final ParameterBatchTransferPlugin plugin =
                new ParameterBatchTransferPlugin(new ParameterBatchTransferService());
    }

    private static final class RecordingContext extends FakePluginContext {
        private final RecordingActions actions;
        private final RecordingContextMenus contextMenus;
        private final RecordingUiHost uiHost;
        private final RecordingCubism cubism;
        private final RecordingUiScheduler uiScheduler;
        private final DisposableScope scope;

        RecordingContext(
                final RecordingActions actions,
                final RecordingContextMenus contextMenus,
                final RecordingUiHost uiHost,
                final RecordingCubism cubism,
                final RecordingUiScheduler uiScheduler,
                final DisposableScope scope) {
            super(FakePluginContext.builder());
            this.actions = actions;
            this.contextMenus = contextMenus;
            this.uiHost = uiHost;
            this.cubism = cubism;
            this.uiScheduler = uiScheduler;
            this.scope = scope;
        }

        @Override
        public RecordingUiHost uiHost() {
            return uiHost;
        }

        @Override
        public UiScheduler uiScheduler() {
            return uiScheduler;
        }

        @Override
        public CubismFacade cubism() {
            return cubism;
        }

        @Override
        public RecordingActions actions() {
            return actions;
        }

        public RecordingContextMenus contextMenus() {
            return contextMenus;
        }

        @Override
        public PluginLocalization localization() {
            return passThroughLocalization();
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }

        @Override
        public dev.turboism.sdk.plugin.PluginServiceDirectory services() {
            return dev.turboism.sdk.plugin.PluginServices.builder()
                    .supply(dev.turboism.sdk.ui.context.ContextMenuRegistry.class, () -> this.contextMenus())
                    .supply(dev.turboism.sdk.ui.UiHostCapabilityService.class, () -> this.uiHost())
                    .fallback(dev.turboism.sdk.plugin.PluginServices.of(this))
                    .build();
        }
    }

    private static final class RecordingActions implements ActionRegistry {
        final List<ActionRegistry.Action> actions = new ArrayList<>();

        @Override
        public Registration register(final String id, final ActionRegistry.Action action) {
            actions.add(action);
            return () -> {};
        }

        List<String> ids() {
            return actions.stream().map(ActionRegistry.Action::id).toList();
        }

        ActionRegistry.Action byId(final String id) {
            return actions.stream()
                    .filter(action -> action.id().equals(id))
                    .findFirst()
                    .orElseThrow();
        }
    }

    private static final class RecordingUiScheduler implements UiScheduler {
        final List<Runnable> scheduled = new ArrayList<>();
        final AtomicInteger callCount = new AtomicInteger();
        Supplier<RuntimeException> callFailure;

        @Override
        public Registration runOnUiThread(final Runnable work) {
            scheduled.add(work);
            return () -> {};
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
            return runOnUiThread(work);
        }

        @Override
        public <T> T callOnUiThread(final Supplier<T> work, final Duration timeout) {
            callCount.incrementAndGet();
            if (callFailure != null) {
                throw callFailure.get();
            }
            return work.get();
        }
    }

    private static final class RecordingContextMenus implements ContextMenuRegistry {
        final List<ContextMenuRegistry.ContextMenuContribution> contributions = new ArrayList<>();
        boolean failOnContribute;

        @Override
        public Registration contribute(final ContextMenuRegistry.ContextMenuContribution contribution) {
            if (failOnContribute) {
                throw new IllegalStateException("contribute failed");
            }
            contributions.add(contribution);
            return () -> {};
        }

        ContextMenuRegistry.ContextMenuContribution byId(final String id) {
            return contributions.stream()
                    .filter(value -> value.id().equals(id))
                    .findFirst()
                    .orElseThrow();
        }
    }

    private static final class RecordingCubism implements CubismFacade {
        boolean accessed;
        final CubismModel model = new EmptyModel();

        @Override
        public CubismRuntimeSnapshot runtime() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public CubismModelAccess model() {
            accessed = true;
            return () -> model;
        }
    }

    private static final class EmptyModel implements CubismModel {
        @Override
        public ModelId id() {
            return new ModelId("model-1");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return List.of();
                }

                @Override
                public Parameter find(final dev.turboism.sdk.cubism.id.ParameterId id) {
                    throw new java.util.NoSuchElementException(id.value());
                }
            };
        }

        @Override
        public Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Drawables drawables() {
            return new Drawables() {
                @Override
                public List<dev.turboism.sdk.cubism.model.Drawable> all() {
                    return List.of();
                }

                @Override
                public dev.turboism.sdk.cubism.model.Drawable find(final ArtMeshId id) {
                    throw new java.util.NoSuchElementException(id.value());
                }
            };
        }

        @Override
        public Deformers deformers() {
            return new Deformers() {
                @Override
                public List<dev.turboism.sdk.cubism.model.Deformer> all() {
                    return List.of();
                }

                @Override
                public dev.turboism.sdk.cubism.model.Deformer find(final dev.turboism.sdk.cubism.id.DeformerId id) {
                    throw new java.util.NoSuchElementException(id.value());
                }
            };
        }

        @Override
        public Glues glues() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update() {}

        @Override
        public ParameterBindingBatchOperations parameterBindingBatch() {
            throw new UnsupportedOperationException();
        }
    }
}
