package dev.turboism.adapter.cubism.editor.model;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.optionalHostSymbol;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.optimization.HostArtifactTestLoader;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.PresetColor;
import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

public class NativeModelTemplateBridgeTest {

    @Test
    void unavailableHostAndInvalidInputsFailClosed() throws Exception {
        final NativeModelTemplateBridge bridge = unavailableBridge();
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(bridge.list().available());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.create(new ModelTemplateService.CreateRequest("../escape", "", "", false)));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.importTemplate(
                            new ModelTemplateService.ImportRequest("valid-name", "", "", new byte[0], null, false)));
            assertThrows(IllegalArgumentException.class, () -> bridge.delete("official:haru"));
            assertThrows(IllegalArgumentException.class, () -> bridge.delete("local:../escape"));
        });
    }

    @Test
    void createRejectsActiveAmbientAuthoringTransactionWithTypedRejection() throws Exception {
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
        final EditorAuthoringWriter writer = write -> {
            throw new AssertionError("create must not invoke authoringWriter");
        };
        final NativeModelTemplateBridge bridge =
                new NativeModelTemplateBridge(new ClassLoader(null) {}, writer, coordinator);
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final EditorAuthoringTransactionCoordinator.Binding binding =
                    new EditorAuthoringTransactionCoordinator.Binding(
                            "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
            coordinator.execute(binding, new AuthoringTransactionOptions("outer"), () -> {
                final Throwable ex = assertThrows(
                        EditorAmbientTransactionRejection.class,
                        () -> bridge.create(new ModelTemplateService.CreateRequest("valid_tpl", "", "", false)));
                thrown.set(ex);
                return "done";
            });
        });
        assertNotNull(thrown.get());
        assertInstanceOf(EditorAmbientTransactionRejection.class, thrown.get());
    }

    @Test
    void applyCanonicalizesIdBeforeVetoAndImportTemplateEmitsLifecycleEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.template.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<ModelTemplateLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoApply = new AtomicBoolean(true);
            final AtomicBoolean vetoImport = new AtomicBoolean(true);
            final AtomicBoolean vetoDelete = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(2);

            bus.subscribe(ModelTemplateLifecycleEvent.BeforeVeto.class, event -> {
                recorded.add(event);
                if (event.operation() == ModelTemplateLifecycleEvent.Operation.APPLY
                        && vetoApply.get()
                        && "local:hero".equals(event.templateId())) {
                    event.cancel("apply-hero-blocked");
                } else if (event.operation() == ModelTemplateLifecycleEvent.Operation.IMPORT && vetoImport.get()) {
                    event.cancel("import-blocked");
                } else if (event.operation() == ModelTemplateLifecycleEvent.Operation.DELETE && vetoDelete.get()) {
                    event.cancel("delete-blocked");
                }
            });
            bus.subscribe(ModelTemplateLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelTemplateLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelTemplateLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.countDown();
            });

            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
            final EditorAuthoringWriter writer = write -> {
                throw new AssertionError("authoringWriter must not be invoked");
            };
            final ModelTemplateLifecycleEvents events = new ModelTemplateLifecycleEvents();
            events.attachEventBroker(broker);
            final NativeModelTemplateBridge bridge =
                    new NativeModelTemplateBridge(new ClassLoader(null) {}, null, writer, coordinator, events);

            SwingUtilities.invokeAndWait(() -> {
                // 1. Unprefixed "hero" is canonicalized to "local:hero" BEFORE BeforeVeto so veto cannot be bypassed.
                final IllegalStateException applyVeto = assertThrows(
                        IllegalStateException.class,
                        () -> bridge.apply(new ModelTemplateService.ApplyRequest(
                                "hero",
                                List.of(),
                                List.of(),
                                false,
                                ModelTemplateService.IdMergeMode.OVERWRITE,
                                ModelTemplateService.MergeOptions.defaults())));
                assertTrue(applyVeto.getMessage().contains("apply-hero-blocked"));
                assertEquals(1, recorded.size());
                assertTrue(recorded.get(0) instanceof ModelTemplateLifecycleEvent.BeforeVeto);
                assertEquals("local:hero", recorded.get(0).templateId());
                recorded.clear();

                // 2. importTemplate emits BeforeVeto(IMPORT, "local:imported") and short-circuits on veto.
                final IllegalStateException importVeto = assertThrows(
                        IllegalStateException.class,
                        () -> bridge.importTemplate(new ModelTemplateService.ImportRequest(
                                "imported", "", "", new byte[] {1, 2, 3}, null, false)));
                assertTrue(importVeto.getMessage().contains("import-blocked"));
                assertEquals(1, recorded.size());
                assertEquals(
                        ModelTemplateLifecycleEvent.Operation.IMPORT,
                        recorded.get(0).operation());
                assertEquals("local:imported", recorded.get(0).templateId());
                recorded.clear();

                // 3. delete emits BeforeVeto(DELETE, "local:hero") and short-circuits on veto.
                final IllegalStateException deleteVeto =
                        assertThrows(IllegalStateException.class, () -> bridge.delete("hero"));
                assertTrue(deleteVeto.getMessage().contains("delete-blocked"));
                assertEquals(1, recorded.size());
                assertEquals(
                        ModelTemplateLifecycleEvent.Operation.DELETE,
                        recorded.get(0).operation());
                assertEquals("local:hero", recorded.get(0).templateId());
                recorded.clear();

                // 4. Unvetoed apply("hero") and importTemplate("imported") emit canonical IDs across Before and
                // After(false).
                vetoApply.set(false);
                vetoImport.set(false);
                assertThrows(
                        UnsupportedOperationException.class,
                        () -> bridge.apply(new ModelTemplateService.ApplyRequest(
                                "hero",
                                List.of(),
                                List.of(),
                                false,
                                ModelTemplateService.IdMergeMode.OVERWRITE,
                                ModelTemplateService.MergeOptions.defaults())));
                assertThrows(
                        UnsupportedOperationException.class,
                        () -> bridge.importTemplate(new ModelTemplateService.ImportRequest(
                                "imported", "", "", new byte[] {1, 2, 3}, null, false)));
            });

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "Expected 2 After lifecycle events");
            assertEquals(
                    0,
                    recorded.stream()
                            .filter(ModelTemplateLifecycleEvent.On.class::isInstance)
                            .count());
            final List<ModelTemplateLifecycleEvent.Before> befores = recorded.stream()
                    .filter(ModelTemplateLifecycleEvent.Before.class::isInstance)
                    .map(ModelTemplateLifecycleEvent.Before.class::cast)
                    .toList();
            final List<ModelTemplateLifecycleEvent.After> afters = recorded.stream()
                    .filter(ModelTemplateLifecycleEvent.After.class::isInstance)
                    .map(ModelTemplateLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(
                    List.of(
                            new ModelTemplateLifecycleEvent.Before(
                                    ModelTemplateLifecycleEvent.Operation.APPLY, "local:hero"),
                            new ModelTemplateLifecycleEvent.Before(
                                    ModelTemplateLifecycleEvent.Operation.IMPORT, "local:imported")),
                    befores);
            assertEquals(
                    List.of(
                            new ModelTemplateLifecycleEvent.After(
                                    ModelTemplateLifecycleEvent.Operation.APPLY, "local:hero", false),
                            new ModelTemplateLifecycleEvent.After(
                                    ModelTemplateLifecycleEvent.Operation.IMPORT, "local:imported", false)),
                    afters);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void reviewedArtifactsBuildMergeConfigWithAllOptionsAcross6ArgAnd7ArgVersions() throws Exception {
        final String root = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        assumeTrue(root != null);
        final Path archive = Path.of(root);
        final ModelTemplateService.MergeOptions sixArgOptions = new ModelTemplateService.MergeOptions(
                ModelTemplateService.NameMergeMode.RENAME,
                null,
                new ModelTemplateService.LabelColorMergeSetting(
                        ModelTemplateService.LabelColorMergeMode.USE_SPECIFIED,
                        new NativeLabelColor.Preset(PresetColor.RED)),
                new ModelTemplateService.LabelColorMergeSetting(
                        ModelTemplateService.LabelColorMergeMode.USE_ORIGINAL, new NativeLabelColor.Default()),
                new ModelTemplateService.LabelColorMergeSetting(
                        ModelTemplateService.LabelColorMergeMode.USE_SPECIFIED,
                        new NativeLabelColor.Custom(new UiColor(0.25f, 0.5f, 0.75f, 1.0f))),
                new ModelTemplateService.LabelColorMergeSetting(
                        ModelTemplateService.LabelColorMergeMode.USE_TEMPLATE, new NativeLabelColor.Default()));
        final ModelTemplateService.MergeOptions sevenArgOptions = new ModelTemplateService.MergeOptions(
                ModelTemplateService.NameMergeMode.RENAME,
                ModelTemplateService.NameMergeMode.SKIP,
                sixArgOptions.parameterGroupLabelColor(),
                sixArgOptions.partLabelColor(),
                sixArgOptions.deformerLabelColor(),
                sixArgOptions.artMeshLabelColor());

        for (String version : List.of("5.1.00", "5.1.01")) {
            final Path directory = archive.resolve(version);
            if (!Files.isDirectory(directory)) continue;
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final var api = NativeModelTemplateResolver.resolve(loader);
                final Object config = NativeModelTemplateResolver.buildMergeConfig(api, "ADD", sixArgOptions);
                final List<Object> values = instanceFieldValues(config);
                assertEquals(6, values.size(), version);
                assertEquals("ADD", ((Enum<?>) values.get(0)).name(), version);
                assertEquals("RENAME", ((Enum<?>) values.get(1)).name(), version);
                assertThrows(
                        UnsupportedOperationException.class,
                        () -> NativeModelTemplateResolver.buildMergeConfig(api, "ADD", sevenArgOptions),
                        version + " must fail closed when motionSyncNameMergeMode is requested on 6-arg host");
            }
        }

        for (String version : List.of("5.1.02", "5.2.00", "5.3.00", "5.3.05")) {
            final Path directory = archive.resolve(version);
            if (!Files.isDirectory(directory)) continue;
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final var api = NativeModelTemplateResolver.resolve(loader);
                final Object config = NativeModelTemplateResolver.buildMergeConfig(api, "ADD", sevenArgOptions);
                final List<Object> values = instanceFieldValues(config);
                assertEquals(7, values.size(), version);
                assertEquals("ADD", ((Enum<?>) values.get(0)).name(), version);
                assertEquals("RENAME", ((Enum<?>) values.get(1)).name(), version);
                assertEquals("SKIP", ((Enum<?>) values.get(2)).name(), version);
                assertNotNull(values.get(3), version);
                assertNotNull(values.get(4), version);
                assertNotNull(values.get(5), version);
                assertNotNull(values.get(6), version);
            }
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void reviewedCubism50ArtifactsResolveLegacyEngineAndGateDirectories() throws Exception {
        final String root = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        assumeTrue(root != null);
        final Path archive = Path.of(root);
        for (String version : List.of("5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06")) {
            final Path directory = archive.resolve(version);
            if (!Files.isDirectory(directory)) continue;
            assertTrue(NativeLegacyModelTemplateResolver.usesLegacyEngine(version), version);
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final var legacy = NativeLegacyModelTemplateResolver.resolveLegacy(loader, version);
                assertNotNull(legacy.modelCtor(), version);
                assertNotNull(legacy.modelCompanion(), version);
                assertNotNull(legacy.modelLoadMethod(), version);
                assertNotNull(legacy.modelSourceGetter(), version);
                assertNotNull(legacy.sessionCtor(), version);
                assertNotNull(legacy.sessionSetDst(), version);
                assertNotNull(legacy.sessionSetSrc(), version);
                assertNotNull(legacy.sessionSetFile(), version);
                assertNotNull(legacy.sessionInitPairing(), version);
                assertNotNull(legacy.sessionPairAdd(), version);
                assertNotNull(legacy.sessionPairClear(), version);
                assertNotNull(legacy.sessionPairMap(), version);
                assertNotNull(legacy.sessionUndoGroup(), version);
                assertNotNull(legacy.applyEngineSingleton(), version);
                assertNotNull(legacy.applyEngineMethod(), version);
                assertNotNull(legacy.groupUndoPlusAssign(), version);
                assertSame(legacy, NativeLegacyModelTemplateResolver.resolveLegacy(loader, version), version);
                assertThrows(
                        ClassNotFoundException.class,
                        () -> NativeModelTemplateResolver.resolveDirectories(loader, version),
                        version + " must fail closed for 5.1+ template library directories");
            }
        }
        assertFalse(NativeLegacyModelTemplateResolver.usesLegacyEngine("5.1.00"));
        assertFalse(NativeLegacyModelTemplateResolver.usesLegacyEngine("5.3.05"));
    }

    @Test
    @ReviewedCubismArtifactTest
    void reviewedArtifactsVerifyOffEdtTemplateModelFactoryThreadAffinity() throws Exception {
        final String root = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        assumeTrue(root != null);
        final Path archive = Path.of(root);
        final List<String> legacyVersions =
                List.of("5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06");
        final List<String> modernVersions = List.of(
                "5.1.00", "5.1.01", "5.1.02", "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01",
                "5.3.02", "5.3.03", "5.3.04", "5.3.05");
        int verifiedCount = 0;

        for (final String version : legacyVersions) {
            final Path directory = archive.resolve(version);
            if (!Files.isDirectory(directory)) {
                continue;
            }
            assertTrue(
                    NativeLegacyModelTemplateResolver.usesLegacyEngine(version),
                    version + " must be gated to legacy on-EDT template loading");
            verifiedCount++;
        }

        for (final String version : modernVersions) {
            final Path directory = archive.resolve(version);
            if (!Files.isDirectory(directory)) {
                continue;
            }
            assertFalse(NativeLegacyModelTemplateResolver.usesLegacyEngine(version), version);
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final var api = NativeModelTemplateResolver.resolve(loader, version);
                final Method factory = api.templateModelFactory();
                assertNotNull(factory, version + " templateModelFactory must resolve");
                final Class<?> templateModelClass = factory.getReturnType();
                final List<String> violations = new ArrayList<>();
                final Set<String> visited = new HashSet<>();
                inspectTemplateFactoryBytecode(
                        loader,
                        Type.getInternalName(factory.getDeclaringClass()),
                        factory.getName(),
                        Type.getMethodDescriptor(factory),
                        visited,
                        violations);
                inspectAllConstructorsBytecode(loader, Type.getInternalName(templateModelClass), visited, violations);
                assertTrue(
                        violations.isEmpty(),
                        version + " templateModelFactory off-EDT thread-affinity violations: " + violations);
            }
            verifiedCount++;
        }

        assertEquals(21, verifiedCount, "Expected all 21 reviewed Cubism 5.0.00-5.3.05 artifacts to be verified");
    }

    private static void inspectAllConstructorsBytecode(
            final ClassLoader loader,
            final String ownerInternalName,
            final Set<String> visited,
            final List<String> violations)
            throws Exception {
        final byte[] bytes = readClassBytes(loader, ownerInternalName);
        if (bytes == null) {
            violations.add("Missing class bytes for " + ownerInternalName);
            return;
        }
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if ("<init>".equals(name)) {
                                    final String key = ownerInternalName + "#" + name + descriptor;
                                    if (visited.add(key)) {
                                        return threadAffinityMethodVisitor(
                                                loader, ownerInternalName, name, descriptor, visited, violations);
                                    }
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void inspectTemplateFactoryBytecode(
            final ClassLoader loader,
            final String ownerInternalName,
            final String methodName,
            final String methodDescriptor,
            final Set<String> visited,
            final List<String> violations)
            throws Exception {
        final String key = ownerInternalName + "#" + methodName + methodDescriptor;
        if (!visited.add(key)) {
            return;
        }
        final byte[] bytes = readClassBytes(loader, ownerInternalName);
        if (bytes == null) {
            violations.add("Missing class bytes for " + ownerInternalName);
            return;
        }
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (methodName.equals(name) && methodDescriptor.equals(descriptor)) {
                                    return threadAffinityMethodVisitor(
                                            loader, ownerInternalName, name, descriptor, visited, violations);
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static MethodVisitor threadAffinityMethodVisitor(
            final ClassLoader loader,
            final String ownerInternalName,
            final String methodName,
            final String methodDescriptor,
            final Set<String> visited,
            final List<String> violations) {
        final String context = ownerInternalName + "#" + methodName + methodDescriptor;
        final String templatePkgPrefix = "com/live2d/cubism/doc/modeling/ui/template/";
        return new MethodVisitor(Opcodes.ASM9) {
            @Override
            public void visitMethodInsn(
                    final int opcode,
                    final String owner,
                    final String name,
                    final String descriptor,
                    final boolean isInterface) {
                checkForbiddenOwner(context, "call " + owner + "." + name + descriptor, owner, violations);
                if (owner.startsWith(templatePkgPrefix)) {
                    try {
                        inspectTemplateFactoryBytecode(loader, owner, name, descriptor, visited, violations);
                    } catch (Exception ex) {
                        violations.add(context + " failed to inspect " + owner + "." + name + ": " + ex.getMessage());
                    }
                }
            }

            @Override
            public void visitFieldInsn(final int opcode, final String owner, final String name, final String desc) {
                checkForbiddenOwner(context, "field " + owner + "." + name, owner, violations);
                if (opcode == Opcodes.PUTSTATIC) {
                    violations.add(context + " mutates static field " + owner + "." + name);
                }
            }

            @Override
            public void visitTypeInsn(final int opcode, final String type) {
                checkForbiddenOwner(context, "type " + type, type, violations);
            }
        };
    }

    private static void checkForbiddenOwner(
            final String context, final String detail, final String owner, final List<String> violations) {
        if (owner.startsWith("javax/swing/")
                || owner.startsWith("java/awt/")
                || owner.startsWith("com/jogamp/opengl/")
                || owner.equals("com/live2d/cubism/CEAppCtrl")
                || owner.startsWith("com/live2d/cubism/CEAppCtrl$")
                || owner.startsWith("com/live2d/cubism/view/")) {
            violations.add(context + " references EDT/UI/global-host symbol (" + detail + ")");
        }
    }

    private static byte[] readClassBytes(final ClassLoader loader, final String internalName) throws Exception {
        try (InputStream in = loader.getResourceAsStream(internalName + ".class")) {
            return in == null ? null : in.readAllBytes();
        }
    }

    @Test
    void legacyCubism50ApplyFileRunsEndToEndAndGatesLibraryOperations(@TempDir final Path tempDir) throws Exception {
        final Path templateFile = tempDir.resolve("legacy-rig.cmo3");
        Files.writeString(templateFile, "LEGACY-CMO3", StandardCharsets.UTF_8);
        try (URLClassLoader loader = compileFakeLegacy50Host(tempDir.resolve("fake-50-host"))) {
            final Class<?> groupUndoClass = Class.forName("com.live2d.undo.GroupUndo", true, loader);
            final Object fakeEditGroup = groupUndoClass.getDeclaredConstructor().newInstance();
            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
            final AtomicBoolean writerCalled = new AtomicBoolean(false);
            final EditorAuthoringWriter writer = write -> {
                writerCalled.set(true);
                final var contribution = write.contribution(() -> true);
                contribution.undoAdmission().admit(fakeEditGroup, write.label());
                contribution.mutation().run();
                assertTrue(contribution.applied().getAsBoolean(), "Postcondition must hold after legacy apply");
            };
            final NativeModelTemplateBridge bridge =
                    new NativeModelTemplateBridge(loader, "5.0.06", writer, coordinator);

            SwingUtilities.invokeAndWait(() -> {
                try {
                    // 1. applyFile succeeds on Cubism 5.0.06 via legacy apply engine + GroupUndo.plusAssign
                    final ModelTemplateService.ApplyResult result = bridge.applyFile(templateFile.toFile());
                    assertTrue(writerCalled.get(), "authoringWriter must be invoked for legacy applyFile");
                    assertEquals("legacy-rig.cmo3", result.templateId());
                    assertEquals(ModelTemplateService.IdMergeMode.OVERWRITE, result.idMergeMode());
                    assertEquals(
                            List.of(new ModelTemplateService.ArtMeshMapping("SrcMesh1", "DstMesh1")),
                            result.appliedMappings());
                    assertEquals(List.of("AddedDeformer1"), result.addedDeformerIds());
                    assertEquals(List.of("ParamAdded1"), result.addedParameterIds());
                    assertEquals(2, result.totalDeformerCount());
                    assertEquals(2, result.totalParameterCount());
                    final int attachedUndos =
                            (int) groupUndoClass.getField("attachedCount").get(fakeEditGroup);
                    assertEquals(1, attachedUndos, "session undo group must be attached to authoring edit group");

                    // 2. 5.1.00+ library / chooser / merge operations fail closed on Cubism 5.0.06
                    assertFalse(bridge.list().available());
                    assertThrows(
                            UnsupportedOperationException.class,
                            () -> bridge.create(new ModelTemplateService.CreateRequest("tpl", "", "", false)));
                    assertThrows(
                            UnsupportedOperationException.class,
                            () -> bridge.importTemplate(new ModelTemplateService.ImportRequest(
                                    "tpl", "", "", new byte[] {1}, null, false)));
                    assertThrows(UnsupportedOperationException.class, () -> bridge.delete("local:tpl"));
                    assertThrows(
                            UnsupportedOperationException.class,
                            () -> bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl", List.of())));
                    assertThrows(
                            UnsupportedOperationException.class,
                            () -> bridge.apply(new ModelTemplateService.ApplyRequest(
                                    "local:tpl",
                                    List.of(),
                                    List.of(),
                                    false,
                                    ModelTemplateService.IdMergeMode.OVERWRITE,
                                    ModelTemplateService.MergeOptions.defaults())));
                    assertThrows(
                            UnsupportedOperationException.class,
                            () -> bridge.exportTemplate(
                                    NativeModelTemplateBridge.ExportTarget.singleFile(tempDir.resolve("out.cmo3"))));
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
        }
    }

    private static URLClassLoader compileFakeLegacy50Host(final Path workDir) throws Exception {
        final Path srcDir = Files.createDirectories(workDir.resolve("src"));
        final Path classesDir = Files.createDirectories(workDir.resolve("classes"));
        final String instanceGetter = hostSymbol("instanceGetter");
        final String legacyModelFqcn =
                optionalHostSymbol("5.0.06", "legacyTemplateModel").orElseThrow();
        final String legacySessionFqcn =
                optionalHostSymbol("5.0.06", "legacyTemplateSession").orElseThrow();
        final String legacyApplyFqcn =
                optionalHostSymbol("5.0.06", "legacyTemplateApplyEngine").orElseThrow();
        final String setDstMethod =
                optionalHostSymbol("5.0.06", "legacyTemplateSessionSetDst").orElseThrow();
        final String setSrcMethod =
                optionalHostSymbol("5.0.06", "legacyTemplateSessionSetSrc").orElseThrow();
        final String initPairingMethod =
                optionalHostSymbol("5.0.06", "legacyTemplateSessionInitPairing").orElseThrow();
        final String clearPairsMethod =
                optionalHostSymbol("5.0.06", "legacyTemplateSessionClearPairs").orElseThrow();
        final String pairMapMethod =
                optionalHostSymbol("5.0.06", "legacyTemplateSessionPairMap").orElseThrow();
        final String plusAssignMethod = hostSymbol("nativeMeshMirrorReflectionOps.plusAssign");

        final int modelDot = legacyModelFqcn.lastIndexOf('.');
        final String templatePkg = legacyModelFqcn.substring(0, modelDot);
        final String modelSimple = legacyModelFqcn.substring(modelDot + 1);
        final String sessionSimple = legacySessionFqcn.substring(legacySessionFqcn.lastIndexOf('.') + 1);
        final String applySimple = legacyApplyFqcn.substring(legacyApplyFqcn.lastIndexOf('.') + 1);

        final List<Path> sources = List.of(
                writeSource(
                        srcDir,
                        "com.live2d.undo.ACUndoable",
                        "package com.live2d.undo;\n" + "public abstract class ACUndoable {}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.undo.GroupUndo",
                        "package com.live2d.undo;\n"
                                + "public final class GroupUndo extends ACUndoable {\n"
                                + "    public int attachedCount = 0;\n"
                                + "    public void " + plusAssignMethod + "(ACUndoable child) {\n"
                                + "        if (child != null) { attachedCount++; }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.type.CDrawableGuid",
                        "package com.live2d.type;\n"
                                + "import java.util.Objects;\n"
                                + "public final class CDrawableGuid {\n"
                                + "    private final String value;\n"
                                + "    public CDrawableGuid(String value) { this.value = value; }\n"
                                + "    @Override public boolean equals(Object o) {\n"
                                + "        return o instanceof CDrawableGuid other && Objects.equals(value, other.value);\n"
                                + "    }\n"
                                + "    @Override public int hashCode() { return Objects.hashCode(value); }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.pack.CECompletePack",
                        "package com.live2d.cubism.pack;\n" + "public final class CECompletePack {}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.model.CModelSource",
                        "package com.live2d.cubism.doc.model;\n"
                                + "import com.live2d.type.CDrawableGuid;\n"
                                + "import java.util.ArrayList;\n"
                                + "import java.util.List;\n"
                                + "public final class CModelSource {\n"
                                + "    public final List<Item> meshes = new ArrayList<>();\n"
                                + "    public final List<Item> deformers = new ArrayList<>();\n"
                                + "    public final List<Item> params = new ArrayList<>();\n"
                                + "    public static final class IdWrapper {\n"
                                + "        private final String id;\n"
                                + "        public IdWrapper(String id) { this.id = id; }\n"
                                + "        public String getIdString() { return id; }\n"
                                + "    }\n"
                                + "    public static final class Item {\n"
                                + "        private final CDrawableGuid guid;\n"
                                + "        private final IdWrapper id;\n"
                                + "        public Item(String guid, String id) {\n"
                                + "            this.guid = new CDrawableGuid(guid);\n"
                                + "            this.id = new IdWrapper(id);\n"
                                + "        }\n"
                                + "        public CDrawableGuid getGuid() { return guid; }\n"
                                + "        public IdWrapper getId() { return id; }\n"
                                + "    }\n"
                                + "    public Object getTextureManager() { return null; }\n"
                                + "    public List<Item> getAllArtMeshes() { return meshes; }\n"
                                + "    public List<Item> getAllDeformers() { return deformers; }\n"
                                + "    public List<Item> getAllParameters() { return params; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.model.CModel",
                        "package com.live2d.cubism.doc.model;\n"
                                + "public final class CModel {\n"
                                + "    private final CModelSource src;\n"
                                + "    public CModel(CModelSource src) { this.src = src; }\n"
                                + "    public CModelSource getSource() { return src; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.modeling.CModelingDocument",
                        "package com.live2d.cubism.doc.modeling;\n"
                                + "import com.live2d.cubism.doc.model.CModel;\n"
                                + "import com.live2d.cubism.doc.model.CModelSource;\n"
                                + "public final class CModelingDocument {\n"
                                + "    public final CModel model;\n"
                                + "    private final CModelingEditMode_Main mode = new CModelingEditMode_Main();\n"
                                + "    public CModelingDocument(CModelSource src) { this.model = new CModel(src); }\n"
                                + "    public CModel getModel() { return model; }\n"
                                + "    public CModelingEditMode_Main getCurrentEditMode() { return mode; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.modeling.CModelingEditMode_Main",
                        "package com.live2d.cubism.doc.modeling;\n"
                                + "public final class CModelingEditMode_Main {\n"
                                + "    public boolean isEditing() { return false; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.view.context.CEViewContext_ModelingView",
                        "package com.live2d.cubism.view.context;\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingDocument;\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingEditMode_Main;\n"
                                + "public final class CEViewContext_ModelingView {\n"
                                + "    private final CModelingDocument doc;\n"
                                + "    private final CModelingEditMode_Main mode = new CModelingEditMode_Main();\n"
                                + "    public CEViewContext_ModelingView(CModelingDocument doc) { this.doc = doc; }\n"
                                + "    public CModelingDocument getDoc() { return doc; }\n"
                                + "    public com.live2d.cubism.doc.model.CModel getModel() { return doc.getModel(); }\n"
                                + "    public CModelingEditMode_Main getCurrentEditMode() { return mode; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.CEAppCtrl",
                        "package com.live2d.cubism;\n"
                                + "import com.live2d.cubism.doc.model.CModelSource;\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingDocument;\n"
                                + "import com.live2d.cubism.pack.CECompletePack;\n"
                                + "import com.live2d.cubism.view.context.CEViewContext_ModelingView;\n"
                                + "public final class CEAppCtrl {\n"
                                + "    public static final Companion Companion = new Companion();\n"
                                + "    private static final CEAppCtrl INSTANCE = new CEAppCtrl();\n"
                                + "    private final CModelSource dstSource = new CModelSource();\n"
                                + "    private final CModelingDocument doc = new CModelingDocument(dstSource);\n"
                                + "    private final CEViewContext_ModelingView view = new CEViewContext_ModelingView(doc);\n"
                                + "    private final CECompletePack completePack = new CECompletePack();\n"
                                + "    public CEAppCtrl() {\n"
                                + "        dstSource.meshes.add(new CModelSource.Item(\"dst-g1\", \"DstMesh1\"));\n"
                                + "        dstSource.deformers.add(new CModelSource.Item(\"def-0\", \"ExistingDeformer\"));\n"
                                + "        dstSource.params.add(new CModelSource.Item(\"par-0\", \"ParamExisting\"));\n"
                                + "    }\n"
                                + "    public static final class Companion {\n"
                                + "        public CEAppCtrl " + instanceGetter + "() { return INSTANCE; }\n"
                                + "    }\n"
                                + "    public Object getCurrentViewContext() { return view; }\n"
                                + "    public Object getCurrentEditMode() { return view.getCurrentEditMode(); }\n"
                                + "    public CECompletePack getCompletePack() { return completePack; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        legacyModelFqcn,
                        "package " + templatePkg + ";\n"
                                + "import com.live2d.cubism.doc.model.CModel;\n"
                                + "import com.live2d.cubism.doc.model.CModelSource;\n"
                                + "import java.io.File;\n"
                                + "public final class " + modelSimple + " {\n"
                                + "    public static volatile int LEGACY_LOAD_COUNT = 0;\n"
                                + "    public static volatile boolean LEGACY_LOAD_ON_EDT = false;\n"
                                + "    public static final a a = new a();\n"
                                + "    private final CModelSource source;\n"
                                + "    public " + modelSimple
                                + "(CModelSource src, CModel model, String label, int size) {\n"
                                + "        this.source = src;\n"
                                + "    }\n"
                                + "    public CModelSource a() { return source; }\n"
                                + "    public static final class a {\n"
                                + "        public " + modelSimple + " a(File file, String label, int size) {\n"
                                + "            LEGACY_LOAD_COUNT++;\n"
                                + "            LEGACY_LOAD_ON_EDT = javax.swing.SwingUtilities.isEventDispatchThread();\n"
                                + "            CModelSource src = new CModelSource();\n"
                                + "            src.meshes.add(new CModelSource.Item(\"src-g1\", \"SrcMesh1\"));\n"
                                + "            return new " + modelSimple + "(src, null, label, size);\n"
                                + "        }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        legacySessionFqcn,
                        "package " + templatePkg + ";\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingDocument;\n"
                                + "import com.live2d.cubism.pack.CECompletePack;\n"
                                + "import com.live2d.type.CDrawableGuid;\n"
                                + "import com.live2d.undo.GroupUndo;\n"
                                + "import java.io.File;\n"
                                + "import java.util.HashMap;\n"
                                + "public final class " + sessionSimple + " {\n"
                                + "    public " + modelSimple + " dst;\n"
                                + "    public " + modelSimple + " src;\n"
                                + "    public File file;\n"
                                + "    public final HashMap<CDrawableGuid, CDrawableGuid> pairs = new HashMap<>();\n"
                                + "    public GroupUndo undoGroup;\n"
                                + "    public " + sessionSimple + "(CECompletePack pack, CModelingDocument doc) {}\n"
                                + "    public void " + setDstMethod + "(" + modelSimple + " m) { this.dst = m; }\n"
                                + "    public void " + setSrcMethod + "(" + modelSimple + " m) { this.src = m; }\n"
                                + "    public void a(File f) { this.file = f; }\n"
                                + "    public void " + initPairingMethod + "() {\n"
                                + "        pairs.put(new CDrawableGuid(\"dst-g1\"), new CDrawableGuid(\"src-g1\"));\n"
                                + "    }\n"
                                + "    public void a(CDrawableGuid dstGuid, CDrawableGuid srcGuid) { pairs.put(dstGuid, srcGuid); }\n"
                                + "    public void " + clearPairsMethod + "() { pairs.clear(); }\n"
                                + "    public HashMap<CDrawableGuid, CDrawableGuid> " + pairMapMethod
                                + "() { return pairs; }\n"
                                + "    public GroupUndo H() { return undoGroup; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        legacyApplyFqcn,
                        "package " + templatePkg + ";\n"
                                + "import com.live2d.cubism.doc.model.CModelSource;\n"
                                + "import com.live2d.undo.GroupUndo;\n"
                                + "public final class " + applySimple + " {\n"
                                + "    public static final " + applySimple + " a = new " + applySimple + "();\n"
                                + "    public void a(" + sessionSimple + " session) {\n"
                                + "        session.dst.a().deformers.add(new CModelSource.Item(\"def-1\", \"AddedDeformer1\"));\n"
                                + "        session.dst.a().params.add(new CModelSource.Item(\"par-1\", \"ParamAdded1\"));\n"
                                + "        session.undoGroup = new GroupUndo();\n"
                                + "    }\n"
                                + "}\n"));

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available for fake host compilation");
        final List<String> args = new java.util.ArrayList<>();
        args.add("-d");
        args.add(classesDir.toString());
        for (Path src : sources) {
            args.add(src.toString());
        }
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)));
        return new URLClassLoader(new URL[] {classesDir.toUri().toURL()}, null);
    }

    @Test
    void exportTemplateSingleFileBundleFailuresAndStateChecks(@TempDir final Path tempDir) throws Exception {
        final Path outDir = Files.createDirectories(tempDir.resolve("exports"));
        final Path bundleDir = Files.createDirectories(tempDir.resolve("bundle"));
        try (URLClassLoader loader = compileFakeExportHost(tempDir.resolve("fake-host"))) {
            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
            final EditorAuthoringWriter writer = write -> {
                throw new AssertionError("exportTemplate must not invoke authoringWriter");
            };
            final NativeModelTemplateBridge bridge =
                    new NativeModelTemplateBridge(loader, "5.3.05", writer, coordinator);

            final Class<?> appClass = Class.forName("com.live2d.cubism.CEAppCtrl", true, loader);
            final Field modeField = appClass.getField("SAVE_MODE");
            final Field thumbModeField = appClass.getField("THUMB_MODE");
            final Field editingField = appClass.getField("IS_EDITING");
            final Field hasViewField = appClass.getField("HAS_VIEW");

            // Off-EDT call now succeeds via staged off-EDT pipeline
            assertFalse(SwingUtilities.isEventDispatchThread());
            final Path offEdtSingle = outDir.resolve("off-edt.cmo3");
            bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.singleFile(offEdtSingle));
            assertTrue(Files.isRegularFile(offEdtSingle));
            assertTrue(Files.size(offEdtSingle) > 0L);
            assertNoTempExportFiles(outDir);

            SwingUtilities.invokeAndWait(() -> {
                try {
                    // 1. Single-file export writes non-empty .cmo3 and no companion files
                    modeField.set(null, "SUCCESS");
                    thumbModeField.set(null, "SUCCESS");
                    editingField.setBoolean(null, false);
                    hasViewField.setBoolean(null, true);
                    final Path singleFile = outDir.resolve("solo.cmo3");
                    bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.singleFile(singleFile));
                    assertTrue(Files.isRegularFile(singleFile));
                    assertTrue(Files.size(singleFile) > 0L);
                    assertFalse(Files.exists(outDir.resolve("thumbnail.png")));
                    assertFalse(Files.exists(outDir.resolve("solo.json")));
                    assertNoTempExportFiles(outDir);

                    // 2. Bundle export writes .cmo3, thumbnail.png, and <name>.json
                    final Path bundleModel = bundleDir.resolve("hero.cmo3");
                    final Path bundleThumb = bundleDir.resolve("thumbnail.png");
                    final Path bundleMeta = bundleDir.resolve("hero.json");
                    bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.bundle(
                            bundleModel, "hero", bundleThumb, bundleMeta));
                    assertTrue(Files.isRegularFile(bundleModel));
                    assertTrue(Files.size(bundleModel) > 0L);
                    assertTrue(Files.isRegularFile(bundleThumb));
                    assertTrue(Files.size(bundleThumb) > 0L);
                    assertTrue(Files.isRegularFile(bundleMeta));
                    final String metaJson = Files.readString(bundleMeta, StandardCharsets.UTF_8);
                    assertTrue(metaJson.contains("\"Name\":\"hero\""));
                    assertTrue(metaJson.contains("\"BaseModel\":\"hero.cmo3\""));
                    assertTrue(metaJson.contains("\"Thumbnail\":\"thumbnail.png\""));
                    assertNoTempExportFiles(bundleDir);

                    // 2b. Bundle re-export when thumbnail rendering fails deletes stale prior thumbnail.png
                    thumbModeField.set(null, "FAIL");
                    bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.bundle(
                            bundleModel, "hero", bundleThumb, bundleMeta));
                    assertTrue(Files.isRegularFile(bundleModel));
                    assertFalse(Files.exists(bundleThumb), "Stale thumbnail.png must be removed when render fails");
                    final String updatedMetaJson = Files.readString(bundleMeta, StandardCharsets.UTF_8);
                    assertTrue(updatedMetaJson.contains("\"Thumbnail\":\"\""));
                    assertNoTempExportFiles(bundleDir);
                    thumbModeField.set(null, "SUCCESS");

                    // 3. saveModel returning false throws UncheckedIOException and leaves no partial/temp files
                    modeField.set(null, "RETURN_FALSE");
                    final Path falseFile = outDir.resolve("false.cmo3");
                    assertThrows(
                            UncheckedIOException.class,
                            () -> bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.singleFile(falseFile)));
                    assertFalse(Files.exists(falseFile));
                    assertNoTempExportFiles(outDir);

                    // 4. saveModel writing 0 bytes throws UncheckedIOException and preserves existing target
                    modeField.set(null, "EMPTY_FILE");
                    final Path existingFile = outDir.resolve("existing.cmo3");
                    Files.writeString(existingFile, "ORIGINAL-CMO3", StandardCharsets.UTF_8);
                    assertThrows(
                            UncheckedIOException.class,
                            () -> bridge.exportTemplate(
                                    NativeModelTemplateBridge.ExportTarget.singleFile(existingFile)));
                    assertEquals("ORIGINAL-CMO3", Files.readString(existingFile, StandardCharsets.UTF_8));
                    assertNoTempExportFiles(outDir);

                    // 4b. saveModel writing partial bytes before failing preserves existing target and cleans temp
                    modeField.set(null, "PARTIAL_THEN_IO_EXCEPTION");
                    assertThrows(
                            UncheckedIOException.class,
                            () -> bridge.exportTemplate(
                                    NativeModelTemplateBridge.ExportTarget.singleFile(existingFile)));
                    assertEquals("ORIGINAL-CMO3", Files.readString(existingFile, StandardCharsets.UTF_8));
                    assertNoTempExportFiles(outDir);

                    // 5. saveModel throwing RuntimeException, checked IOException, or non-IO checked Exception
                    //    all map to UncheckedIOException (FAILED), never UnsupportedOperationException (UNAVAILABLE)
                    modeField.set(null, "THROW");
                    assertThrows(
                            UncheckedIOException.class,
                            () -> bridge.exportTemplate(
                                    NativeModelTemplateBridge.ExportTarget.singleFile(outDir.resolve("throw.cmo3"))));
                    modeField.set(null, "THROW_IO_EXCEPTION");
                    assertThrows(
                            UncheckedIOException.class,
                            () -> bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.singleFile(
                                    outDir.resolve("io-throw.cmo3"))));
                    modeField.set(null, "THROW_CHECKED_EXCEPTION");
                    assertThrows(
                            UncheckedIOException.class,
                            () -> bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.singleFile(
                                    outDir.resolve("checked-throw.cmo3"))));
                    assertNoTempExportFiles(outDir);

                    // 5b. Failed bundle save preserves existing bundle files intact
                    Files.writeString(bundleModel, "PREV-MODEL", StandardCharsets.UTF_8);
                    Files.writeString(bundleThumb, "PREV-THUMB", StandardCharsets.UTF_8);
                    Files.writeString(bundleMeta, "PREV-META", StandardCharsets.UTF_8);
                    modeField.set(null, "PARTIAL_THEN_IO_EXCEPTION");
                    assertThrows(
                            UncheckedIOException.class,
                            () -> bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.bundle(
                                    bundleModel, "hero", bundleThumb, bundleMeta)));
                    assertEquals("PREV-MODEL", Files.readString(bundleModel, StandardCharsets.UTF_8));
                    assertEquals("PREV-THUMB", Files.readString(bundleThumb, StandardCharsets.UTF_8));
                    assertEquals("PREV-META", Files.readString(bundleMeta, StandardCharsets.UTF_8));
                    assertNoTempExportFiles(bundleDir);

                    // 6. Active Undo/edit mode throws IllegalStateException
                    modeField.set(null, "SUCCESS");
                    editingField.setBoolean(null, true);
                    assertThrows(
                            IllegalStateException.class,
                            () -> bridge.exportTemplate(
                                    NativeModelTemplateBridge.ExportTarget.singleFile(outDir.resolve("busy.cmo3"))));
                    editingField.setBoolean(null, false);

                    // 7. Missing active modeling view throws IllegalStateException
                    hasViewField.setBoolean(null, false);
                    assertThrows(
                            IllegalStateException.class,
                            () -> bridge.exportTemplate(
                                    NativeModelTemplateBridge.ExportTarget.singleFile(outDir.resolve("no-view.cmo3"))));
                    hasViewField.setBoolean(null, true);

                    // 8. Active ambient authoring transaction throws EditorAmbientTransactionRejection
                    final EditorAuthoringTransactionCoordinator.Binding binding =
                            new EditorAuthoringTransactionCoordinator.Binding(
                                    "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
                    coordinator.execute(binding, new AuthoringTransactionOptions("outer"), () -> {
                        assertThrows(
                                EditorAmbientTransactionRejection.class,
                                () -> bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.singleFile(
                                        outDir.resolve("ambient.cmo3"))));
                        return "done";
                    });

                    // 9. Cubism 5.0.06 (unsupported) and unavailable host throw UnsupportedOperationException
                    final NativeModelTemplateBridge v50Bridge =
                            new NativeModelTemplateBridge(loader, "5.0.06", writer, coordinator);
                    assertThrows(
                            UnsupportedOperationException.class,
                            () -> v50Bridge.exportTemplate(
                                    NativeModelTemplateBridge.ExportTarget.singleFile(outDir.resolve("v50.cmo3"))));
                    assertThrows(
                            UnsupportedOperationException.class,
                            () -> unavailableBridge()
                                    .exportTemplate(NativeModelTemplateBridge.ExportTarget.singleFile(
                                            outDir.resolve("unavail.cmo3"))));
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
        }
    }

    private static URLClassLoader compileFakeExportHost(final Path workDir) throws Exception {
        final Path srcDir = Files.createDirectories(workDir.resolve("src"));
        final Path classesDir = Files.createDirectories(workDir.resolve("classes"));
        final String instanceGetter = hostSymbol("instanceGetter");
        final String instanceField = hostSymbol("instanceField");
        final String localDirMethod = hostSymbol("localDirectoryMethod");
        final String chooserViewName =
                optionalHostSymbol("5.3.05", "chooserView").orElseThrow();
        final int lastDot = chooserViewName.lastIndexOf('.');
        final String chooserPkg = chooserViewName.substring(0, lastDot);
        final String chooserSimple = chooserViewName.substring(lastDot + 1);

        final List<Path> sources = List.of(
                writeSource(
                        srcDir,
                        "com.live2d.cubism.CEAppCtrl",
                        "package com.live2d.cubism;\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingEditMode_Main;\n"
                                + "import com.live2d.cubism.view.context.CEViewContext_ModelingView;\n"
                                + "public final class CEAppCtrl {\n"
                                + "    public static String SAVE_MODE = \"SUCCESS\";\n"
                                + "    public static String THUMB_MODE = \"SUCCESS\";\n"
                                + "    public static boolean IS_EDITING = false;\n"
                                + "    public static boolean HAS_VIEW = true;\n"
                                + "    public static final Companion Companion = new Companion();\n"
                                + "    private static final CEAppCtrl INSTANCE = new CEAppCtrl();\n"
                                + "    private final CEViewContext_ModelingView view = new CEViewContext_ModelingView();\n"
                                + "    private final CModelingEditMode_Main mode = new CModelingEditMode_Main();\n"
                                + "    public static final class Companion {\n"
                                + "        public CEAppCtrl " + instanceGetter + "() { return INSTANCE; }\n"
                                + "    }\n"
                                + "    public Object getCurrentViewContext() { return HAS_VIEW ? view : null; }\n"
                                + "    public Object getCurrentEditMode() { return mode; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.modeling.CModelingEditMode_Main",
                        "package com.live2d.cubism.doc.modeling;\n"
                                + "import com.live2d.cubism.CEAppCtrl;\n"
                                + "public final class CModelingEditMode_Main {\n"
                                + "    public boolean isEditing() { return CEAppCtrl.IS_EDITING; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.view.context.CEViewContext_ModelingView",
                        "package com.live2d.cubism.view.context;\n"
                                + "import com.live2d.cubism.CEAppCtrl;\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingEditMode_Main;\n"
                                + "import java.io.File;\n"
                                + "import java.io.IOException;\n"
                                + "import java.io.OutputStream;\n"
                                + "import java.nio.charset.StandardCharsets;\n"
                                + "import java.nio.file.Files;\n"
                                + "public final class CEViewContext_ModelingView {\n"
                                + "    private final CModelingEditMode_Main mode = new CModelingEditMode_Main();\n"
                                + "    private final Doc doc = new Doc();\n"
                                + "    private final Model model = new Model();\n"
                                + "    public Object getCurrentEditMode() { return mode; }\n"
                                + "    public Object getDoc() { return doc; }\n"
                                + "    public Object getModel() { return model; }\n"
                                + "    public static final class Doc {\n"
                                + "        private final Model model = new Model();\n"
                                + "        public Object getModel() { return model; }\n"
                                + "    }\n"
                                + "    public static final class Model {\n"
                                + "        private final Source source = new Source();\n"
                                + "        public Object getSource() { return source; }\n"
                                + "    }\n"
                                + "    public static final class WritableImage {\n"
                                + "        public static volatile boolean USE_J_IMAGE = false;\n"
                                + "        public static volatile boolean GET_J_IMAGE_ON_EDT = false;\n"
                                + "        public static volatile int WRITE_PNG_CALLS = 0;\n"
                                + "        public static volatile java.awt.image.BufferedImage NEXT_IMAGE = null;\n"
                                + "        public java.awt.Image getJImage() {\n"
                                + "            GET_J_IMAGE_ON_EDT = javax.swing.SwingUtilities.isEventDispatchThread();\n"
                                + "            return USE_J_IMAGE ? NEXT_IMAGE : null;\n"
                                + "        }\n"
                                + "        public void writeImageAsPng(OutputStream out) throws IOException {\n"
                                + "            WRITE_PNG_CALLS++;\n"
                                + "            out.write(\"PNG-STUB\".getBytes(StandardCharsets.UTF_8));\n"
                                + "        }\n"
                                + "    }\n"
                                + "    public static final class Source {\n"
                                + "        public static volatile boolean SAVE_ON_EDT = false;\n"
                                + "        public static volatile boolean RENDER_ON_EDT = false;\n"
                                + "        public boolean saveModel(File target, boolean backup) throws Exception {\n"
                                + "            SAVE_ON_EDT = javax.swing.SwingUtilities.isEventDispatchThread();\n"
                                + "            if (\"RETURN_FALSE\".equals(CEAppCtrl.SAVE_MODE)) { return false; }\n"
                                + "            if (\"THROW\".equals(CEAppCtrl.SAVE_MODE)) { throw new IllegalArgumentException(\"boom\"); }\n"
                                + "            if (\"THROW_IO_EXCEPTION\".equals(CEAppCtrl.SAVE_MODE)) {\n"
                                + "                throw new IOException(\"disk full\");\n"
                                + "            }\n"
                                + "            if (\"THROW_CHECKED_EXCEPTION\".equals(CEAppCtrl.SAVE_MODE)) {\n"
                                + "                throw new Exception(\"checked host failure\");\n"
                                + "            }\n"
                                + "            if (\"PARTIAL_THEN_IO_EXCEPTION\".equals(CEAppCtrl.SAVE_MODE)) {\n"
                                + "                Files.writeString(target.toPath(), \"PARTIAL\", StandardCharsets.UTF_8);\n"
                                + "                throw new IOException(\"interrupted mid-write\");\n"
                                + "            }\n"
                                + "            if (\"EMPTY_FILE\".equals(CEAppCtrl.SAVE_MODE)) {\n"
                                + "                Files.write(target.toPath(), new byte[0]);\n"
                                + "                return true;\n"
                                + "            }\n"
                                + "            Files.writeString(target.toPath(), \"CMO3-STUB\", StandardCharsets.UTF_8);\n"
                                + "            return true;\n"
                                + "        }\n"
                                + "        public static WritableImage getRenderedImage$default(\n"
                                + "                Source s, int w, int h, Object a, Object b, Object c, int mask, Object d) {\n"
                                + "            RENDER_ON_EDT = javax.swing.SwingUtilities.isEventDispatchThread();\n"
                                + "            if (\"FAIL\".equals(CEAppCtrl.THUMB_MODE)) { return null; }\n"
                                + "            return new WritableImage();\n"
                                + "        }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        chooserViewName,
                        "package " + chooserPkg + ";\n"
                                + "import java.io.File;\n"
                                + "public final class " + chooserSimple + " {\n"
                                + "    public static final Companion " + instanceField + " = new Companion();\n"
                                + "    public static final class Companion {\n"
                                + "        public File " + localDirMethod + "() { return new File(\".\"); }\n"
                                + "    }\n"
                                + "}\n"));

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available for fake host compilation");
        final List<String> args = new java.util.ArrayList<>();
        args.add("-d");
        args.add(classesDir.toString());
        for (Path src : sources) {
            args.add(src.toString());
        }
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)));
        return new URLClassLoader(new URL[] {classesDir.toUri().toURL()}, null);
    }

    private static void assertNoTempExportFiles(final Path dir) throws Exception {
        try (var stream = Files.list(dir)) {
            final List<String> leftovers = stream.map(p -> p.getFileName().toString())
                    .filter(name -> name.startsWith(".turboism-template-export-"))
                    .toList();
            assertTrue(
                    leftovers.isEmpty(), "Expected no leftover temp export files in " + dir + ", found " + leftovers);
        }
    }

    private static Path writeSource(final Path srcRoot, final String fqcn, final String content) throws Exception {
        final Path file = srcRoot.resolve(fqcn.replace('.', '/') + ".java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private static List<Object> instanceFieldValues(final Object target) throws ReflectiveOperationException {
        final java.util.ArrayList<Object> values = new java.util.ArrayList<>();
        for (Field field : target.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            field.setAccessible(true);
            values.add(field.get(target));
        }
        return values;
    }

    private static NativeModelTemplateBridge unavailableBridge() {
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
        final EditorAuthoringWriter writer = write -> {
            throw new AssertionError("Writer must not be invoked on invalid/unavailable inputs");
        };
        return new NativeModelTemplateBridge(new ClassLoader(null) {}, writer, coordinator);
    }

    private static final class AvailableStubHost implements EditorAuthoringTransactionCoordinator.Host {
        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1L, 0L, 0, List.of(), false, false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            return new Object();
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {}

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {}

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<EditorRefreshRequirement> requirements) {}

        @Override
        public java.util.Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return java.util.Optional.of("entry-1");
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code;
        }
    }

    @Test
    void libraryScanMetadataAndDeleteOperateSafelyWithinManagedRoots(@TempDir final Path tempDir) throws Exception {
        final Path localRoot = Files.createDirectories(tempDir.resolve("template_local"));
        final Path officialRoot = Files.createDirectories(tempDir.resolve("template_official_en"));

        final Path localDir = Files.createDirectories(localRoot.resolve("head_rig"));
        Files.writeString(localDir.resolve("head_rig.cmo3"), "stub-cmo3");
        Files.writeString(localDir.resolve("thumbnail.png"), "stub-png");
        NativeModelTemplateBridge.writeMetadataJson(
                localDir.resolve("head_rig.json"),
                "Head Rig",
                "head_rig.cmo3",
                "thumbnail.png",
                "Basic head rig",
                "Turboism");

        final Path officialDir = Files.createDirectories(officialRoot.resolve("epsilon"));
        Files.writeString(officialDir.resolve("epsilon.cmo3"), "stub-cmo3");
        NativeModelTemplateBridge.writeMetadataJson(
                officialDir.resolve("epsilon.json"), "Epsilon", "epsilon.cmo3", "", "Official preset", "Live2D");

        final List<ModelTemplateService.TemplateEntry> entries =
                NativeModelTemplateBridge.scanLibraries(localRoot, officialRoot);
        assertEquals(2, entries.size());
        assertEquals("local:head_rig", entries.get(0).id());
        assertEquals("Head Rig", entries.get(0).name());
        assertEquals(ModelTemplateService.Scope.LOCAL, entries.get(0).scope());
        assertEquals("Turboism", entries.get(0).author());
        assertTrue(entries.get(0).hasThumbnail());

        assertEquals("official:epsilon", entries.get(1).id());
        assertEquals(ModelTemplateService.Scope.OFFICIAL, entries.get(1).scope());
        assertFalse(entries.get(1).hasThumbnail());

        assertTrue(NativeModelTemplateBridge.deleteLocalTemplate(localRoot, "head_rig"));
        assertFalse(Files.exists(localDir));
        assertFalse(NativeModelTemplateBridge.deleteLocalTemplate(localRoot, "head_rig"));
    }

    @Test
    void previewSessionReuseInvalidationLruBoundAndOffEdtCreateImportPreview(@TempDir final Path tempDir)
            throws Exception {
        final Path localRoot = Files.createDirectories(tempDir.resolve("local_templates"));
        final Path officialRoot = Files.createDirectories(tempDir.resolve("official_templates"));
        for (int i = 1; i <= 5; i++) {
            final String name = "tpl_" + i;
            final Path dir = Files.createDirectories(localRoot.resolve(name));
            Files.writeString(dir.resolve(name + ".cmo3"), "stub-cmo3-" + i, StandardCharsets.UTF_8);
            NativeModelTemplateBridge.writeMetadataJson(
                    dir.resolve(name + ".json"), name, name + ".cmo3", "", "desc " + i, "author");
        }

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (URLClassLoader loader =
                compileFakeCubism53Host(tempDir.resolve("fake-53-host"), localRoot, officialRoot)) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
            final Class<?> groupUndoClass = Class.forName("com.live2d.undo.GroupUndo", true, loader);
            final Object fakeEditGroup = groupUndoClass.getDeclaredConstructor().newInstance();
            final EditorAuthoringWriter writer = write -> {
                final var contribution = write.contribution(() -> true);
                contribution.undoAdmission().admit(fakeEditGroup, write.label());
                contribution.mutation().run();
                assertTrue(contribution.applied().getAsBoolean(), "Postcondition must hold after template apply");
            };
            final ModelTemplateLifecycleEvents events = new ModelTemplateLifecycleEvents();
            events.attachEventBroker(broker);
            final NativeModelTemplateBridge bridge =
                    new NativeModelTemplateBridge(loader, "5.3.05", writer, coordinator, events);
            bridge.bindInvalidationEventBroker(broker);

            final Class<?> templateModelClass =
                    Class.forName("com.live2d.cubism.doc.modeling.ui.template.FakeTemplateModel", true, loader);
            final Field loadCountField = templateModelClass.getField("LOAD_COUNT");
            final Field failOffEdtField = templateModelClass.getField("FAIL_OFF_EDT");

            // 1. Off-EDT preview() loads template model once and populates cache; apply() on EDT reuses it!
            assertFalse(SwingUtilities.isEventDispatchThread());
            final ModelTemplateService.TemplatePreview preview1 =
                    bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            assertTrue(preview1.available());
            assertEquals("local:tpl_1", preview1.templateId());
            assertEquals(1, loadCountField.getInt(null), "First preview must load template model once");
            assertEquals(1, bridge.previewCacheSizeForTest(), "Preview must cache session");

            awaitAsyncLifecycleInvalidation(
                    bridge,
                    2,
                    () -> SwingUtilities.invokeAndWait(() -> {
                        final ModelTemplateService.ApplyResult applied =
                                bridge.apply(new ModelTemplateService.ApplyRequest(
                                        "local:tpl_1",
                                        List.of(),
                                        List.of(),
                                        false,
                                        ModelTemplateService.IdMergeMode.OVERWRITE,
                                        ModelTemplateService.MergeOptions.defaults()));
                        assertEquals("local:tpl_1", applied.templateId());
                        assertEquals(List.of("AddedDeformer1"), applied.addedDeformerIds());
                        assertEquals(List.of("ParamAdded1"), applied.addedParameterIds());
                    }));
            assertEquals(
                    1,
                    loadCountField.getInt(null),
                    "apply() immediately after preview() must reuse cached session without reloading .cmo3");
            assertEquals(0, bridge.previewCacheSizeForTest(), "apply() must invalidate preview cache afterwards");

            // 2. Lifecycle events invalidate cached preview session.
            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            assertEquals(2, loadCountField.getInt(null));
            assertEquals(1, bridge.previewCacheSizeForTest());

            publishAndAwaitInvalidation(
                    broker,
                    bridge,
                    new ProjectDocumentLifecycleEvent.After(
                            ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                            true,
                            Optional.of("doc-2"),
                            Optional.of(DocumentKind.MODEL)));
            assertEquals(0, bridge.previewCacheSizeForTest(), "ProjectDocument After must invalidate cache");

            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            assertEquals(3, loadCountField.getInt(null));
            publishAndAwaitInvalidation(
                    broker,
                    bridge,
                    new ModelObjectLifecycleEvent.After(
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            ModelObjectKind.ART_MESH,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            true,
                            Optional.empty()));
            assertEquals(0, bridge.previewCacheSizeForTest(), "ModelObject After must invalidate cache");

            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            assertEquals(4, loadCountField.getInt(null));
            publishAndAwaitInvalidation(
                    broker, bridge, new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 2, 1));
            assertEquals(0, bridge.previewCacheSizeForTest(), "History After must invalidate cache");

            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            assertEquals(5, loadCountField.getInt(null));
            publishAndAwaitInvalidation(
                    broker,
                    bridge,
                    new ModelTemplateLifecycleEvent.After(
                            ModelTemplateLifecycleEvent.Operation.CREATE, "local:other", true));
            assertEquals(0, bridge.previewCacheSizeForTest(), "ModelTemplate After must invalidate cache");

            // 3. Modifying .cmo3 file mtime/size invalidates cache entry and triggers reload.
            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            final int loadsBeforeTouch = loadCountField.getInt(null);
            final Path tpl1File = localRoot.resolve("tpl_1").resolve("tpl_1.cmo3");
            Files.writeString(tpl1File, "stub-cmo3-1-updated-bytes", StandardCharsets.UTF_8);
            Files.setLastModifiedTime(tpl1File, FileTime.from(Instant.now().plusSeconds(10)));
            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            assertEquals(
                    loadsBeforeTouch + 1,
                    loadCountField.getInt(null),
                    "Changed .cmo3 size/mtime must miss cache and reload");

            // 4. Bounded LRU cache keeps at most 4 entries even after previewing 5 distinct templates.
            bridge.invalidatePreviewCache();
            for (int i = 1; i <= 5; i++) {
                bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_" + i, List.of()));
            }
            assertEquals(4, bridge.previewCacheSizeForTest(), "Preview cache must be bounded to 4 entries");

            // 5. Off-EDT preload failure falls back safely to EDT loading.
            bridge.invalidatePreviewCache();
            failOffEdtField.setBoolean(null, true);
            final int loadsBeforeFallback = loadCountField.getInt(null);
            final ModelTemplateService.TemplatePreview fallbackPreview =
                    bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_2", List.of()));
            assertTrue(fallbackPreview.available());
            assertEquals(
                    loadsBeforeFallback + 1,
                    loadCountField.getInt(null),
                    "Off-EDT preload failure must fall back cleanly to EDT load");
            failOffEdtField.setBoolean(null, false);

            // 6. Off-EDT create() and importTemplate() succeed and leave no stray temp files.
            final AtomicReference<ModelTemplateService.TemplateEntry> createdRef = new AtomicReference<>();
            awaitAsyncLifecycleInvalidation(
                    bridge,
                    2,
                    () -> createdRef.set(bridge.create(
                            new ModelTemplateService.CreateRequest("off_edt_created", "Author", "Desc", false))));
            final ModelTemplateService.TemplateEntry created = createdRef.get();
            assertEquals("local:off_edt_created", created.id());
            assertTrue(Files.isRegularFile(localRoot.resolve("off_edt_created").resolve("off_edt_created.cmo3")));
            assertTrue(Files.isRegularFile(localRoot.resolve("off_edt_created").resolve("off_edt_created.json")));
            assertNoTempExportFiles(localRoot);

            final AtomicReference<ModelTemplateService.TemplateEntry> importedRef = new AtomicReference<>();
            awaitAsyncLifecycleInvalidation(
                    bridge,
                    2,
                    () -> importedRef.set(bridge.importTemplate(new ModelTemplateService.ImportRequest(
                            "off_edt_imported",
                            "Team",
                            "Imported off EDT",
                            "fake-cmo3-bytes".getBytes(StandardCharsets.UTF_8),
                            "fake-png-bytes".getBytes(StandardCharsets.UTF_8),
                            false))));
            final ModelTemplateService.TemplateEntry imported = importedRef.get();
            assertEquals("local:off_edt_imported", imported.id());
            assertTrue(imported.hasThumbnail());
            assertTrue(Files.isRegularFile(localRoot.resolve("off_edt_imported").resolve("off_edt_imported.cmo3")));
            assertTrue(Files.isRegularFile(localRoot.resolve("off_edt_imported").resolve("thumbnail.png")));
            assertNoTempExportFiles(localRoot);

            // 7. close() clears cache cleanly.
            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_3", List.of()));
            assertTrue(bridge.previewCacheSizeForTest() > 0, "Preview before close() must populate cache");
            bridge.close();
            assertEquals(0, bridge.previewCacheSizeForTest(), "close() must clear preview cache");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void exportTemplateOffEdtEncodesThumbnailWithFastPngAndHandlesFallbackAndCleanup(@TempDir final Path tempDir)
            throws Exception {
        final Path bundleDir = Files.createDirectories(tempDir.resolve("bundle-off-edt"));
        final Path singleDir = Files.createDirectories(tempDir.resolve("single-off-edt"));
        try (URLClassLoader loader = compileFakeExportHost(tempDir.resolve("fake-export-off-edt"))) {
            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
            final EditorAuthoringWriter writer = write -> {
                throw new AssertionError("exportTemplate must not invoke authoringWriter");
            };
            final NativeModelTemplateBridge bridge =
                    new NativeModelTemplateBridge(loader, "5.3.05", writer, coordinator);

            final Class<?> appClass = Class.forName("com.live2d.cubism.CEAppCtrl", true, loader);
            final Class<?> sourceClass =
                    Class.forName("com.live2d.cubism.view.context.CEViewContext_ModelingView$Source", true, loader);
            final Class<?> imageClass = Class.forName(
                    "com.live2d.cubism.view.context.CEViewContext_ModelingView$WritableImage", true, loader);

            final java.awt.image.BufferedImage expectedImage =
                    new java.awt.image.BufferedImage(4, 3, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            expectedImage.setRGB(0, 0, 0xFF112233);
            expectedImage.setRGB(3, 2, 0x80AABBCC);
            imageClass.getField("NEXT_IMAGE").set(null, expectedImage);
            imageClass.getField("USE_J_IMAGE").setBoolean(null, true);
            imageClass.getField("WRITE_PNG_CALLS").setInt(null, 0);

            assertFalse(SwingUtilities.isEventDispatchThread());

            // 1. Bundle mode off-EDT captures BufferedImage on EDT and encodes PNG off-EDT via FastPngEncoder.
            final Path bundleModel = bundleDir.resolve("hero.cmo3");
            final Path bundleThumb = bundleDir.resolve("thumbnail.png");
            final Path bundleMeta = bundleDir.resolve("hero.json");
            bridge.exportTemplate(
                    NativeModelTemplateBridge.ExportTarget.bundle(bundleModel, "hero", bundleThumb, bundleMeta));

            assertTrue(sourceClass.getField("SAVE_ON_EDT").getBoolean(null), "saveModel must run on EDT");
            assertTrue(sourceClass.getField("RENDER_ON_EDT").getBoolean(null), "thumbnail render must run on EDT");
            assertTrue(imageClass.getField("GET_J_IMAGE_ON_EDT").getBoolean(null), "getJImage must run on EDT");
            assertEquals(
                    0,
                    imageClass.getField("WRITE_PNG_CALLS").getInt(null),
                    "FastPngEncoder off-EDT path must bypass CWritableImage.writeImageAsPng when getJImage succeeds");
            assertTrue(Files.isRegularFile(bundleModel));
            assertTrue(Files.isRegularFile(bundleThumb));
            final java.awt.image.BufferedImage decoded = javax.imageio.ImageIO.read(bundleThumb.toFile());
            assertNotNull(decoded, "FastPngEncoder output must be a valid PNG");
            assertEquals(4, decoded.getWidth());
            assertEquals(3, decoded.getHeight());
            assertEquals(0xFF112233, decoded.getRGB(0, 0));
            assertEquals(0x80AABBCC, decoded.getRGB(3, 2));
            final String metaJson = Files.readString(bundleMeta, StandardCharsets.UTF_8);
            assertTrue(metaJson.contains("\"Thumbnail\":\"thumbnail.png\""));
            assertNoTempExportFiles(bundleDir);

            // 2. Fallback to writeImageAsPng when getJImage() returns null.
            imageClass.getField("USE_J_IMAGE").setBoolean(null, false);
            bridge.exportTemplate(
                    NativeModelTemplateBridge.ExportTarget.bundle(bundleModel, "hero", bundleThumb, bundleMeta));
            assertEquals(1, imageClass.getField("WRITE_PNG_CALLS").getInt(null));
            assertEquals("PNG-STUB", Files.readString(bundleThumb, StandardCharsets.UTF_8));
            assertNoTempExportFiles(bundleDir);

            // 3. No-thumbnail mode deletes stale thumbnail.png and writes empty Thumbnail field.
            appClass.getField("THUMB_MODE").set(null, "FAIL");
            bridge.exportTemplate(
                    NativeModelTemplateBridge.ExportTarget.bundle(bundleModel, "hero", bundleThumb, bundleMeta));
            assertFalse(Files.exists(bundleThumb), "Stale thumbnail.png must be deleted when thumbnail is absent");
            assertTrue(Files.readString(bundleMeta, StandardCharsets.UTF_8).contains("\"Thumbnail\":\"\""));
            assertNoTempExportFiles(bundleDir);
            appClass.getField("THUMB_MODE").set(null, "SUCCESS");

            // 4. Single-file mode off-EDT writes only .cmo3.
            final Path soloFile = singleDir.resolve("solo.cmo3");
            bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.singleFile(soloFile));
            assertTrue(Files.isRegularFile(soloFile));
            assertFalse(Files.exists(singleDir.resolve("thumbnail.png")));
            assertNoTempExportFiles(singleDir);

            // 5. I/O failure preserves existing bundle files and leaves no temp files.
            Files.writeString(bundleModel, "KEEP-MODEL", StandardCharsets.UTF_8);
            Files.writeString(bundleMeta, "KEEP-META", StandardCharsets.UTF_8);
            appClass.getField("SAVE_MODE").set(null, "PARTIAL_THEN_IO_EXCEPTION");
            assertThrows(
                    UncheckedIOException.class,
                    () -> bridge.exportTemplate(NativeModelTemplateBridge.ExportTarget.bundle(
                            bundleModel, "hero", bundleThumb, bundleMeta)));
            assertEquals("KEEP-MODEL", Files.readString(bundleModel, StandardCharsets.UTF_8));
            assertEquals("KEEP-META", Files.readString(bundleMeta, StandardCharsets.UTF_8));
            assertNoTempExportFiles(bundleDir);
        }
    }

    @Test
    void applyAndApplyFileOffEdtPreloadFallbackLegacyAndVeto(@TempDir final Path tempDir) throws Exception {
        final Path localRoot = Files.createDirectories(tempDir.resolve("local_off_edt"));
        final Path officialRoot = Files.createDirectories(tempDir.resolve("official_off_edt"));
        final Path tplDir = Files.createDirectories(localRoot.resolve("rig_a"));
        final Path tplCmo3 = tplDir.resolve("rig_a.cmo3");
        Files.writeString(tplCmo3, "stub-cmo3-rig-a", StandardCharsets.UTF_8);
        NativeModelTemplateBridge.writeMetadataJson(
                tplDir.resolve("rig_a.json"), "rig_a", "rig_a.cmo3", "", "desc", "author");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (URLClassLoader loader =
                compileFakeCubism53Host(tempDir.resolve("fake-53-off-edt"), localRoot, officialRoot)) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.template.offedt.veto");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final AtomicBoolean vetoApplyFile = new AtomicBoolean(false);
            final List<ModelTemplateLifecycleEvent> lifecycleRecorded = new CopyOnWriteArrayList<>();
            bus.subscribe(ModelTemplateLifecycleEvent.BeforeVeto.class, event -> {
                if (event.operation() == ModelTemplateLifecycleEvent.Operation.APPLY_FILE && vetoApplyFile.get()) {
                    event.cancel("apply-file-blocked");
                }
            });
            bus.subscribe(ModelTemplateLifecycleEvent.Before.class, lifecycleRecorded::add);
            bus.subscribe(ModelTemplateLifecycleEvent.On.class, lifecycleRecorded::add);
            bus.subscribe(ModelTemplateLifecycleEvent.After.class, lifecycleRecorded::add);

            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
            final Class<?> groupUndoClass = Class.forName("com.live2d.undo.GroupUndo", true, loader);
            final Object fakeEditGroup = groupUndoClass.getDeclaredConstructor().newInstance();
            final EditorAuthoringWriter writer = write -> {
                final var contribution = write.contribution(() -> true);
                contribution.undoAdmission().admit(fakeEditGroup, write.label());
                contribution.mutation().run();
                assertTrue(contribution.applied().getAsBoolean());
            };
            final ModelTemplateLifecycleEvents events = new ModelTemplateLifecycleEvents();
            events.attachEventBroker(broker);
            final NativeModelTemplateBridge bridge =
                    new NativeModelTemplateBridge(loader, "5.3.05", writer, coordinator, events);
            bridge.bindInvalidationEventBroker(broker);

            final Class<?> templateModelClass =
                    Class.forName("com.live2d.cubism.doc.modeling.ui.template.FakeTemplateModel", true, loader);
            final Field loadCount = templateModelClass.getField("LOAD_COUNT");
            final Field loadOffEdt = templateModelClass.getField("LOAD_OFF_EDT_COUNT");
            final Field loadOnEdt = templateModelClass.getField("LOAD_ON_EDT_COUNT");
            final Field failOffEdt = templateModelClass.getField("FAIL_OFF_EDT");

            assertFalse(SwingUtilities.isEventDispatchThread());

            // 1. Off-EDT apply() on cache miss preloads .cmo3 off-EDT and reuses it on EDT.
            final ModelTemplateService.ApplyResult applied = bridge.apply(new ModelTemplateService.ApplyRequest(
                    "local:rig_a",
                    List.of(),
                    List.of(),
                    false,
                    ModelTemplateService.IdMergeMode.OVERWRITE,
                    ModelTemplateService.MergeOptions.defaults()));
            assertEquals("local:rig_a", applied.templateId());
            assertEquals(1, loadCount.getInt(null));
            assertEquals(1, loadOffEdt.getInt(null), "apply() cache miss must preload .cmo3 off-EDT");
            assertEquals(0, loadOnEdt.getInt(null), "preloaded model must be injected without reloading on EDT");

            // 2. Off-EDT apply() falls back cleanly to EDT load when off-EDT preload throws.
            failOffEdt.setBoolean(null, true);
            final ModelTemplateService.ApplyResult appliedFallback = bridge.apply(new ModelTemplateService.ApplyRequest(
                    "local:rig_a",
                    List.of(),
                    List.of(),
                    false,
                    ModelTemplateService.IdMergeMode.OVERWRITE,
                    ModelTemplateService.MergeOptions.defaults()));
            assertEquals("local:rig_a", appliedFallback.templateId());
            assertEquals(1, loadOnEdt.getInt(null), "preload failure must fall back to EDT load");
            failOffEdt.setBoolean(null, false);

            // 3. Off-EDT applyFile() on Cubism 5.3.05 preloads off-EDT and injects into modern session.
            final int offEdtBeforeFile = loadOffEdt.getInt(null);
            final int onEdtBeforeFile = loadOnEdt.getInt(null);
            final ModelTemplateService.ApplyResult appliedFile = bridge.applyFile(tplCmo3.toFile());
            assertEquals("rig_a.cmo3", appliedFile.templateId());
            assertEquals(offEdtBeforeFile + 1, loadOffEdt.getInt(null), "applyFile() must preload .cmo3 off-EDT");
            assertEquals(onEdtBeforeFile, loadOnEdt.getInt(null), "applyFile() must inject preloaded model on EDT");

            // 4. Off-EDT applyFile() falls back cleanly to EDT when off-EDT preload throws.
            failOffEdt.setBoolean(null, true);
            final ModelTemplateService.ApplyResult appliedFileFallback = bridge.applyFile(tplCmo3.toFile());
            assertEquals("rig_a.cmo3", appliedFileFallback.templateId());
            assertEquals(onEdtBeforeFile + 1, loadOnEdt.getInt(null), "applyFile() preload failure must fall back");
            failOffEdt.setBoolean(null, false);

            // 5. Off-EDT applyFile() veto leaks zero Before/On/After lifecycle events.
            final Path vetoedCmo3 = tempDir.resolve("rig_vetoed.cmo3");
            Files.writeString(vetoedCmo3, "VETOED", StandardCharsets.UTF_8);
            vetoApplyFile.set(true);
            assertThrows(
                    dev.turboism.core.event.LifecycleOperationVetoedException.class,
                    () -> bridge.applyFile(vetoedCmo3.toFile()));
            assertTrue(
                    lifecycleRecorded.stream().noneMatch(event -> "rig_vetoed.cmo3".equals(event.templateId())),
                    "Vetoed applyFile() must not emit Before/On/After events");
        } finally {
            scheduler.shutdown();
        }

        // 6. Cubism 5.0.06 off-EDT applyFile() uses NativeLegacyModelTemplateApplier on EDT without off-EDT load.
        try (URLClassLoader legacyLoader = compileFakeLegacy50Host(tempDir.resolve("fake-50-off-edt"))) {
            final Class<?> groupUndoClass = Class.forName("com.live2d.undo.GroupUndo", true, legacyLoader);
            final Object fakeEditGroup = groupUndoClass.getDeclaredConstructor().newInstance();
            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
            final EditorAuthoringWriter writer = write -> {
                final var contribution = write.contribution(() -> true);
                contribution.undoAdmission().admit(fakeEditGroup, write.label());
                contribution.mutation().run();
                assertTrue(contribution.applied().getAsBoolean());
            };
            final NativeModelTemplateBridge legacyBridge =
                    new NativeModelTemplateBridge(legacyLoader, "5.0.06", writer, coordinator);

            assertFalse(SwingUtilities.isEventDispatchThread());
            final ModelTemplateService.ApplyResult legacyResult = legacyBridge.applyFile(tplCmo3.toFile());
            assertEquals("rig_a.cmo3", legacyResult.templateId());
            final String legacyModelFqcn =
                    optionalHostSymbol("5.0.06", "legacyTemplateModel").orElseThrow();
            final Class<?> legacyModelClass = Class.forName(legacyModelFqcn, true, legacyLoader);
            assertEquals(1, legacyModelClass.getField("LEGACY_LOAD_COUNT").getInt(null));
            assertTrue(
                    legacyModelClass.getField("LEGACY_LOAD_ON_EDT").getBoolean(null),
                    "Cubism 5.0.x legacy api.loadModel must execute on EDT, never off-EDT");
        }
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }

    private static void awaitAsyncLifecycleInvalidation(
            final NativeModelTemplateBridge bridge, final int expectedInvalidations, final ThrowingAction action)
            throws Exception {
        final CountDownLatch latch = new CountDownLatch(expectedInvalidations);
        bridge.setInvalidationObserverForTest(latch::countDown);
        try {
            action.run();
            assertTrue(
                    latch.await(5, TimeUnit.SECONDS),
                    "Timed out waiting for " + expectedInvalidations + " cache invalidations");
        } finally {
            bridge.setInvalidationObserverForTest(null);
        }
    }

    private static <T extends dev.turboism.sdk.event.EventBus.TurboismEvent> void publishAndAwaitInvalidation(
            final RuntimeEventBroker broker, final NativeModelTemplateBridge bridge, final T event)
            throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        bridge.setInvalidationObserverForTest(latch::countDown);
        try {
            broker.publishRuntime(event);
            assertTrue(
                    latch.await(5, TimeUnit.SECONDS),
                    "Timed out waiting for cache invalidation on "
                            + event.getClass().getSimpleName());
        } finally {
            bridge.setInvalidationObserverForTest(null);
        }
    }

    @Test
    void midSessionBrokerReplacementRebindsInvalidationSubscriptions(@TempDir final Path tempDir) throws Exception {
        final Path localRoot = Files.createDirectories(tempDir.resolve("local_templates"));
        final Path officialRoot = Files.createDirectories(tempDir.resolve("official_templates"));
        final Path dir = Files.createDirectories(localRoot.resolve("tpl_1"));
        Files.writeString(dir.resolve("tpl_1.cmo3"), "stub-cmo3-1", StandardCharsets.UTF_8);
        NativeModelTemplateBridge.writeMetadataJson(
                dir.resolve("tpl_1.json"), "tpl_1", "tpl_1.cmo3", "", "desc 1", "author");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (URLClassLoader loader =
                compileFakeCubism53Host(tempDir.resolve("fake-53-host-rebind"), localRoot, officialRoot)) {
            final RuntimeEventBroker brokerA = RuntimeEventBroker.synchronousOnly();
            final RuntimeEventBroker brokerB = new RuntimeEventBroker(scheduler);
            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
            final Class<?> groupUndoClass = Class.forName("com.live2d.undo.GroupUndo", true, loader);
            final Object fakeEditGroup = groupUndoClass.getDeclaredConstructor().newInstance();
            final EditorAuthoringWriter writer = write -> {
                final var contribution = write.contribution(() -> true);
                contribution.undoAdmission().admit(fakeEditGroup, write.label());
                contribution.mutation().run();
                assertTrue(contribution.applied().getAsBoolean(), "Postcondition must hold after template apply");
            };
            final ModelTemplateLifecycleEvents events = new ModelTemplateLifecycleEvents();
            events.attachEventBroker(brokerA);
            final NativeModelTemplateBridge bridge =
                    new NativeModelTemplateBridge(loader, "5.3.05", writer, coordinator, events);
            bridge.bindInvalidationEventBroker(brokerA);

            final Class<?> templateModelClass =
                    Class.forName("com.live2d.cubism.doc.modeling.ui.template.FakeTemplateModel", true, loader);
            final Field loadCountField = templateModelClass.getField("LOAD_COUNT");

            // Populate cache under brokerA.
            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            assertEquals(1, loadCountField.getInt(null));
            assertEquals(1, bridge.previewCacheSizeForTest());

            // Mid-session broker swap invalidates stale cache and rebinds subscriptions to brokerB.
            events.attachEventBroker(brokerB);
            bridge.bindInvalidationEventBroker(brokerB);
            assertEquals(0, bridge.previewCacheSizeForTest(), "Rebinding to a new broker must invalidate old cache");

            // Repopulate cache under brokerB.
            bridge.preview(new ModelTemplateService.PreviewRequest("local:tpl_1", List.of()));
            assertEquals(2, loadCountField.getInt(null));
            assertEquals(1, bridge.previewCacheSizeForTest());

            // Events on old brokerA must no longer affect the cache (brokerA is synchronousOnly).
            brokerA.publishRuntime(new ModelObjectLifecycleEvent.After(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    ModelObjectKind.ART_MESH,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    true,
                    Optional.empty()));
            assertEquals(1, bridge.previewCacheSizeForTest(), "Old broker events must not invalidate rebound cache");

            // Events on new brokerB must invalidate the cache, forcing apply() to reload .cmo3.
            publishAndAwaitInvalidation(
                    brokerB,
                    bridge,
                    new ModelObjectLifecycleEvent.After(
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            ModelObjectKind.ART_MESH,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            true,
                            Optional.empty()));
            assertEquals(0, bridge.previewCacheSizeForTest(), "New broker events must invalidate preview cache");

            awaitAsyncLifecycleInvalidation(
                    bridge,
                    2,
                    () -> SwingUtilities.invokeAndWait(() -> bridge.apply(new ModelTemplateService.ApplyRequest(
                            "local:tpl_1",
                            List.of(),
                            List.of(),
                            false,
                            ModelTemplateService.IdMergeMode.OVERWRITE,
                            ModelTemplateService.MergeOptions.defaults()))));
            assertEquals(
                    3,
                    loadCountField.getInt(null),
                    "apply() after invalidation on new broker must reload .cmo3 instead of reusing stale session");

            bridge.close();
        } finally {
            scheduler.shutdown();
        }
    }

    public static URLClassLoader compileFakeCubism53Host(
            final Path workDir, final Path localRoot, final Path officialRoot) throws Exception {
        final Path srcDir = Files.createDirectories(workDir.resolve("src"));
        final Path classesDir = Files.createDirectories(workDir.resolve("classes"));
        final String instanceGetter = hostSymbol("instanceGetter");
        final String instanceField = hostSymbol("instanceField");
        final String companionField = hostSymbol("nativeModelTemplateResolver.companionField");
        final String localDirMethod = hostSymbol("localDirectoryMethod");
        final String officialDirMethod = hostSymbol("officialDirectoryMethod");
        final String chooserViewFqcn =
                optionalHostSymbol("5.3.05", "chooserView").orElseThrow();
        final String chooserLoaderFqcn =
                optionalHostSymbol("5.3.05", "chooserLoader").orElseThrow();
        final String mergeConfigFqcn =
                optionalHostSymbol("5.3.05", "mergeConfig").orElseThrow();
        final String mergeLabelFqcn =
                optionalHostSymbol("5.3.05", "mergeConfigLabelSetting").orElseThrow();
        final String idMergeTypeFqcn =
                optionalHostSymbol("5.3.05", "templateIdMergeType").orElseThrow();
        final String templatePkg = "com.live2d.cubism.doc.modeling.ui.template";

        final String chooserViewPkg = chooserViewFqcn.substring(0, chooserViewFqcn.lastIndexOf('.'));
        final String chooserViewSimple = chooserViewFqcn.substring(chooserViewFqcn.lastIndexOf('.') + 1);
        final String chooserLoaderPkg = chooserLoaderFqcn.substring(0, chooserLoaderFqcn.lastIndexOf('.'));
        final String chooserLoaderSimple = chooserLoaderFqcn.substring(chooserLoaderFqcn.lastIndexOf('.') + 1);
        final String mergeConfigPkg = mergeConfigFqcn.substring(0, mergeConfigFqcn.lastIndexOf('.'));
        final String mergeConfigSimple = mergeConfigFqcn.substring(mergeConfigFqcn.lastIndexOf('.') + 1);
        final String mergeLabelPkg = mergeLabelFqcn.substring(0, mergeLabelFqcn.lastIndexOf('.'));
        final String mergeLabelSimple = mergeLabelFqcn.substring(mergeLabelFqcn.lastIndexOf('.') + 1);
        final String idMergeTypePkg = idMergeTypeFqcn.substring(0, idMergeTypeFqcn.lastIndexOf('.'));
        final String idMergeTypeSimple = idMergeTypeFqcn.substring(idMergeTypeFqcn.lastIndexOf('.') + 1);
        final String escapedLocal = localRoot.toAbsolutePath().toString().replace("\\", "\\\\");
        final String escapedOfficial = officialRoot.toAbsolutePath().toString().replace("\\", "\\\\");

        final List<Path> sources = List.of(
                writeSource(
                        srcDir,
                        "kotlin.Unit",
                        "package kotlin;\n"
                                + "public final class Unit {\n"
                                + "    public static final Unit INSTANCE = new Unit();\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "kotlin.jvm.functions.Function0",
                        "package kotlin.jvm.functions;\n"
                                + "public interface Function0<R> {\n"
                                + "    R invoke();\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.undo.ACUndoable",
                        "package com.live2d.undo;\npublic abstract class ACUndoable {}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.undo.GroupUndo",
                        "package com.live2d.undo;\npublic final class GroupUndo extends ACUndoable {}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.type.CDrawableGuid",
                        "package com.live2d.type;\n"
                                + "import java.util.Objects;\n"
                                + "public final class CDrawableGuid {\n"
                                + "    private final String value;\n"
                                + "    public CDrawableGuid(String value) { this.value = value; }\n"
                                + "    @Override public boolean equals(Object o) {\n"
                                + "        return o instanceof CDrawableGuid other && Objects.equals(value, other.value);\n"
                                + "    }\n"
                                + "    @Override public int hashCode() { return Objects.hashCode(value); }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.pack.CECompletePack",
                        "package com.live2d.cubism.pack;\npublic final class CECompletePack {}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.model.CModelSource",
                        "package com.live2d.cubism.doc.model;\n"
                                + "import com.live2d.type.CDrawableGuid;\n"
                                + "import java.io.File;\n"
                                + "import java.nio.charset.StandardCharsets;\n"
                                + "import java.nio.file.Files;\n"
                                + "import java.util.ArrayList;\n"
                                + "import java.util.List;\n"
                                + "public final class CModelSource {\n"
                                + "    public final List<Item> meshes = new ArrayList<>();\n"
                                + "    public final List<Item> deformers = new ArrayList<>();\n"
                                + "    public final List<Item> params = new ArrayList<>();\n"
                                + "    public static final class IdWrapper {\n"
                                + "        private final String id;\n"
                                + "        public IdWrapper(String id) { this.id = id; }\n"
                                + "        public String getIdString() { return id; }\n"
                                + "    }\n"
                                + "    public static final class Item {\n"
                                + "        private final CDrawableGuid guid;\n"
                                + "        private final IdWrapper id;\n"
                                + "        public Item(String guid, String id) {\n"
                                + "            this.guid = new CDrawableGuid(guid);\n"
                                + "            this.id = new IdWrapper(id);\n"
                                + "        }\n"
                                + "        public CDrawableGuid getGuid() { return guid; }\n"
                                + "        public IdWrapper getId() { return id; }\n"
                                + "    }\n"
                                + "    public Object getTextureManager() { return null; }\n"
                                + "    public List<Item> getAllArtMeshes() { return meshes; }\n"
                                + "    public List<Item> getAllDeformers() { return deformers; }\n"
                                + "    public List<Item> getAllParameters() { return params; }\n"
                                + "    public void setName(String name) {}\n"
                                + "    public boolean saveModel(File f, boolean flag) throws Exception {\n"
                                + "        Files.writeString(f.toPath(), \"SAVED-CMO3\", StandardCharsets.UTF_8);\n"
                                + "        return true;\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.model.CModel",
                        "package com.live2d.cubism.doc.model;\n"
                                + "public final class CModel {\n"
                                + "    private final CModelSource src;\n"
                                + "    public CModel(CModelSource src) { this.src = src; }\n"
                                + "    public CModelSource getSource() { return src; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.modeling.CModelingDocument",
                        "package com.live2d.cubism.doc.modeling;\n"
                                + "import com.live2d.cubism.doc.model.CModel;\n"
                                + "import com.live2d.cubism.doc.model.CModelSource;\n"
                                + "public final class CModelingDocument {\n"
                                + "    public final CModel model;\n"
                                + "    private final CModelingEditMode_Main mode = new CModelingEditMode_Main();\n"
                                + "    public CModelingDocument(CModelSource src) { this.model = new CModel(src); }\n"
                                + "    public CModel getModel() { return model; }\n"
                                + "    public CModelingEditMode_Main getCurrentEditMode() { return mode; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.doc.modeling.CModelingEditMode_Main",
                        "package com.live2d.cubism.doc.modeling;\n"
                                + "public final class CModelingEditMode_Main {\n"
                                + "    public boolean isEditing() { return false; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.view.context.CEViewContext_ModelingView",
                        "package com.live2d.cubism.view.context;\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingDocument;\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingEditMode_Main;\n"
                                + "public final class CEViewContext_ModelingView {\n"
                                + "    private final CModelingDocument doc;\n"
                                + "    private final CModelingEditMode_Main mode = new CModelingEditMode_Main();\n"
                                + "    public CEViewContext_ModelingView(CModelingDocument doc) { this.doc = doc; }\n"
                                + "    public CModelingDocument getDoc() { return doc; }\n"
                                + "    public com.live2d.cubism.doc.model.CModel getModel() { return doc.getModel(); }\n"
                                + "    public CModelingEditMode_Main getCurrentEditMode() { return mode; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com.live2d.cubism.CEAppCtrl",
                        "package com.live2d.cubism;\n"
                                + "import com.live2d.cubism.doc.model.CModelSource;\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingDocument;\n"
                                + "import com.live2d.cubism.pack.CECompletePack;\n"
                                + "import com.live2d.cubism.view.context.CEViewContext_ModelingView;\n"
                                + "public final class CEAppCtrl {\n"
                                + "    public static final Companion Companion = new Companion();\n"
                                + "    private static final CEAppCtrl INSTANCE = new CEAppCtrl();\n"
                                + "    private final CModelSource dstSource = new CModelSource();\n"
                                + "    private final CModelingDocument doc = new CModelingDocument(dstSource);\n"
                                + "    private final CEViewContext_ModelingView view = new CEViewContext_ModelingView(doc);\n"
                                + "    private final CECompletePack completePack = new CECompletePack();\n"
                                + "    public CEAppCtrl() {\n"
                                + "        dstSource.meshes.add(new CModelSource.Item(\"dst-g1\", \"DstMesh1\"));\n"
                                + "        dstSource.deformers.add(new CModelSource.Item(\"def-0\", \"ExistingDeformer\"));\n"
                                + "        dstSource.params.add(new CModelSource.Item(\"par-0\", \"ParamExisting\"));\n"
                                + "    }\n"
                                + "    public static final class Companion {\n"
                                + "        public CEAppCtrl " + instanceGetter + "() { return INSTANCE; }\n"
                                + "    }\n"
                                + "    public Object getCurrentViewContext() { return view; }\n"
                                + "    public Object getCurrentEditMode() { return view.getCurrentEditMode(); }\n"
                                + "    public CECompletePack getCompletePack() { return completePack; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        idMergeTypeFqcn,
                        "package " + idMergeTypePkg + ";\n" + "public enum " + idMergeTypeSimple
                                + " { OVERWRITE, ADD }\n"),
                writeSource(
                        srcDir,
                        mergeLabelFqcn,
                        "package " + mergeLabelPkg + ";\n" + "public final class " + mergeLabelSimple + " {}\n"),
                writeSource(
                        srcDir,
                        mergeConfigPkg + ".FakeNameMergeMode",
                        "package " + mergeConfigPkg + ";\n" + "public enum FakeNameMergeMode { SKIP, RENAME }\n"),
                writeSource(
                        srcDir,
                        mergeConfigFqcn,
                        "package " + mergeConfigPkg + ";\n"
                                + "import " + idMergeTypeFqcn + ";\n"
                                + "import " + mergeLabelFqcn + ";\n"
                                + "public final class " + mergeConfigSimple + " {\n"
                                + "    public static final Companion " + instanceField + " = new Companion();\n"
                                + "    public final " + idMergeTypeSimple + " idMode;\n"
                                + "    public final FakeNameMergeMode physicsMode;\n"
                                + "    public final " + mergeLabelSimple + " l1;\n"
                                + "    public final " + mergeLabelSimple + " l2;\n"
                                + "    public final " + mergeLabelSimple + " l3;\n"
                                + "    public final " + mergeLabelSimple + " l4;\n"
                                + "    public " + mergeConfigSimple + "(" + idMergeTypeSimple
                                + " idMode, FakeNameMergeMode physicsMode, " + mergeLabelSimple + " l1, "
                                + mergeLabelSimple + " l2, " + mergeLabelSimple + " l3, " + mergeLabelSimple
                                + " l4) {\n"
                                + "        this.idMode = idMode; this.physicsMode = physicsMode;\n"
                                + "        this.l1 = l1; this.l2 = l2; this.l3 = l3; this.l4 = l4;\n"
                                + "    }\n"
                                + "    public static final class Companion {\n"
                                + "        public " + mergeConfigSimple + " defaultConfig() {\n"
                                + "            " + mergeLabelSimple + " d = new " + mergeLabelSimple + "();\n"
                                + "            return new " + mergeConfigSimple + "(" + idMergeTypeSimple
                                + ".OVERWRITE, FakeNameMergeMode.RENAME, d, d, d, d);\n"
                                + "        }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        chooserViewFqcn,
                        "package " + chooserViewPkg + ";\n"
                                + "import java.io.File;\n"
                                + "public final class " + chooserViewSimple + " {\n"
                                + "    public static final Companion " + instanceField + " = new Companion();\n"
                                + "    public static final class Companion {\n"
                                + "        public File " + localDirMethod + "() { return new File(\"" + escapedLocal
                                + "\"); }\n"
                                + "        public File " + officialDirMethod + "() { return new File(\""
                                + escapedOfficial + "\"); }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        templatePkg + ".FakeTemplateBase",
                        "package " + templatePkg + ";\n" + "public abstract class FakeTemplateBase {}\n"),
                writeSource(
                        srcDir,
                        templatePkg + ".FakeTemplateModel",
                        "package " + templatePkg + ";\n"
                                + "import com.live2d.cubism.doc.model.CModelSource;\n"
                                + "import java.io.File;\n"
                                + "import javax.swing.SwingUtilities;\n"
                                + "public final class FakeTemplateModel extends FakeTemplateBase {\n"
                                + "    public static volatile int LOAD_COUNT = 0;\n"
                                + "    public static volatile int LOAD_OFF_EDT_COUNT = 0;\n"
                                + "    public static volatile int LOAD_ON_EDT_COUNT = 0;\n"
                                + "    public static volatile boolean FAIL_OFF_EDT = false;\n"
                                + "    public static final a " + companionField + " = new a();\n"
                                + "    private final CModelSource source;\n"
                                + "    public FakeTemplateModel(CModelSource src) { this.source = src; }\n"
                                + "    public CModelSource getSource() { return source; }\n"
                                + "    public static final class a {\n"
                                + "        public FakeTemplateModel load(File file) {\n"
                                + "            final boolean onEdt = SwingUtilities.isEventDispatchThread();\n"
                                + "            if (FAIL_OFF_EDT && !onEdt) {\n"
                                + "                throw new IllegalStateException(\"EDT required\");\n"
                                + "            }\n"
                                + "            LOAD_COUNT++;\n"
                                + "            if (onEdt) { LOAD_ON_EDT_COUNT++; } else { LOAD_OFF_EDT_COUNT++; }\n"
                                + "            CModelSource src = new CModelSource();\n"
                                + "            src.meshes.add(new CModelSource.Item(\"src-g1\", \"SrcMesh1\"));\n"
                                + "            return new FakeTemplateModel(src);\n"
                                + "        }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        templatePkg + ".FakeMergeWrapper",
                        "package " + templatePkg + ";\n"
                                + "import com.live2d.cubism.doc.model.CModelSource;\n"
                                + "import com.live2d.undo.GroupUndo;\n"
                                + "import " + mergeConfigFqcn + ";\n"
                                + "import java.util.List;\n"
                                + "public final class FakeMergeWrapper extends FakeTemplateBase {\n"
                                + "    public static final a " + companionField + " = new a();\n"
                                + "    private final CModelSource dst;\n"
                                + "    public FakeMergeWrapper(CModelSource dst) { this.dst = dst; }\n"
                                + "    public CModelSource applyMerge(GroupUndo undo, List<?> opts, "
                                + mergeConfigSimple
                                + " cfg) {\n"
                                + "        dst.deformers.add(new CModelSource.Item(\"def-1\", \"AddedDeformer1\"));\n"
                                + "        dst.params.add(new CModelSource.Item(\"par-1\", \"ParamAdded1\"));\n"
                                + "        return dst;\n"
                                + "    }\n"
                                + "    public static final class a {\n"
                                + "        public FakeMergeWrapper create(CModelSource dst, List<?> guids) {\n"
                                + "            return new FakeMergeWrapper(dst);\n"
                                + "        }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        templatePkg + ".FakePairManager",
                        "package " + templatePkg + ";\n"
                                + "import com.live2d.type.CDrawableGuid;\n"
                                + "import java.util.ArrayList;\n"
                                + "import java.util.LinkedHashMap;\n"
                                + "import java.util.List;\n"
                                + "import java.util.Map;\n"
                                + "public final class FakePairManager {\n"
                                + "    private final Map<CDrawableGuid, CDrawableGuid> pairs = new LinkedHashMap<>();\n"
                                + "    private final List<CDrawableGuid> targets = new ArrayList<>();\n"
                                + "    public Map<CDrawableGuid, CDrawableGuid> getPairs() { return pairs; }\n"
                                + "    public List<CDrawableGuid> getTargets() { return targets; }\n"
                                + "    public void clearPairs() { pairs.clear(); }\n"
                                + "    public boolean addPair(CDrawableGuid dst, CDrawableGuid src) {\n"
                                + "        pairs.put(dst, src);\n"
                                + "        return true;\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        templatePkg + ".FakeSession",
                        "package " + templatePkg + ";\n"
                                + "import com.live2d.cubism.doc.modeling.CModelingDocument;\n"
                                + "import com.live2d.cubism.pack.CECompletePack;\n"
                                + "import com.live2d.type.CDrawableGuid;\n"
                                + "import java.io.File;\n"
                                + "public final class FakeSession {\n"
                                + "    private final FakePairManager pairManager = new FakePairManager();\n"
                                + "    public FakeTemplateModel templateModel;\n"
                                + "    public File file;\n"
                                + "    public FakeSession(FakeTemplateBase base, CECompletePack pack, CModelingDocument doc) {}\n"
                                + "    public void setTemplate(FakeTemplateModel model) { this.templateModel = model; }\n"
                                + "    public void setFile(File f) { this.file = f; }\n"
                                + "    public void setFiles(File[] fs) {}\n"
                                + "    public void initPairing() {\n"
                                + "        pairManager.getTargets().clear();\n"
                                + "        pairManager.getTargets().add(new CDrawableGuid(\"dst-g1\"));\n"
                                + "        pairManager.addPair(new CDrawableGuid(\"dst-g1\"), new CDrawableGuid(\"src-g1\"));\n"
                                + "    }\n"
                                + "    public FakePairManager getPairManager() { return pairManager; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        templatePkg + ".FakeApplyEngine",
                        "package " + templatePkg + ";\n"
                                + "import kotlin.Unit;\n"
                                + "import kotlin.jvm.functions.Function0;\n"
                                + "public final class FakeApplyEngine {\n"
                                + "    public static final FakeApplyEngine " + instanceField
                                + " = new FakeApplyEngine();\n"
                                + "    public void apply(FakeSession session, Function0<Unit> callback) {\n"
                                + "        String tag = \"apply template auto\";\n"
                                + "        if (tag.isEmpty()) { throw new IllegalStateException(); }\n"
                                + "        if (callback != null) { callback.invoke(); }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        templatePkg + ".FakeDialogController",
                        "package " + templatePkg + ";\n"
                                + "import com.live2d.undo.GroupUndo;\n"
                                + "import " + mergeConfigFqcn + ";\n"
                                + "import java.io.File;\n"
                                + "import java.util.List;\n"
                                + "import kotlin.Unit;\n"
                                + "import kotlin.jvm.functions.Function0;\n"
                                + "public final class FakeDialogController {\n"
                                + "    public static final a " + companionField + " = new a();\n"
                                + "    public void runApply(FakeSession session, Function0<Unit> cb) {\n"
                                + "        FakeApplyEngine." + instanceField + ".apply(session, cb);\n"
                                + "    }\n"
                                + "    public static final class a {\n"
                                + "        public File dir() { return new File(\".\"); }\n"
                                + "        public void merge(FakeMergeWrapper w, GroupUndo u, List<?> l, "
                                + mergeConfigSimple + " c) {\n"
                                + "            w.applyMerge(u, l, c);\n"
                                + "        }\n"
                                + "    }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        chooserLoaderFqcn,
                        "package " + chooserLoaderPkg + ";\n"
                                + "import " + templatePkg + ".FakeDialogController;\n"
                                + "import " + templatePkg + ".FakeSession;\n"
                                + "import " + templatePkg + ".FakeTemplateModel;\n"
                                + "import java.io.File;\n"
                                + "public final class " + chooserLoaderSimple + " {\n"
                                + "    private final FakeSession session;\n"
                                + "    public " + chooserLoaderSimple
                                + "(FakeSession session) { this.session = session; }\n"
                                + "    public void load(File file) {\n"
                                + "        FakeDialogController." + companionField + ".dir();\n"
                                + "        FakeTemplateModel m = FakeTemplateModel." + companionField + ".load(file);\n"
                                + "        session.setTemplate(m);\n"
                                + "        session.setFiles(new File[] {file});\n"
                                + "        session.initPairing();\n"
                                + "    }\n"
                                + "}\n"));

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available for fake host compilation");
        final List<String> args = new java.util.ArrayList<>();
        args.add("-d");
        args.add(classesDir.toString());
        for (Path src : sources) {
            args.add(src.toString());
        }
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)));
        return new URLClassLoader(new URL[] {classesDir.toUri().toURL()}, null);
    }

    @Test
    void resolverLinksInstalledCubismJarsStructurallyWhenPresent() throws Exception {
        final String programFiles = System.getenv("ProgramFiles");
        if (programFiles == null || programFiles.isBlank()) {
            return;
        }
        final Path root = Path.of(programFiles);
        final List<Path> candidates = List.of(
                root.resolve("Live2D Cubism 5.1").resolve("app").resolve("lib").resolve("Live2D_Cubism.jar"),
                root.resolve("Live2D Cubism 5.2.03")
                        .resolve("app")
                        .resolve("lib")
                        .resolve("Live2D_Cubism.jar"),
                root.resolve("Live2D Cubism 5.3.04")
                        .resolve("app")
                        .resolve("lib")
                        .resolve("Live2D_Cubism.jar"));
        for (Path jar : candidates) {
            if (!Files.isRegularFile(jar)) {
                continue;
            }
            final Path libDir = jar.getParent();
            final URL[] urls;
            try (var stream = Files.list(libDir)) {
                urls = stream.filter(p -> p.getFileName().toString().endsWith(".jar"))
                        .map(p -> {
                            try {
                                return p.toUri().toURL();
                            } catch (Exception ex) {
                                throw new RuntimeException(ex);
                            }
                        })
                        .toArray(URL[]::new);
            }
            try (URLClassLoader loader = new URLClassLoader(urls, null)) {
                final NativeModelTemplateResolver.ResolvedTemplateApi api = NativeModelTemplateResolver.resolve(loader);
                assertNotNull(api.sessionCtor(), jar.toString());
                assertNotNull(api.templateModelFactory(), jar.toString());
                assertNotNull(api.mergeWrapperFactory(), jar.toString());
                assertNotNull(api.mergeWrapperApply(), jar.toString());
                assertNotNull(api.applyEngineMethod(), jar.toString());
                assertTrue(api.pairGetMap() != null || api.pairMapField() != null, jar.toString());
                assertNotNull(api.pairAdd(), jar.toString());
                assertSame(api, NativeModelTemplateResolver.resolve(loader));
            }
        }
    }
}
