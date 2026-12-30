package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.EditorCommandExportVerificationManifest;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
            assertEquals(new FakeExportHost.FakeColor(0.0f, 0.0f, 0.0f, 0.0f), host.lastPngBackground.get());
            assertEquals(List.of("BeforeVeto:MODEL_PNG:character.png", "Before", "On", "After:true"), phases);

            // 3. Allowed PSD publishes all four phases.
            phases.clear();
            settled.reset();
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    executor.execute(psdRequest, psdTarget).status());
            assertTrue(settled.await());
            assertEquals(1, host.psdWriteCalls.get());
            assertEquals(new FakeExportHost.FakeColor(0.0f, 0.0f, 0.0f, 0.0f), host.lastPsdBackground.get());
            assertEquals(List.of("BeforeVeto:MODEL_PSD:character.psd", "Before", "On", "After:true"), phases);

            // 3b. Explicit backgroundColor propagates exact RGBA floats to host CColor for PNG and PSD.
            final Color pngBg = new Color(0.25f, 0.5f, 0.75f, 1.0f);
            final Color psdBg = new Color(1.0f, 0.2f, 0.4f, 0.8f);
            phases.clear();
            settled.reset();
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    executor.execute(
                                    new EditorExportModelAsPngRequest(
                                            writeHandle("character.png"),
                                            EditorOverwritePolicy.REPLACE_EXISTING,
                                            512,
                                            512,
                                            Optional.of(pngBg)),
                                    pngTarget)
                            .status());
            assertTrue(settled.await());
            assertEquals(new FakeExportHost.FakeColor(0.25f, 0.5f, 0.75f, 1.0f), host.lastPngBackground.get());
            phases.clear();
            settled.reset();
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    executor.execute(
                                    new EditorExportModelAsPsdRequest(
                                            writeHandle("character.psd"),
                                            EditorOverwritePolicy.REPLACE_EXISTING,
                                            512,
                                            512,
                                            Optional.of(psdBg)),
                                    psdTarget)
                            .status());
            assertTrue(settled.await());
            assertEquals(new FakeExportHost.FakeColor(1.0f, 0.2f, 0.4f, 0.8f), host.lastPsdBackground.get());

            // 4. Inside an already-active outer export scope, executor does not double-publish.
            phases.clear();
            final EditorCommandResult nested =
                    coordinator.runWithinActiveScope(() -> executor.execute(pngRequest, pngTarget));
            assertEquals(EditorCommandResult.Status.EXECUTED, nested.status());
            assertEquals(3, host.pngWriteCalls.get());
            assertTrue(phases.isEmpty(), "nested execution inside active scope must not double-publish");
        } finally {
            scheduler.shutdown();
        }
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
        final AtomicInteger psdWriteCalls = new AtomicInteger();
        final AtomicReference<FakeColor> lastPngBackground = new AtomicReference<>();
        final AtomicReference<FakeColor> lastPsdBackground = new AtomicReference<>();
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
            current.lastPngBackground.set((FakeColor) background);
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
                current.lastPsdBackground.set((FakeColor) background);
                return new FakePsd();
            }
        }

        public static final class FakeModel {
            public FakeParameterSet parameterSet() {
                return current.parameterSet;
            }
        }

        public static final class FakeParameterSet {}

        public record FakeColor(float r, float g, float b, float a) {}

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
