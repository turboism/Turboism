package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.selector.ModelingSelectionSelectorContract;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformPointerEvent;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformRenderScene;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformSession;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformTool;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.ui.SwingUiTest;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Window;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JSeparator;
import org.junit.jupiter.api.Test;

@SwingUiTest
class TemporaryDeformCoordinatorTest {

    @Test
    void injectsMenuItemBeforeNativeUnbindSeparatorAndRemovesCleanlyOnUnregister() {
        final JFrame frame = new JFrame();
        final JMenuItem scaleItem = new JMenuItem("Scale");
        final JMenuItem unbindItem = new JMenuItem("Unbind");
        unbindItem.setActionCommand(NativeTemporaryDeformMenuAdapter.UNBIND_COMMAND_ID);

        final JMenu tempMenu = new JMenu("Temporary Deform Tool");
        tempMenu.add(scaleItem);
        tempMenu.add(new JSeparator());
        tempMenu.add(unbindItem);

        final JMenuBar menuBar = new JMenuBar();
        menuBar.add(tempMenu);
        frame.setJMenuBar(menuBar);

        final NativeTemporaryDeformMenuAdapter menuAdapter =
                new NativeTemporaryDeformMenuAdapter(() -> new Window[] {frame});
        final TemporaryDeformCoordinator coordinator =
                new TemporaryDeformCoordinator(menuAdapter, new NativeTemporaryDeformToolDetailAdapter());
        try {
            final PermissionChecker permissions = allPermissions("plugin.a");
            final Registration registration =
                    coordinator.register("plugin.a", 1L, dummyTool("row-col", "Row/Column"), permissions);

            final int countWithCustom = EdtDispatch.call("inspect menu", tempMenu::getMenuComponentCount);
            assertEquals(5, countWithCustom, "expected original 3 components + 1 separator + 1 tool item");
            assertEquals(scaleItem, tempMenu.getMenuComponent(0));
            assertTrue(tempMenu.getMenuComponent(1) instanceof JSeparator);
            assertTrue(tempMenu.getMenuComponent(2) instanceof JMenuItem injected
                    && "Row/Column".equals(injected.getText()));
            assertEquals(unbindItem, tempMenu.getMenuComponent(4));

            registration.close();
            final int countAfterRemove = EdtDispatch.call("inspect menu", tempMenu::getMenuComponentCount);
            assertEquals(3, countAfterRemove, "custom separator and item must be removed on close");
        } finally {
            coordinator.close();
            EdtDispatch.runEventually("dispose test frame", frame::dispose);
        }
    }

    @Test
    void runtimeRegistryRequiresMenuAndWritePermissions() {
        final TemporaryDeformCoordinator coordinator = new TemporaryDeformCoordinator();
        final var lifecycle = new dev.turboism.ui.host.RuntimeEditorUiHostLifecycle();
        final var authority = new dev.turboism.ui.contribution.EditorUiContributionAuthority(lifecycle);
        final var registry = new RuntimeTemporaryDeformToolRegistry(
                "plugin.missing.perm",
                1L,
                PermissionChecker.from(new CubismPermissionGate(
                        "plugin.missing.perm",
                        List.of(permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ)),
                        ignored -> {},
                        Clock.systemUTC())),
                coordinator,
                authority);
        try {
            assertThrows(
                    dev.turboism.sdk.permission.CubismPermissionException.class,
                    () -> registry.register(dummyTool("t", "Tool")));
        } finally {
            registry.close();
            authority.close();
            lifecycle.close();
            coordinator.close();
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void toolDetailDropdownReconciliationSuppressesSpuriousNativeSelectionEvents() throws Exception {
        final Path resolvedJar =
                TemporaryDeformNativeTransformerTest.resolveFirstAvailableCubismJar("5.3.03", "5.3.02");
        assumeTrue(Files.isRegularFile(resolvedJar), "local Cubism JAR required for CComboBox2 verification");

        try (URLClassLoader hostLoader = new URLClassLoader(
                new URL[] {resolvedJar.toUri().toURL()}, TemporaryDeformCoordinator.class.getClassLoader())) {
            final Class<?> comboClass = Class.forName("com.live2d.ui.control.CComboBox2", true, hostLoader);
            final Class<?> fn1Class = Class.forName("kotlin.jvm.functions.Function1", true, hostLoader);
            final Class<?> unitClass = Class.forName("kotlin.Unit", true, hostLoader);
            final Object unitInstance = unitClass.getField("INSTANCE").get(null);

            final AtomicInteger nativeCallbacks = new AtomicInteger();
            final AtomicInteger beforeNativeCount = new AtomicInteger();
            final AtomicInteger customCallbacks = new AtomicInteger();

            final Object combo = comboClass.getConstructor(Object[].class).newInstance((Object)
                    new Object[] {"NATIVE_A", "NATIVE_B"});
            final Object nativeListener = Proxy.newProxyInstance(hostLoader, new Class<?>[] {fn1Class}, (p, m, a) -> {
                if ("invoke".equals(m.getName())) {
                    nativeCallbacks.incrementAndGet();
                    return unitInstance;
                }
                return null;
            });
            comboClass.getMethod("setOnSelected", fn1Class).invoke(combo, nativeListener);

            final class FakePair {
                @SuppressWarnings("unused")
                final Object comboRef = combo;
            }
            final class FakeInspector {
                @SuppressWarnings("unused")
                public List<FakePair> getChildPropertyAndInspectors() {
                    return List.of(new FakePair());
                }
            }
            final class FakePanel {
                @SuppressWarnings("unused")
                final Object a = new FakeInspector();
            }
            final FakePanel panel = new FakePanel();
            final NativeTemporaryDeformToolDetailAdapter adapter = new NativeTemporaryDeformToolDetailAdapter();
            final List<NativeTemporaryDeformToolDetailAdapter.ToolDetailEntry> initialTools = List.of(
                    new NativeTemporaryDeformToolDetailAdapter.ToolDetailEntry("p:1:row-col", "Row/Column", 100));
            final List<NativeTemporaryDeformToolDetailAdapter.ToolDetailEntry> updatedTools =
                    List.of(new NativeTemporaryDeformToolDetailAdapter.ToolDetailEntry(
                            "p:1:row-col", "Row/Column Updated", 100));

            EdtDispatch.call("reconcile tool detail combo", () -> {
                adapter.reconcilePanel(
                        panel,
                        initialTools,
                        "p:1:row-col",
                        List.of(),
                        (id, v) -> {},
                        id -> customCallbacks.incrementAndGet(),
                        beforeNativeCount::incrementAndGet);
                adapter.reconcilePanel(
                        panel,
                        updatedTools,
                        "p:1:row-col",
                        List.of(),
                        (id, v) -> {},
                        id -> customCallbacks.incrementAndGet(),
                        beforeNativeCount::incrementAndGet);
                adapter.clearAll();
                return null;
            });

            assertEquals(0, nativeCallbacks.get(), "reconciling dropdown must not fire original native selection");
            assertEquals(0, beforeNativeCount.get(), "reconciling dropdown must not trigger native-switch callback");
            assertEquals(0, customCallbacks.get(), "programmatic selection must not loop back into custom activation");
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void warpTargetAdapterWritesEditableKeyformAndSkipsMissingModelUpdate() throws Exception {
        final Path resolvedJar =
                TemporaryDeformNativeTransformerTest.resolveFirstAvailableCubismJar("5.3.03", "5.3.02");
        assumeTrue(Files.isRegularFile(resolvedJar), "local Cubism JAR required for host vector and guid types");

        try (URLClassLoader hostLoader = new URLClassLoader(
                new URL[] {resolvedJar.toUri().toURL()}, TemporaryDeformCoordinator.class.getClassLoader())) {
            final Class<?> vecClass = Class.forName("com.live2d.graphics3d.type.GVector2", true, hostLoader);
            final Class<?> pointRefExClass = Class.forName("com.live2d.doc.selection.IPointRefEx", false, hostLoader);
            final com.live2d.type.Guid deformerGuid = new com.live2d.type.Guid() {};

            final float[] calculatedCoords = new float[] {10.0F, 20.0F};
            final float[] editableCoords = new float[] {10.0F, 20.0F};
            final Object calculatedPoint =
                    Proxy.newProxyInstance(hostLoader, new Class<?>[] {pointRefExClass}, (p, m, a) -> {
                        if ("e".equals(m.getName())) {
                            return vecClass.getConstructor(float.class, float.class)
                                    .newInstance(calculatedCoords[0], calculatedCoords[1]);
                        }
                        if ("a".equals(m.getName())) {
                            calculatedCoords[0] =
                                    ((Number) vecClass.getMethod("getX").invoke(a[0])).floatValue();
                            calculatedCoords[1] =
                                    ((Number) vecClass.getMethod("getY").invoke(a[0])).floatValue();
                            return null;
                        }
                        return null;
                    });
            final Object editablePoint =
                    Proxy.newProxyInstance(hostLoader, new Class<?>[] {pointRefExClass}, (p, m, a) -> {
                        if ("e".equals(m.getName())) {
                            return vecClass.getConstructor(float.class, float.class)
                                    .newInstance(editableCoords[0], editableCoords[1]);
                        }
                        if ("a".equals(m.getName())) {
                            editableCoords[0] =
                                    ((Number) vecClass.getMethod("getX").invoke(a[0])).floatValue();
                            editableCoords[1] =
                                    ((Number) vecClass.getMethod("getY").invoke(a[0])).floatValue();
                            return null;
                        }
                        return null;
                    });
            final class FakeModel {}
            final class FakeEditableForm {
                @SuppressWarnings("unused")
                public List<Object> getAllPointRefEx(final FakeModel m) {
                    return List.of(editablePoint);
                }
            }
            final FakeEditableForm editableForm = new FakeEditableForm();
            final class FakeSource {
                @SuppressWarnings("unused")
                public String getId() {
                    return "warp_0";
                }

                @SuppressWarnings("unused")
                public Object getGuid() {
                    return deformerGuid;
                }

                @SuppressWarnings("unused")
                public int getCol() {
                    return 0;
                }

                @SuppressWarnings("unused")
                public int getRow() {
                    return 0;
                }
            }
            final FakeSource source = new FakeSource();
            final class FakeDeformer {
                @SuppressWarnings("unused")
                public FakeSource getSource() {
                    return source;
                }

                @SuppressWarnings("unused")
                public List<Object> getAllPointRefEx() {
                    return List.of(calculatedPoint);
                }
            }
            final Object actionContext = new Object() {
                @SuppressWarnings("unused")
                public Object a(final com.live2d.type.Guid guid, final boolean create) {
                    return guid == deformerGuid && !create ? editableForm : null;
                }
            };

            final NativeWarpDeformerTargetAdapter adapter = new NativeWarpDeformerTargetAdapter(
                    new FakeDeformer(),
                    new FakeModel(),
                    0,
                    hostLoader,
                    TemporaryDeformHostProfile.forVersion("5.3.03")
                            .orElseThrow()
                            .bezierCacheKeyClassName());
            adapter.setActionContext(actionContext);
            adapter.snapshotStrokeBaseline();
            adapter.applyConversionDeltas(Map.of(0, new dev.turboism.sdk.cubism.model.Point2(5.0F, -12.0F)));

            assertEquals(15.0F, editableCoords[0], 0.001F);
            assertEquals(8.0F, editableCoords[1], 0.001F);
            assertEquals(10.0F, calculatedCoords[0], 0.001F, "read-only calculated form must not be written directly");
        }
    }

    @Test
    void lifecycleEventsCoverRegisterUnregisterAndActivateBeforeVetoWithoutPointerDispatch() {
        final JFrame frame = new JFrame();
        final JMenuItem unbindItem = new JMenuItem("Unbind");
        unbindItem.setActionCommand(NativeTemporaryDeformMenuAdapter.UNBIND_COMMAND_ID);
        final JMenu tempMenu = new JMenu("Temporary Deform Tool");
        tempMenu.add(new JSeparator());
        tempMenu.add(unbindItem);
        final JMenuBar menuBar = new JMenuBar();
        menuBar.add(tempMenu);
        frame.setJMenuBar(menuBar);

        final NativeTemporaryDeformMenuAdapter menuAdapter =
                new NativeTemporaryDeformMenuAdapter(() -> new Window[] {frame});
        final TemporaryDeformCoordinator coordinator =
                new TemporaryDeformCoordinator(menuAdapter, new NativeTemporaryDeformToolDetailAdapter());
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        coordinator.attachEventBroker(broker);

        final var owner = broker.admit("observer.tempdeform");
        owner.activate();
        final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
        final List<TemporaryDeformLifecycleEvent> observed = new CopyOnWriteArrayList<>();
        final AtomicBoolean vetoActivate = new AtomicBoolean(true);
        final AtomicInteger vetoCalls = new AtomicInteger();
        bus.subscribe(TemporaryDeformLifecycleEvent.BeforeVeto.class, event -> {
            vetoCalls.incrementAndGet();
            if (vetoActivate.get()) {
                event.cancel("activation-blocked");
            }
        });
        bus.subscribe(TemporaryDeformLifecycleEvent.class, event -> {
            if (!(event instanceof TemporaryDeformLifecycleEvent.BeforeVeto)) {
                observed.add(event);
            }
        });

        try {
            final PermissionChecker permissions = allPermissions("plugin.a");
            final Registration registration =
                    coordinator.register("plugin.a", 1L, dummyTool("row-col", "Row/Column"), permissions);

            assertEquals(0, vetoCalls.get(), "REGISTER must never publish BeforeVeto");
            assertEquals(
                    List.of("Before:REGISTER", "On:REGISTER", "After:REGISTER:true"),
                    observed.stream()
                            .map(e -> e.getClass().getSimpleName() + ":" + e.kind()
                                    + (e instanceof TemporaryDeformLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                            .toList());
            for (final TemporaryDeformLifecycleEvent e : observed) {
                assertEquals("plugin.a", e.pluginId());
                assertEquals("row-col", e.toolId());
                assertEquals("plugin.a:1:row-col", e.qualifiedId());
            }

            // Connect an admitted modeling host resolver and mark lifecycle ready so ACTIVATE runs.
            final String selfInternal =
                    TemporaryDeformCoordinatorTest.class.getName().replace('.', '/');
            final List<StaticSelector> selectors = ModelingSelectionSelectorContract.REQUIRED_ALIASES.stream()
                    .map(alias -> ModelingSelectionSelectorContract.APP.equals(alias)
                            ? new StaticSelector(
                                    alias,
                                    alias,
                                    StaticSelector.Kind.METHOD,
                                    selfInternal,
                                    "nullHostApp",
                                    "()Ljava/lang/Object;",
                                    9,
                                    0)
                            : StaticSelector.classSelector(alias, selfInternal))
                    .toList();
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.03",
                    ModelingSelectionSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(ModelingSelectionSelectorContract.CAPABILITY_ID),
                    selectors,
                    TemporaryDeformCoordinatorTest.class.getClassLoader());
            coordinator.connect(resolver, 1L);
            coordinator.lifecycleReady(1L, true);
            assertTrue(coordinator.isAvailable());

            // Trigger ACTIVATE while BeforeVeto cancels it: no Before/On/After emitted.
            observed.clear();
            assertEquals(false, coordinator.activate("plugin.a", 1L, "row-col"));
            assertEquals(1, vetoCalls.get());
            assertTrue(observed.isEmpty(), "Vetoed ACTIVATE must publish no Before, On, or After events");

            // Allow ACTIVATE with no live modeling document -> Before(ACTIVATE) + After(ACTIVATE, false), no
            // DEACTIVATE.
            vetoActivate.set(false);
            assertEquals(false, coordinator.activate("plugin.a", 1L, "row-col"));
            assertEquals(2, vetoCalls.get());
            assertEquals(
                    List.of("Before:ACTIVATE", "After:ACTIVATE:false"),
                    observed.stream()
                            .map(e -> e.getClass().getSimpleName() + ":" + e.kind()
                                    + (e instanceof TemporaryDeformLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                            .toList());

            // Unregister must never consult BeforeVeto.
            observed.clear();
            registration.close();
            assertEquals(2, vetoCalls.get(), "UNREGISTER must never publish BeforeVeto");
            assertEquals(
                    List.of("Before:UNREGISTER", "On:UNREGISTER", "After:UNREGISTER:true"),
                    observed.stream()
                            .map(e -> e.getClass().getSimpleName() + ":" + e.kind()
                                    + (e instanceof TemporaryDeformLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                            .toList());

            // High-frequency pointer/render callbacks on a session must never publish any EventBus event.
            observed.clear();
            final TemporaryDeformSession session =
                    dummyTool("row-col", "Row/Column").createSession(null);
            final TemporaryDeformPointerEvent ptr =
                    new TemporaryDeformPointerEvent(1.0f, 2.0f, 1.0f, false, false, false);
            session.onPointerPress(ptr);
            session.onPointerDrag(ptr);
            session.render(1.0f, true);
            assertTrue(observed.isEmpty(), "Pointer and render callbacks must never dispatch lifecycle events");
        } finally {
            coordinator.close();
            EdtDispatch.runEventually("dispose test frame", frame::dispose);
        }
    }

    @Test
    void deactivateAndUnregisterPublishAfterFalseOnCleanupFailureAndToolSwitchDeactivatesPreviousFirst()
            throws Exception {
        final JFrame frame = EdtDispatch.call("create test frame", () -> {
            final JFrame created = new JFrame();
            created.setJMenuBar(new JMenuBar());
            return created;
        });
        final AtomicBoolean throwOnReconcile = new AtomicBoolean(false);
        final NativeTemporaryDeformMenuAdapter menuAdapter =
                new NativeTemporaryDeformMenuAdapter(() -> new Window[] {frame});
        final TemporaryDeformCoordinator coordinator =
                new TemporaryDeformCoordinator(menuAdapter, new NativeTemporaryDeformToolDetailAdapter());
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        coordinator.attachEventBroker(broker);
        final var owner = broker.admit("observer.tempdeform.failure");
        owner.activate();
        final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
        final List<TemporaryDeformLifecycleEvent> observed = new CopyOnWriteArrayList<>();
        bus.subscribe(TemporaryDeformLifecycleEvent.class, event -> {
            if (!(event instanceof TemporaryDeformLifecycleEvent.BeforeVeto)) {
                observed.add(event);
            }
        });
        try {
            final PermissionChecker permissions = allPermissions("plugin.a");
            final var regA = coordinator.register("plugin.a", 1L, dummyTool("tool-a", "Tool A"), permissions);
            final TemporaryDeformTool throwingToolB = new TemporaryDeformTool() {
                @Override
                public String id() {
                    return "tool-b";
                }

                @Override
                public String label() {
                    if (throwOnReconcile.get()) {
                        throw new IllegalStateException("cleanup boom");
                    }
                    return "Tool B";
                }

                @Override
                public TemporaryDeformSession createSession(final TemporaryDeformContext context) {
                    return dummyTool("tool-b", "Tool B").createSession(context);
                }
            };
            final var regB = coordinator.register("plugin.a", 1L, throwingToolB, permissions);

            final String selfInternal =
                    TemporaryDeformCoordinatorTest.class.getName().replace('.', '/');
            final List<StaticSelector> selectors = ModelingSelectionSelectorContract.REQUIRED_ALIASES.stream()
                    .map(alias -> ModelingSelectionSelectorContract.APP.equals(alias)
                            ? new StaticSelector(
                                    alias,
                                    alias,
                                    StaticSelector.Kind.METHOD,
                                    selfInternal,
                                    "nullHostApp",
                                    "()Ljava/lang/Object;",
                                    9,
                                    0)
                            : StaticSelector.classSelector(alias, selfInternal))
                    .toList();
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.03",
                    ModelingSelectionSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(ModelingSelectionSelectorContract.CAPABILITY_ID),
                    selectors,
                    TemporaryDeformCoordinatorTest.class.getClassLoader());
            coordinator.connect(resolver, 1L);
            coordinator.lifecycleReady(1L, true);

            // Seed an active session for tool-a via reflection to test Req 5 (tool-a -> tool-b switch)
            // and Req 4 (exception during deactivate cleanup emits After(DEACTIVATE, false)).
            final java.lang.reflect.Field activeField = TemporaryDeformCoordinator.class.getDeclaredField("active");
            activeField.setAccessible(true);
            final Class<?> toolKeyClass =
                    Class.forName("dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator$ToolKey");
            final var toolKeyCtor = toolKeyClass.getDeclaredConstructor(String.class, long.class, String.class);
            toolKeyCtor.setAccessible(true);
            final Object keyA = toolKeyCtor.newInstance("plugin.a", 1L, "tool-a");

            final Class<?> activeSessionClass = Class.forName(
                    "dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator$ActiveSession");
            final var activeSessionCtor = activeSessionClass.getDeclaredConstructors()[0];
            activeSessionCtor.setAccessible(true);

            // Req 5a: when no live modeling target exists, activating tool-b leaves tool-a active
            // (does not drop the user's active tool) and pairs Before(ACTIVATE) with After(ACTIVATE, false).
            observed.clear();
            EdtDispatch.call("seed active tool-a", () -> {
                try {
                    activeField.set(
                            coordinator, activeSessionCtor.newInstance(keyA, "plugin.a:1:tool-a", null, null, null));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            assertEquals(false, coordinator.activate("plugin.a", 1L, "tool-b"));
            assertEquals(
                    java.util.Optional.of("tool-a"),
                    coordinator.activeToolId("plugin.a", 1L),
                    "failed target resolution must not deactivate the previous active tool");
            assertEquals(
                    List.of("Before:ACTIVATE:tool-b", "After:ACTIVATE:tool-b:false"),
                    observed.stream()
                            .map(e -> e.getClass().getSimpleName() + ":" + e.kind() + ":" + e.toolId()
                                    + (e instanceof TemporaryDeformLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                            .toList());

            // Req 5b + Req 4b: with a live modeling target, activating tool-b deactivates tool-a first,
            // and even if activation fails AND deactivateOnEdt(false, null) cleanup throws, After(ACTIVATE, false)
            // is still emitted (strictly paired with Before(ACTIVATE)).
            final ClassLoader fakeHostLoader = buildFakeLiveTargetHostLoader();
            final Class<?> fakeHostAppClass = fakeHostLoader.loadClass("dev.turboism.test.FakeTempDeformHostApp");
            final String fakeHostAppInternal = fakeHostAppClass.getName().replace('.', '/');
            final List<StaticSelector> liveSelectors = ModelingSelectionSelectorContract.REQUIRED_ALIASES.stream()
                    .map(alias -> switch (alias) {
                        case ModelingSelectionSelectorContract.APP ->
                            new StaticSelector(
                                    alias,
                                    alias,
                                    StaticSelector.Kind.METHOD,
                                    fakeHostAppInternal,
                                    "app",
                                    "()Ljava/lang/Object;",
                                    9,
                                    0);
                        case ModelingSelectionSelectorContract.CURRENT_VIEW ->
                            new StaticSelector(
                                    alias,
                                    alias,
                                    StaticSelector.Kind.METHOD,
                                    fakeHostAppInternal,
                                    "currentView",
                                    "()Ljava/lang/Object;",
                                    1,
                                    StaticSelector.ACCESS_STATIC);
                        case ModelingSelectionSelectorContract.VIEW_CLASS ->
                            StaticSelector.classSelector(alias, fakeHostAppInternal);
                        case ModelingSelectionSelectorContract.PACK ->
                            new StaticSelector(
                                    alias,
                                    alias,
                                    StaticSelector.Kind.METHOD,
                                    fakeHostAppInternal,
                                    "pack",
                                    "()Ljava/lang/Object;",
                                    1,
                                    StaticSelector.ACCESS_STATIC);
                        default -> StaticSelector.classSelector(alias, fakeHostAppInternal);
                    })
                    .toList();
            final VerifiedMemberResolver liveResolver = TestVerifiedResolvers.create(
                    "5.3.03",
                    ModelingSelectionSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(ModelingSelectionSelectorContract.CAPABILITY_ID),
                    liveSelectors,
                    fakeHostLoader);
            coordinator.connect(liveResolver, 2L);
            coordinator.lifecycleReady(2L, true);
            assertTrue(coordinator.isAvailable());

            observed.clear();
            EdtDispatch.call("seed active tool-a for live switch", () -> {
                try {
                    activeField.set(
                            coordinator, activeSessionCtor.newInstance(keyA, "plugin.a:1:tool-a", null, null, null));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            assertEquals(false, coordinator.activate("plugin.a", 1L, "tool-b"));
            assertEquals(
                    List.of(
                            "Before:DEACTIVATE:tool-a",
                            "On:DEACTIVATE:tool-a",
                            "After:DEACTIVATE:tool-a:true",
                            "Before:ACTIVATE:tool-b",
                            "After:ACTIVATE:tool-b:false"),
                    observed.stream()
                            .map(e -> e.getClass().getSimpleName() + ":" + e.kind() + ":" + e.toolId()
                                    + (e instanceof TemporaryDeformLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                            .toList());

            // Now force cleanup (reconcileToolDetailsOnEdt) to throw during activate's catch block:
            // Before(ACTIVATE) must still be paired with After(ACTIVATE, false).
            observed.clear();
            throwOnReconcile.set(true);
            try {
                assertEquals(false, coordinator.activate("plugin.a", 1L, "tool-b"));
            } finally {
                throwOnReconcile.set(false);
            }
            assertEquals(
                    List.of("Before:ACTIVATE:tool-b", "After:ACTIVATE:tool-b:false"),
                    observed.stream()
                            .map(e -> e.getClass().getSimpleName() + ":" + e.kind() + ":" + e.toolId()
                                    + (e instanceof TemporaryDeformLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                            .toList(),
                    "cleanup exception during activate failure must not orphan Before(ACTIVATE)");

            // Req 4: when deactivate cleanup throws during unregister, paired After(DEACTIVATE, false)
            // and After(UNREGISTER, false) are both published (no orphaned Before).
            observed.clear();
            EdtDispatch.call("seed throwing active tool-a", () -> {
                try {
                    activeField.set(
                            coordinator, activeSessionCtor.newInstance(keyA, "plugin.a:1:tool-a", null, null, null));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            throwOnReconcile.set(true);
            try {
                regA.close();
                EdtDispatch.call("flush edt", () -> null);
            } catch (RuntimeException ignored) {
                // Expected rethrow from cleanup boom
            } finally {
                throwOnReconcile.set(false);
            }
            assertTrue(
                    observed.stream()
                            .anyMatch(e -> e instanceof TemporaryDeformLifecycleEvent.After a
                                    && a.kind() == TemporaryDeformLifecycleEvent.Kind.DEACTIVATE
                                    && !a.succeeded()),
                    "failed deactivate must publish After(DEACTIVATE, false): " + observed);
            assertTrue(
                    observed.stream()
                            .anyMatch(e -> e instanceof TemporaryDeformLifecycleEvent.After a
                                    && a.kind() == TemporaryDeformLifecycleEvent.Kind.UNREGISTER
                                    && !a.succeeded()),
                    "failed unregister must publish After(UNREGISTER, false): " + observed);
            regB.close();
        } finally {
            coordinator.close();
            EdtDispatch.runEventually("dispose test frame", frame::dispose);
        }
    }

    public static Object nullHostApp() {
        return null;
    }

    private static ClassLoader buildFakeLiveTargetHostLoader() {
        final String packInternal = "com/live2d/cubism/pack/CECompletePack";
        final String appInternal = "dev/turboism/test/FakeTempDeformHostApp";
        final String actionPackHelper =
                dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol("managerActionPackHelper");

        final org.objectweb.asm.ClassWriter packCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        packCw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                packInternal,
                null,
                "java/lang/Object",
                null);
        final var packInit = packCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        packInit.visitCode();
        packInit.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        packInit.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        packInit.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        packInit.visitMaxs(0, 0);
        packInit.visitEnd();
        packCw.visitEnd();
        final byte[] packBytes = packCw.toByteArray();

        final org.objectweb.asm.ClassWriter appCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        appCw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                appInternal,
                null,
                "java/lang/Object",
                null);
        final var appInit = appCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        appInit.visitCode();
        appInit.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        appInit.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        appInit.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        appInit.visitMaxs(0, 0);
        appInit.visitEnd();

        final var appMethod = appCw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "app",
                "()Ljava/lang/Object;",
                null,
                null);
        appMethod.visitCode();
        appMethod.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, appInternal);
        appMethod.visitInsn(org.objectweb.asm.Opcodes.DUP);
        appMethod.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, appInternal, "<init>", "()V", false);
        appMethod.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        appMethod.visitMaxs(0, 0);
        appMethod.visitEnd();

        final var viewMethod = appCw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC, "currentView", "()Ljava/lang/Object;", null, null);
        viewMethod.visitCode();
        viewMethod.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        viewMethod.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        viewMethod.visitMaxs(0, 0);
        viewMethod.visitEnd();

        final var managerMethod = appCw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC, "getTemporaryHandlerManager", "()Ljava/lang/Object;", null, null);
        managerMethod.visitCode();
        managerMethod.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        managerMethod.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        managerMethod.visitMaxs(0, 0);
        managerMethod.visitEnd();

        final var packMethod =
                appCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "pack", "()Ljava/lang/Object;", null, null);
        packMethod.visitCode();
        packMethod.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, packInternal);
        packMethod.visitInsn(org.objectweb.asm.Opcodes.DUP);
        packMethod.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, packInternal, "<init>", "()V", false);
        packMethod.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        packMethod.visitMaxs(0, 0);
        packMethod.visitEnd();

        final var helperMethod = appCw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                actionPackHelper,
                "(L" + packInternal + ";)Ljava/lang/Object;",
                null,
                null);
        helperMethod.visitCode();
        helperMethod.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "java/lang/Object");
        helperMethod.visitInsn(org.objectweb.asm.Opcodes.DUP);
        helperMethod.visitMethodInsn(
                org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        helperMethod.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        helperMethod.visitMaxs(0, 0);
        helperMethod.visitEnd();
        appCw.visitEnd();
        final byte[] appBytes = appCw.toByteArray();

        return new ClassLoader(TemporaryDeformCoordinatorTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                if ("com.live2d.cubism.pack.CECompletePack".equals(name)) {
                    return defineClass(name, packBytes, 0, packBytes.length);
                }
                if ("dev.turboism.test.FakeTempDeformHostApp".equals(name)) {
                    return defineClass(name, appBytes, 0, appBytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
    }

    private static PermissionChecker allPermissions(final String owner) {
        return PermissionChecker.from(new CubismPermissionGate(
                owner,
                List.of(
                        permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                        permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                        permission(PermissionIds.TURBOISM_UI_MENU_CONTRIBUTE)),
                ignored -> {},
                Clock.systemUTC()));
    }

    private static PluginPermission permission(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "application";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    private static TemporaryDeformTool dummyTool(final String id, final String label) {
        final AtomicInteger hits = new AtomicInteger();
        return new TemporaryDeformTool() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public TemporaryDeformSession createSession(final TemporaryDeformContext context) {
                hits.incrementAndGet();
                return new TemporaryDeformSession() {
                    @Override
                    public void onPointerPress(final TemporaryDeformPointerEvent event) {}

                    @Override
                    public void onPointerDrag(final TemporaryDeformPointerEvent event) {}

                    @Override
                    public TemporaryDeformRenderScene render(final float cameraScale, final boolean valid) {
                        return TemporaryDeformRenderScene.EMPTY;
                    }
                };
            }
        };
    }
}
