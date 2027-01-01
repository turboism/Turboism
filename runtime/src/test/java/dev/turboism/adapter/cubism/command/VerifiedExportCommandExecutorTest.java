package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.EditorCommandExportVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedExportCommandExecutorTest {

    @TempDir
    Path tempDir;

    @Test
    void directPngAndPsdExportsHonorBeforeVetoAndPublishFourPhasesWhenAllowed() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final FakeExportHost host = new FakeExportHost();
            final VerifiedExportCommandExecutor executor = host.executor(coordinator);

            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicBoolean veto = new AtomicBoolean(true);
            final AtomicReferenceLatch settled = new AtomicReferenceLatch();
            final var vetoOwner = broker.pluginOwner("test.veto");
            final var obsOwner = broker.pluginOwner("test.obs");

            broker.subscribe(vetoOwner, ExportLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto:" + e.descriptor().kind() + ":"
                        + e.descriptor().targetName().orElse(""));
                if (veto.get()) {
                    e.cancel("blocked-by-test");
                }
            });
            broker.subscribe(obsOwner, ExportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(obsOwner, ExportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(obsOwner, ExportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                settled.countDown();
            });

            final Path pngTarget = tempDir.resolve("character.png");
            final Path psdTarget = tempDir.resolve("character.psd");
            final EditorExportModelAsPngRequest pngRequest = new EditorExportModelAsPngRequest(
                    writeHandle("character.png"), EditorOverwritePolicy.REPLACE_EXISTING, 512, 512);
            final EditorExportModelAsPsdRequest psdRequest = new EditorExportModelAsPsdRequest(
                    writeHandle("character.psd"), EditorOverwritePolicy.REPLACE_EXISTING, 512, 512);

            // 1. Vetoed PNG & PSD must return REJECTED without rendering or writing.
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    executor.execute(pngRequest, pngTarget).status());
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    executor.execute(psdRequest, psdTarget).status());
            assertEquals(0, host.pngWriteCalls.get());
            assertEquals(0, host.psdWriteCalls.get());
            assertEquals(List.of("BeforeVeto:MODEL_PNG:character.png", "BeforeVeto:MODEL_PSD:character.psd"), phases);

            // 2. Allowed PNG publishes all four phases.
            phases.clear();
            veto.set(false);
            settled.reset();
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    executor.execute(pngRequest, pngTarget).status());
            assertTrue(settled.await());
            assertEquals(1, host.pngWriteCalls.get());
            assertEquals(pngTarget.toFile(), host.lastPngTarget.get());
            assertEquals(List.of("BeforeVeto:MODEL_PNG:character.png", "Before", "On", "After:true"), phases);

            // 3. Allowed PSD publishes all four phases.
            phases.clear();
            settled.reset();
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    executor.execute(psdRequest, psdTarget).status());
            assertTrue(settled.await());
            assertEquals(1, host.psdWriteCalls.get());
            assertEquals(List.of("BeforeVeto:MODEL_PSD:character.psd", "Before", "On", "After:true"), phases);

            // 4. Inside an already-active outer export scope, executor does not double-publish.
            phases.clear();
            final EditorCommandResult nested =
                    coordinator.runWithinActiveScope(() -> executor.execute(pngRequest, pngTarget));
            assertEquals(EditorCommandResult.Status.EXECUTED, nested.status());
            assertEquals(2, host.pngWriteCalls.get());
            assertTrue(phases.isEmpty(), "nested execution inside active scope must not double-publish");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void pngAndPsdExportsForwardBackgroundColorAndDefaultToTransparent() {
        final FakeExportHost host = new FakeExportHost();
        final VerifiedExportCommandExecutor executor = host.executor(null);

        final Path pngDefaultTarget = tempDir.resolve("default.png");
        final Path psdDefaultTarget = tempDir.resolve("default.psd");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                executor.execute(
                                new EditorExportModelAsPngRequest(
                                        writeHandle("default.png"), EditorOverwritePolicy.REPLACE_EXISTING, 256, 256),
                                pngDefaultTarget)
                        .status());
        final FakeExportHost.FakeColor pngDefaultColor = (FakeExportHost.FakeColor) host.lastPngBackground.get();
        assertEquals(0.0f, pngDefaultColor.r);
        assertEquals(0.0f, pngDefaultColor.g);
        assertEquals(0.0f, pngDefaultColor.b);
        assertEquals(0.0f, pngDefaultColor.a);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                executor.execute(
                                new EditorExportModelAsPsdRequest(
                                        writeHandle("default.psd"), EditorOverwritePolicy.REPLACE_EXISTING, 256, 256),
                                psdDefaultTarget)
                        .status());
        final FakeExportHost.FakeColor psdDefaultColor = (FakeExportHost.FakeColor) host.lastPsdBackground.get();
        assertEquals(0.0f, psdDefaultColor.r);
        assertEquals(0.0f, psdDefaultColor.g);
        assertEquals(0.0f, psdDefaultColor.b);
        assertEquals(0.0f, psdDefaultColor.a);

        final Color customPng = new Color(0.2f, 0.4f, 0.6f, 0.8f);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                executor.execute(
                                new EditorExportModelAsPngRequest(
                                        writeHandle("custom.png"),
                                        EditorOverwritePolicy.REPLACE_EXISTING,
                                        256,
                                        256,
                                        Optional.of(customPng)),
                                tempDir.resolve("custom.png"))
                        .status());
        final FakeExportHost.FakeColor pngCustomColor = (FakeExportHost.FakeColor) host.lastPngBackground.get();
        assertEquals(0.2f, pngCustomColor.r);
        assertEquals(0.4f, pngCustomColor.g);
        assertEquals(0.6f, pngCustomColor.b);
        assertEquals(0.8f, pngCustomColor.a);

        final Color customPsd = new Color(1.0f, 0.5f, 0.25f, 1.0f);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                executor.execute(
                                new EditorExportModelAsPsdRequest(
                                        writeHandle("custom.psd"),
                                        EditorOverwritePolicy.REPLACE_EXISTING,
                                        256,
                                        256,
                                        Optional.of(customPsd)),
                                tempDir.resolve("custom.psd"))
                        .status());
        final FakeExportHost.FakeColor psdCustomColor = (FakeExportHost.FakeColor) host.lastPsdBackground.get();
        assertEquals(1.0f, psdCustomColor.r);
        assertEquals(0.5f, psdCustomColor.g);
        assertEquals(0.25f, psdCustomColor.b);
        assertEquals(1.0f, psdCustomColor.a);
    }

    private static final class AtomicReferenceLatch {
        private volatile CountDownLatch latch = new CountDownLatch(1);

        void reset() {
            latch = new CountDownLatch(1);
        }

        void countDown() {
            latch.countDown();
        }

        boolean await() throws InterruptedException {
            return latch.await(2, TimeUnit.SECONDS);
        }
    }

    public static final class FakeExportHost {
        private static final String APP_ALIAS = "test.app.instance";
        static volatile FakeExportHost current;

        final AtomicInteger pngWriteCalls = new AtomicInteger();
        final AtomicReference<File> lastPngTarget = new AtomicReference<>();
        final AtomicReference<Object> lastPngBackground = new AtomicReference<>();
        final AtomicInteger psdWriteCalls = new AtomicInteger();
        final AtomicReference<Object> lastPsdBackground = new AtomicReference<>();
        final FakeApp app = new FakeApp();
        final FakeViewContext viewContext = new FakeViewContext();
        final FakeDocument document = new FakeDocument();
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeModel model = new FakeModel();
        final FakeParameterSet parameterSet = new FakeParameterSet();

        FakeExportHost() {
            current = this;
        }

        VerifiedExportCommandExecutor executor(final ExportLifecycleCoordinator coordinator) {
            final ClassLoader loader = FakeExportHost.class.getClassLoader();
            final String hostClass = FakeExportHost.class.getName();
            final String appClass = FakeApp.class.getName();
            final String viewClass = FakeViewContext.class.getName();
            final String docClass = FakeDocument.class.getName();
            final String srcClass = FakeModelSource.class.getName();
            final String modelClass = FakeModel.class.getName();
            final String paramClass = FakeParameterSet.class.getName();
            final String colorClass = FakeColor.class.getName();
            final String imgClass = FakeImage.class.getName();
            final String psdClass = FakePsd.class.getName();

            final VerifiedMemberResolver supportResolver = TestVerifiedResolvers.create(
                    "test.support",
                    Set.of("test.support.cap"),
                    List.of(
                            StaticSelector.staticMethod(
                                    APP_ALIAS, internal(hostClass), "appInstance", "()L" + internal(appClass) + ";", 0),
                            StaticSelector.method(
                                    Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                                    internal(appClass),
                                    "currentViewContext",
                                    "()L" + internal(viewClass) + ";"),
                            StaticSelector.classSelector(Aliases.CANVAS_MODELING_VIEW, internal(viewClass)),
                            StaticSelector.method(
                                    Aliases.CANVAS_MODELING_DOC,
                                    internal(viewClass),
                                    "document",
                                    "()L" + internal(docClass) + ";"),
                            StaticSelector.method(
                                    Aliases.CANVAS_MODEL_SOURCE,
                                    internal(docClass),
                                    "modelSource",
                                    "()L" + internal(srcClass) + ";")),
                    loader);

            final VerifiedMemberResolver exportResolver = TestVerifiedResolvers.create(
                    EditorCommandExportVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandExportVerificationManifest.CAPABILITY_ID),
                    List.of(
                            StaticSelector.method(
                                    Aliases.EXPORT_VIEW_MODEL,
                                    internal(viewClass),
                                    "model",
                                    "()L" + internal(modelClass) + ";"),
                            StaticSelector.method(
                                    Aliases.EXPORT_PARAMETER_SET,
                                    internal(modelClass),
                                    "parameterSet",
                                    "()L" + internal(paramClass) + ";"),
                            StaticSelector.constructor(Aliases.EXPORT_COLOR_CTOR, internal(colorClass), "(FFFF)V", 0),
                            StaticSelector.staticMethod(
                                    Aliases.EXPORT_RENDER_IMAGE,
                                    internal(hostClass),
                                    "renderImage",
                                    "(Ljava/lang/Object;Ljava/lang/Object;IILjava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)L"
                                            + internal(imgClass)
                                            + ";",
                                    0),
                            StaticSelector.method(
                                    Aliases.EXPORT_WRITE_IMAGE, internal(imgClass), "write", "(Ljava/io/File;)V"),
                            StaticSelector.method(
                                    Aliases.EXPORT_RENDER_PSD,
                                    internal(srcClass),
                                    "renderPsd",
                                    "(IILjava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)L"
                                            + internal(psdClass)
                                            + ";"),
                            StaticSelector.method(
                                    Aliases.EXPORT_WRITE_PSD, internal(psdClass), "write", "(Ljava/io/File;)V")),
                    loader);

            return new VerifiedExportCommandExecutor(
                    new VerifiedCommandSupport(supportResolver, APP_ALIAS), exportResolver, coordinator);
        }

        private static String internal(final String binaryName) {
            return binaryName.replace('.', '/');
        }

        public static FakeApp appInstance() {
            return current.app;
        }

        public static FakeImage renderImage(
                final Object modelSource,
                final Object viewContext,
                final int width,
                final int height,
                final Object parameterSet,
                final Object background,
                final Object unused1,
                final int flags,
                final Object unused2) {
            current.lastPngBackground.set(background);
            return new FakeImage();
        }

        public static final class FakeApp {
            public FakeViewContext currentViewContext() {
                return current.viewContext;
            }
        }

        public static final class FakeViewContext {
            public FakeDocument document() {
                return current.document;
            }

            public FakeModel model() {
                return current.model;
            }
        }

        public static final class FakeDocument {
            public FakeModelSource modelSource() {
                return current.modelSource;
            }
        }

        public static final class FakeModelSource {
            public FakePsd renderPsd(
                    final int width,
                    final int height,
                    final Object parameterSet,
                    final Object background,
                    final Object unused1,
                    final Object unused2) {
                current.lastPsdBackground.set(background);
                return new FakePsd();
            }
        }

        public static final class FakeModel {
            public FakeParameterSet parameterSet() {
                return current.parameterSet;
            }
        }

        public static final class FakeParameterSet {}

        public static final class FakeColor {
            final float r;
            final float g;
            final float b;
            final float a;

            public FakeColor(final float r, final float g, final float b, final float a) {
                this.r = r;
                this.g = g;
                this.b = b;
                this.a = a;
            }
        }

        public static final class FakeImage {
            public void write(final File target) {
                current.lastPngTarget.set(Objects.requireNonNull(target, "target"));
                current.pngWriteCalls.incrementAndGet();
            }
        }

        public static final class FakePsd {
            public void write(final File target) {
                current.psdWriteCalls.incrementAndGet();
            }
        }
    }

    private static UserFileHandle writeHandle(final String displayName) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "grant";
            }

            @Override
            public String displayName() {
                return displayName;
            }

            @Override
            public UserFileMode mode() {
                return UserFileMode.WRITE;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public boolean isBundleGrant() {
                return false;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }
}
