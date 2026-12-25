package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.EditorExitResult;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.DeformerHooks;
import dev.turboism.sdk.cubism.hook.DrawableHooks;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.cubism.hook.ParameterHooks;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.test.Stubs;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class RuntimeEventBrokerConsolidationTest {

    @Test
    void editorLifecycleHooksFireStrictlyOnceAcrossStartupLateReplayAndSynchronousExit() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final EditorLifecycleCoordinator editor = new EditorLifecycleCoordinator();
        editor.attachEventBroker(broker);
        final ProjectLifecycleHookRegistry registry =
                new ProjectLifecycleHookRegistry(new ProjectFileLifecycleCoordinator(), editor);

        final List<String> eagerEvents = new CopyOnWriteArrayList<>();
        final CountDownLatch eagerStartupLatch = new CountDownLatch(3);
        final DisposableScope eagerScope = new DisposableScope();
        final RuntimeEventBroker.Owner eagerOwner = broker.admit("plugin-eager");
        registry.register(
                observeDescriptor("plugin-eager"),
                List.of(new AllSixEditorHooksPlugin("eager", eagerEvents, eagerStartupLatch)),
                logger(),
                eagerScope,
                broker,
                eagerOwner.key());
        eagerOwner.activate();

        editor.publishStartup("5.3.02");
        assertTrue(eagerStartupLatch.await(2, TimeUnit.SECONDS));

        // Register a late-loaded plugin after startup to verify retained replay fires strictly once per phase.
        final List<String> lateEvents = new CopyOnWriteArrayList<>();
        final CountDownLatch lateStartupLatch = new CountDownLatch(3);
        final DisposableScope lateScope = new DisposableScope();
        final RuntimeEventBroker.Owner lateOwner = broker.admit("plugin-late");
        registry.register(
                observeDescriptor("plugin-late"),
                List.of(new AllSixEditorHooksPlugin("late", lateEvents, lateStartupLatch)),
                logger(),
                lateScope,
                broker,
                lateOwner.key());
        lateOwner.activate();
        assertTrue(lateStartupLatch.await(2, TimeUnit.SECONDS));

        // Exit callbacks must execute synchronously on the calling thread and strictly once.
        final EditorLifecycleCoordinator.ExitInvocation exitInvocation = editor.beginExit("5.3.02");
        assertEquals(
                List.of("eager:beforeStartup", "eager:onStarted", "eager:afterStartup", "eager:beforeExit"),
                eagerEvents);
        assertEquals(
                List.of("late:beforeStartup", "late:onStarted", "late:afterStartup", "late:beforeExit"), lateEvents);

        editor.completeExit(exitInvocation, true, null);
        assertEquals(
                List.of(
                        "eager:beforeStartup",
                        "eager:onStarted",
                        "eager:afterStartup",
                        "eager:beforeExit",
                        "eager:onExiting",
                        "eager:afterExit"),
                eagerEvents);
        assertEquals(
                List.of(
                        "late:beforeStartup",
                        "late:onStarted",
                        "late:afterStartup",
                        "late:beforeExit",
                        "late:onExiting",
                        "late:afterExit"),
                lateEvents);

        eagerScope.close();
        lateScope.close();
        editor.close();
        scheduler.shutdown();
    }

    @Test
    void allSevenLifecycleCoordinatorsSkipLegacyRegistrationTraversalWhenBrokerIsAttached() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final AtomicInteger legacyInvocations = new AtomicInteger();

        // 1. EditorLifecycleCoordinator
        final EditorLifecycleCoordinator editor = new EditorLifecycleCoordinator();
        editor.attachEventBroker(broker);
        editor.register(new EditorLifecycleCoordinator.PluginHooks(
                observeDescriptor("legacy-editor"),
                List.of(new EditorLifecycleHooks() {
                    @Override
                    public void onEditorStarted(final EditorLifecycleSnapshot snapshot) {
                        legacyInvocations.incrementAndGet();
                    }

                    @Override
                    public void beforeEditorExit(final EditorLifecycleSnapshot snapshot) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                logger(),
                true));
        editor.publishStartup("5.3.02");
        final var exit = editor.beginExit("5.3.02");
        editor.completeExit(exit, true, null);
        editor.close();

        // 2. ProjectFileLifecycleCoordinator
        final ProjectFileLifecycleCoordinator projectFiles = new ProjectFileLifecycleCoordinator();
        projectFiles.attachEventBroker(broker);
        projectFiles.register(new ProjectFileLifecycleCoordinator.PluginHooks(
                observeDescriptor("legacy-file"),
                List.of(new ModelFileHooks() {
                    @Override
                    public void beforeOpenModel(final ProjectFileOperation operation) {
                        legacyInvocations.incrementAndGet();
                    }

                    @Override
                    public void afterOpenModel(final ProjectFileOperationResult result) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                List.of(),
                logger(),
                true));
        final var fileInvocation = projectFiles.begin(new ProjectFileOperation(
                ProjectContentKind.MODEL, ProjectFileOperationType.OPEN, Optional.of("m1"), "Model", Optional.empty()));
        projectFiles.complete(
                fileInvocation,
                new ProjectContentSnapshot(
                        "m1", "Model", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of()),
                true,
                null);
        projectFiles.close();

        // 3. ParameterLifecycleCoordinator
        final ParameterLifecycleCoordinator parameters = new ParameterLifecycleCoordinator();
        parameters.attachEventBroker(broker);
        parameters.register(new ParameterLifecycleCoordinator.PluginHooks(
                allPermissionsDescriptor("legacy-param"),
                List.of(new ParameterHooks() {
                    @Override
                    public float beforeSetParameterValue(final Parameter parameter, final float value) {
                        legacyInvocations.incrementAndGet();
                        return value;
                    }

                    @Override
                    public void afterSetParameterValue(final Parameter parameter, final float value) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                logger()));
        final AtomicReference<Float> paramVal = new AtomicReference<>(0.0F);
        final Parameter parameter = stubProxy(Parameter.class, paramVal);
        parameters.setValue(parameter, 1.0F, paramVal::set);
        parameters.close();

        // 4. PartLifecycleCoordinator
        final PartLifecycleCoordinator parts = new PartLifecycleCoordinator();
        parts.attachEventBroker(broker);
        parts.register(new PartLifecycleCoordinator.PluginHooks(
                allPermissionsDescriptor("legacy-part"),
                List.of(new PartHooks() {
                    @Override
                    public float beforeSetPartOpacity(final Part part, final float opacity) {
                        legacyInvocations.incrementAndGet();
                        return opacity;
                    }

                    @Override
                    public void afterSetPartOpacity(final Part part, final float opacity) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                logger()));
        final AtomicReference<Float> partOpacity = new AtomicReference<>(1.0F);
        final Part part = stubProxy(Part.class, partOpacity);
        parts.setOpacity(part, 0.5F, partOpacity::set);
        parts.close();

        // 5. DrawableLifecycleCoordinator
        final DrawableLifecycleCoordinator drawables = new DrawableLifecycleCoordinator();
        drawables.attachEventBroker(broker);
        drawables.register(new DrawableLifecycleCoordinator.PluginHooks(
                allPermissionsDescriptor("legacy-drawable"),
                List.of(new DrawableHooks() {
                    @Override
                    public float beforeSetDrawableOpacity(final Drawable drawable, final float opacity) {
                        legacyInvocations.incrementAndGet();
                        return opacity;
                    }
                }),
                logger()));
        final AtomicReference<Float> drawableOpacity = new AtomicReference<>(1.0F);
        final Drawable drawable = stubProxy(Drawable.class, drawableOpacity);
        drawables.setOpacity(drawable, 0.5F, drawableOpacity::set);
        drawables.close();

        // 6. DeformerLifecycleCoordinator
        final DeformerLifecycleCoordinator deformers = new DeformerLifecycleCoordinator();
        deformers.attachEventBroker(broker);
        deformers.register(new DeformerLifecycleCoordinator.PluginHooks(
                allPermissionsDescriptor("legacy-deformer"),
                List.of(new DeformerHooks() {
                    @Override
                    public float beforeSetDeformerOpacity(final Deformer deformer, final float opacity) {
                        legacyInvocations.incrementAndGet();
                        return opacity;
                    }
                }),
                logger()));
        final AtomicReference<Float> deformerOpacity = new AtomicReference<>(1.0F);
        final Deformer deformer = stubProxy(Deformer.class, deformerOpacity);
        deformers.setOpacity(deformer, 0.5F, deformerOpacity::set);
        deformers.close();

        // 7. SemanticOperationLifecycleCoordinator
        final SemanticOperationLifecycleCoordinator semantics = new SemanticOperationLifecycleCoordinator();
        semantics.attachEventBroker(broker);
        semantics.register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                observeDescriptor("legacy-semantic"),
                List.of(new SemanticOperationHooks() {
                    @Override
                    public void beforeCubismOperation(final CubismOperationEvent event) {
                        legacyInvocations.incrementAndGet();
                    }

                    @Override
                    public void afterCubismOperation(final CubismOperationEvent event) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                logger()));
        semantics.runConfirmed(
                CubismOperation.UPDATE_MODEL, CubismOperationOrigin.TURBOISM_API, Optional.of("param-1"), () -> {});
        semantics.close();

        assertEquals(
                0, legacyInvocations.get(), "No legacy registration should run when RuntimeEventBroker is attached");
    }

    @Test
    void allEightSdkHookInterfacesAreDeprecatedWithoutRemoval() {
        final List<Class<?>> hookInterfaces = List.of(
                AnimationFileHooks.class,
                DeformerHooks.class,
                DrawableHooks.class,
                EditorLifecycleHooks.class,
                ModelFileHooks.class,
                ParameterHooks.class,
                PartHooks.class,
                SemanticOperationHooks.class);

        for (final Class<?> hookInterface : hookInterfaces) {
            final Deprecated annotation = hookInterface.getAnnotation(Deprecated.class);
            assertNotNull(annotation, hookInterface.getSimpleName() + " must be annotated with @Deprecated");
            assertFalse(annotation.forRemoval(), hookInterface.getSimpleName() + " must keep forRemoval = false");
        }
    }

    private static final class AllSixEditorHooksPlugin implements TurboismPlugin, EditorLifecycleHooks {
        private final String prefix;
        private final List<String> events;
        private final CountDownLatch startupLatch;

        private AllSixEditorHooksPlugin(
                final String prefix, final List<String> events, final CountDownLatch startupLatch) {
            this.prefix = prefix;
            this.events = events;
            this.startupLatch = startupLatch;
        }

        @Override
        public void beforeEditorStartup(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":beforeStartup");
            startupLatch.countDown();
        }

        @Override
        public void onEditorStarted(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":onStarted");
            startupLatch.countDown();
        }

        @Override
        public void afterEditorStartup(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":afterStartup");
            startupLatch.countDown();
        }

        @Override
        public void beforeEditorExit(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":beforeExit");
        }

        @Override
        public void onEditorExiting(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":onExiting");
        }

        @Override
        public void afterEditorExit(final EditorExitResult result) {
            events.add(prefix + ":afterExit");
        }
    }

    private static <T> T stubProxy(final Class<T> type, final AtomicReference<Float> scalarValue) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            final String name = method.getName();
            if (name.equals("getValue") || name.equals("getOpacity") || name.equals("opacity")) {
                return scalarValue.get();
            }
            final Class<?> returnType = method.getReturnType();
            if (returnType == String.class) {
                return type.getSimpleName() + "-1";
            }
            if (returnType == float.class) {
                return 0.0F;
            }
            if (returnType == double.class) {
                return 0.0D;
            }
            if (returnType == int.class) {
                return 0;
            }
            if (returnType == long.class) {
                return 0L;
            }
            if (returnType == byte.class) {
                return (byte) 0;
            }
            if (returnType == short.class) {
                return (short) 0;
            }
            if (returnType == boolean.class) {
                return false;
            }
            if (returnType == int[].class) {
                return new int[0];
            }
            if (returnType == float[].class) {
                return new float[0];
            }
            if (returnType == Optional.class) {
                return Optional.empty();
            }
            if (returnType == List.class) {
                return List.of();
            }
            return null;
        }));
    }

    private static PluginDescriptor observeDescriptor(final String id) {
        return Stubs.descriptorBuilder(id)
                .permissions(List.of(Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)))
                .build();
    }

    private static PluginDescriptor allPermissionsDescriptor(final String id) {
        return Stubs.descriptorBuilder(id)
                .permissions(List.of(
                        Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE),
                        Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT)))
                .build();
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }

    private static RuntimeScheduler scheduler() {
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 8, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
    }
}
