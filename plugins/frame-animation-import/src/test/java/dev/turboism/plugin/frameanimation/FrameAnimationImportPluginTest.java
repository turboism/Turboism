package dev.turboism.plugin.frameanimation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.frameanimation.domain.AnchorPoint;
import dev.turboism.plugin.frameanimation.domain.DisplayStrategy;
import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportPlan;
import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportResult;
import dev.turboism.plugin.frameanimation.domain.FrameItem;
import dev.turboism.plugin.frameanimation.domain.KeyformBindingMode;
import dev.turboism.plugin.frameanimation.domain.ParameterConfig;
import dev.turboism.plugin.frameanimation.service.FrameProgress;
import dev.turboism.plugin.frameanimation.ui.ImportOutcome;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.test.fake.FakeModel;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.RecordingUiHost;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class FrameAnimationImportPluginTest {

    @Test
    void pluginLifecycleEnrollsActionAndContextMenus() {
        final FrameAnimationImportPlugin plugin = new FrameAnimationImportPlugin();
        final Fixture fixture = new Fixture();

        plugin.init(fixture.context);
        plugin.enable();

        assertEquals(1, fixture.actions.actions.size());
        assertEquals(
                FrameAnimationImportPlugin.ACTION_ID,
                fixture.actions.actions.get(0).id());

        // Context menu items registered in service registry
        assertEquals(1, fixture.contextMenus.contributions.size());
        assertEquals(
                ContextMenuRegistry.Location.PART_TAB,
                fixture.contextMenus.contributions.get(0).location());
        assertEquals(
                FrameAnimationImportPlugin.ACTION_ID,
                fixture.contextMenus.contributions.get(0).actionId());

        // Top-level Turboism menu item registered
        assertEquals(1, fixture.menus.contributions.size());
        assertEquals(
                "Turboism/Plugins/Import Frame Animation...",
                fixture.menus.contributions.get(0).menuPath());

        plugin.disable();
        plugin.shutdown();
    }

    @Test
    void executeImportReturnsSuccessAndNotifiesInfoOnCommittedTransaction() {
        final FrameAnimationImportResult importResult = new FrameAnimationImportResult(
                new PartId("Part_Frame"), new ParameterId("PARAM_FRAME"), List.of(new ArtMeshId("Mesh_0")), 2);
        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                "tx-1",
                "Import Frame Animation",
                dev.turboism.sdk.cubism.history.HistorySnapshot.unavailable(),
                dev.turboism.sdk.cubism.history.HistorySnapshot.unavailable(),
                Optional.of("entry-1"));
        final Fixture fixture =
                new Fixture(stubTransactions(() -> AuthoringTransactionResult.committed(importResult, receipt)));
        final FrameAnimationImportPlugin plugin = new FrameAnimationImportPlugin();
        plugin.init(fixture.context);

        final ImportOutcome outcome = plugin.executeImport(new FakeModel(), samplePlan(), FrameProgress.NONE);

        assertTrue(outcome.isSuccess());
        assertInstanceOf(ImportOutcome.Success.class, outcome);
        assertEquals(1, fixture.uiHost.notifications.size());
        assertEquals("INFO", fixture.uiHost.notifications.get(0).severity());
        assertEquals(
                "frameAnimation.status.success",
                fixture.uiHost.notifications.get(0).id());
    }

    @Test
    void executeImportReturnsFailureAndNotifiesErrorOnAbortedTransaction() {
        final Fixture fixture = new Fixture(
                stubTransactions(() -> AuthoringTransactionResult.rejectedScope(Optional.empty(), "model.locked")));
        final FrameAnimationImportPlugin plugin = new FrameAnimationImportPlugin();
        plugin.init(fixture.context);

        final ImportOutcome outcome = plugin.executeImport(new FakeModel(), samplePlan(), FrameProgress.NONE);

        assertFalse(outcome.isSuccess());
        final ImportOutcome.Failure failure = assertInstanceOf(ImportOutcome.Failure.class, outcome);
        assertTrue(failure.message().contains("model.locked"));
        assertEquals(1, fixture.uiHost.notifications.size());
        assertEquals("ERROR", fixture.uiHost.notifications.get(0).severity());
        assertEquals(failure.message(), fixture.uiHost.notifications.get(0).message());
    }

    @Test
    void executeImportReturnsFailureAndNotifiesErrorWhenTransactionThrows() {
        final Fixture fixture = new Fixture(stubTransactions(() -> {
            throw new IllegalStateException("host transaction failed");
        }));
        final FrameAnimationImportPlugin plugin = new FrameAnimationImportPlugin();
        plugin.init(fixture.context);

        final ImportOutcome outcome = plugin.executeImport(new FakeModel(), samplePlan(), FrameProgress.NONE);

        assertFalse(outcome.isSuccess());
        final ImportOutcome.Failure failure = assertInstanceOf(ImportOutcome.Failure.class, outcome);
        assertTrue(failure.message().contains("host transaction failed"));
        assertEquals(1, fixture.uiHost.notifications.size());
        assertEquals("ERROR", fixture.uiHost.notifications.get(0).severity());
        assertEquals(failure.message(), fixture.uiHost.notifications.get(0).message());
    }

    private static FrameAnimationImportPlan samplePlan() {
        final BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        return new FrameAnimationImportPlan(
                "Part_Frame",
                List.of(new FrameItem(0, "f0", img), new FrameItem(1, "f1", img)),
                ParameterConfig.ofFrames("PARAM_FRAME", "Frame", 2, false),
                DisplayStrategy.STEP_FLIPBOOK,
                KeyformBindingMode.LOCAL_NEIGHBORHOOD,
                AnchorPoint.CENTER,
                0f,
                0f,
                500);
    }

    @SuppressWarnings("unchecked")
    private static AuthoringTransactionService stubTransactions(
            final Supplier<AuthoringTransactionResult<FrameAnimationImportResult>> supplier) {
        return new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                return (AuthoringTransactionResult<T>) supplier.get();
            }
        };
    }

    private static final class Fixture {
        final RecordingActions actions = new RecordingActions();
        final RecordingContextMenus contextMenus = new RecordingContextMenus();
        final RecordingMenus menus = new RecordingMenus();
        final RecordingUiHost uiHost = new RecordingUiHost();
        final DisposableScope scope = new DisposableScope();
        final PluginContext context;

        Fixture() {
            this(AuthoringTransactionService.unavailable());
        }

        Fixture(final AuthoringTransactionService transactions) {
            this.context = new TestContext(actions, contextMenus, menus, uiHost, scope, transactions);
        }
    }

    private static final class TestContext extends FakePluginContext {
        final RecordingActions actions;
        final RecordingContextMenus contextMenus;
        final RecordingMenus menus;
        final RecordingUiHost uiHost;
        final DisposableScope scope;
        final AuthoringTransactionService transactions;

        TestContext(
                final RecordingActions actions,
                final RecordingContextMenus contextMenus,
                final RecordingMenus menus,
                final RecordingUiHost uiHost,
                final DisposableScope scope,
                final AuthoringTransactionService transactions) {
            super(FakePluginContext.builder());
            this.actions = actions;
            this.contextMenus = contextMenus;
            this.menus = menus;
            this.uiHost = uiHost;
            this.scope = scope;
            this.transactions = transactions;
        }

        @Override
        public CubismFacade cubism() {
            return new CubismFacade() {
                @Override
                public CubismRuntimeSnapshot runtime() {
                    return null;
                }

                @Override
                public Optional<ProjectSnapshot> activeProject() {
                    return Optional.empty();
                }

                @Override
                public Optional<DocumentSnapshot> activeDocument() {
                    return Optional.empty();
                }

                @Override
                public Optional<ModelSnapshot> activeModel() {
                    return Optional.empty();
                }

                @Override
                public boolean isHostPresent() {
                    return true;
                }

                @Override
                public AuthoringTransactionService authoringTransactions() {
                    return transactions;
                }
            };
        }

        @Override
        public MenuRegistry menus() {
            return menus;
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }

        @Override
        public PluginLocalization localization() {
            return new PluginLocalization() {
                private final ResourceBundle bundle =
                        ResourceBundle.getBundle("META-INF.turboism.i18n.messages", Locale.ROOT);

                @Override
                public Locale locale() {
                    return Locale.ROOT;
                }

                @Override
                public String text(final String key) {
                    return bundle.containsKey(key) ? bundle.getString(key) : key;
                }

                @Override
                public String format(final String key, final Object... arguments) {
                    return java.text.MessageFormat.format(text(key), arguments);
                }

                @Override
                public boolean contains(final String key) {
                    return bundle.containsKey(key);
                }
            };
        }

        @Override
        public ActionRegistry actions() {
            return actions;
        }

        @Override
        public PluginServiceDirectory services() {
            return PluginServices.builder()
                    .supply(ContextMenuRegistry.class, () -> contextMenus)
                    .supply(UiHostCapabilityService.class, () -> uiHost)
                    .fallback(PluginServices.of(this))
                    .build();
        }
    }

    private static final class RecordingMenus implements MenuRegistry {
        final List<MenuContribution> contributions = new ArrayList<>();

        @Override
        public Registration contribute(final MenuContribution contribution) {
            contributions.add(contribution);
            return () -> {};
        }
    }

    private static final class RecordingActions implements ActionRegistry {
        final List<Action> actions = new ArrayList<>();

        @Override
        public Registration register(final String actionId, final Action action) {
            actions.add(action);
            return () -> {};
        }

        public List<Action> all() {
            return actions;
        }
    }

    private static final class RecordingContextMenus implements ContextMenuRegistry {
        final List<ContextMenuContribution> contributions = new ArrayList<>();

        @Override
        public Registration contribute(final ContextMenuContribution contribution) {
            contributions.add(contribution);
            return () -> {};
        }

        public List<ContextMenuContribution> contributionsFor(final Location location) {
            return contributions.stream().filter(c -> c.location() == location).toList();
        }
    }
}
