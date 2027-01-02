package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseGroupEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseParameterEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseUpdateRequest;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies {@link NativeRandomPoseBridge} config read/write/verify and 21-version-safe execution
 * via {@code doExecute(CParameter)} without relying on {@code isExecute(CParameterId)}.
 */
class NativeRandomPoseBridgeTest {

    @TempDir
    static Path stubRoot;

    private static URLClassLoader stubLoader;

    @BeforeAll
    static void compileStubs() throws IOException {
        final Path srcDir = stubRoot.resolve("src");
        final Path outDir = stubRoot.resolve("out");
        Files.createDirectories(outDir);

        writeSource(srcDir, "com/live2d/core/a.java", """
                package com.live2d.core;
                public final class a {}
                """);
        writeSource(srcDir, "com/live2d/core/ICopyable.java", """
                package com.live2d.core;
                public interface ICopyable {
                    ICopyable deepCopy(a ctx);
                    void reinit(ICopyable other, a ctx);
                }
                """);
        writeSource(srcDir, "com/live2d/cubism/doc/model/id/CParameterId.java", """
                package com.live2d.cubism.doc.model.id;
                import java.util.Objects;
                public final class CParameterId {
                    private final String id;
                    public CParameterId(String id) { this.id = id; }
                    public String getIdString() { return id; }
                    @Override public boolean equals(Object o) { return o instanceof CParameterId other && Objects.equals(id, other.id); }
                    @Override public int hashCode() { return Objects.hashCode(id); }
                    @Override public String toString() { return id; }
                }
                """);
        writeSource(srcDir, "com/live2d/cubism/doc/model/id/CParameterGroupId.java", """
                package com.live2d.cubism.doc.model.id;
                import java.util.Objects;
                public final class CParameterGroupId {
                    private final String id;
                    public CParameterGroupId(String id) { this.id = id; }
                    public String getIdString() { return id; }
                    @Override public boolean equals(Object o) { return o instanceof CParameterGroupId other && Objects.equals(id, other.id); }
                    @Override public int hashCode() { return Objects.hashCode(id); }
                    @Override public String toString() { return id; }
                }
                """);
        writeSource(srcDir, "com/live2d/cubism/doc/model/randomPose/CRandomPoseSetting.java", """
                package com.live2d.cubism.doc.model.randomPose;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                import com.live2d.cubism.doc.model.id.CParameterGroupId;
                import com.live2d.cubism.doc.model.id.CParameterId;
                import java.util.LinkedHashMap;
                import java.util.Map;
                public final class CRandomPoseSetting implements ICopyable {
                    public static final class CRandomPoseParamData {
                        private boolean enable = true;
                        public boolean isEnable() { return enable; }
                        public void setEnable(boolean enable) { this.enable = enable; }
                    }
                    public static final class CRandomPoseGroupData {
                        private boolean expand = false;
                        public boolean isExpand() { return expand; }
                        public void setExpand(boolean expand) { this.expand = expand; }
                    }
                    private final Map<CParameterId, CRandomPoseParamData> parameters = new LinkedHashMap<>();
                    private final Map<CParameterGroupId, CRandomPoseGroupData> groups = new LinkedHashMap<>();
                    private int scrollPosition = 12;
                    public Map<CParameterId, CRandomPoseParamData> getParameters() { return parameters; }
                    public Map<CParameterGroupId, CRandomPoseGroupData> getGroups() { return groups; }
                    public int getScrollPositionForGUI() { return scrollPosition; }
                    @Override
                    public CRandomPoseSetting deepCopy(a ctx) {
                        CRandomPoseSetting copy = new CRandomPoseSetting();
                        copy.scrollPosition = this.scrollPosition;
                        for (Map.Entry<CParameterId, CRandomPoseParamData> entry : parameters.entrySet()) {
                            CRandomPoseParamData data = new CRandomPoseParamData();
                            data.setEnable(entry.getValue().isEnable());
                            copy.parameters.put(new CParameterId(entry.getKey().getIdString()), data);
                        }
                        for (Map.Entry<CParameterGroupId, CRandomPoseGroupData> entry : groups.entrySet()) {
                            CRandomPoseGroupData data = new CRandomPoseGroupData();
                            data.setExpand(entry.getValue().isExpand());
                            copy.groups.put(new CParameterGroupId(entry.getKey().getIdString()), data);
                        }
                        return copy;
                    }
                    @Override
                    public void reinit(ICopyable other, a ctx) {
                        CRandomPoseSetting src = (CRandomPoseSetting) other;
                        this.scrollPosition = src.scrollPosition;
                        this.parameters.clear();
                        for (Map.Entry<CParameterId, CRandomPoseParamData> entry : src.parameters.entrySet()) {
                            CRandomPoseParamData data = new CRandomPoseParamData();
                            data.setEnable(entry.getValue().isEnable());
                            this.parameters.put(new CParameterId(entry.getKey().getIdString()), data);
                        }
                        this.groups.clear();
                        for (Map.Entry<CParameterGroupId, CRandomPoseGroupData> entry : src.groups.entrySet()) {
                            CRandomPoseGroupData data = new CRandomPoseGroupData();
                            data.setExpand(entry.getValue().isExpand());
                            this.groups.put(new CParameterGroupId(entry.getKey().getIdString()), data);
                        }
                    }
                    public Object doExecute(Object parameter) {
                        try {
                            Object id = parameter.getClass().getMethod("getId").invoke(parameter);
                            CRandomPoseParamData data = parameters.get(id);
                            return (data == null || data.isEnable()) ? parameter : null;
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    }
                }
                """);
        writeSource(srcDir, "com/live2d/cubism/doc/model/randomPose/CRandomPoseSettingManager.java", """
                package com.live2d.cubism.doc.model.randomPose;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                import java.util.ArrayList;
                import java.util.List;
                public final class CRandomPoseSettingManager implements ICopyable {
                    private final List<CRandomPoseSetting> settings = new ArrayList<>();
                    private int currentIndex;
                    public int verifyCalls;
                    public int deepCopyCalls;
                    public int reinitCalls;
                    public boolean failNextVerify;
                    public boolean dropMutationOnVerify;
                    public CRandomPoseSettingManager() {
                        settings.add(new CRandomPoseSetting());
                        settings.add(new CRandomPoseSetting());
                    }
                    public List<CRandomPoseSetting> getSettings() { return settings; }
                    public int getCurrentIndex() { return currentIndex; }
                    public void setCurrentIndex(int currentIndex) { this.currentIndex = currentIndex; }
                    public CRandomPoseSetting getCurrent() { return settings.get(currentIndex); }
                    public void verify() {
                        verifyCalls++;
                        if (failNextVerify) {
                            failNextVerify = false;
                            throw new IllegalStateException("Simulated verify failure");
                        }
                        if (dropMutationOnVerify) {
                            dropMutationOnVerify = false;
                            currentIndex = 0;
                            for (CRandomPoseSetting setting : settings) {
                                setting.getParameters().clear();
                                setting.getGroups().clear();
                            }
                        }
                    }
                    @Override
                    public CRandomPoseSettingManager deepCopy(a ctx) {
                        deepCopyCalls++;
                        CRandomPoseSettingManager copy = new CRandomPoseSettingManager();
                        copy.settings.clear();
                        for (CRandomPoseSetting setting : settings) {
                            copy.settings.add(setting.deepCopy(ctx));
                        }
                        copy.currentIndex = this.currentIndex;
                        return copy;
                    }
                    @Override
                    public void reinit(ICopyable other, a ctx) {
                        reinitCalls++;
                        CRandomPoseSettingManager src = (CRandomPoseSettingManager) other;
                        this.settings.clear();
                        for (CRandomPoseSetting setting : src.settings) {
                            this.settings.add(setting.deepCopy(ctx));
                        }
                        this.currentIndex = src.currentIndex;
                    }
                }
                """);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final List<String> files = new ArrayList<>();
        try (var stream = Files.walk(srcDir)) {
            stream.filter(p -> p.toString().endsWith(".java")).forEach(p -> files.add(p.toString()));
        }
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.toString());
        args.addAll(files);
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "stub compilation must succeed");
        stubLoader = new URLClassLoader(new URL[] {outDir.toUri().toURL()}, null);
    }

    private static void writeSource(final Path srcDir, final String rel, final String content) throws IOException {
        final Path file = srcDir.resolve(rel);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @Test
    void readsUpdatesVerifiesAndExecutesUsingDoExecuteOnly() throws Exception {
        final Class<?> settingCls =
                Class.forName("com.live2d.cubism.doc.model.randomPose.CRandomPoseSetting", true, stubLoader);
        final Class<?> paramIdCls = Class.forName("com.live2d.cubism.doc.model.id.CParameterId", true, stubLoader);

        final Object preset0 = settingCls.getDeclaredConstructor().newInstance();
        final Object preset1 = settingCls.getDeclaredConstructor().newInstance();
        final FakeManager manager = new FakeManager(List.of(preset0, preset1));
        final FakeModelSource source = new FakeModelSource(manager);

        final RandomPoseCatalog initial = NativeRandomPoseBridge.readCatalog(source);
        assertTrue(initial.available());
        assertEquals(0, initial.currentIndex());
        assertEquals(2, initial.presets().size());
        assertEquals(12, initial.presets().get(0).scrollPosition());

        final RandomPoseCatalog updated = NativeRandomPoseBridge.updateConfig(
                stubLoader,
                source,
                new RandomPoseUpdateRequest(
                        1,
                        1,
                        List.of(
                                new RandomPoseParameterEntry("ParamAngleX", true),
                                new RandomPoseParameterEntry("ParamAngleY", false)),
                        List.of(new RandomPoseGroupEntry("ParamGroupHead", true))));
        assertEquals(1, updated.currentIndex());
        assertEquals(1, manager.verifyCalls);
        assertEquals(1, source.updateModelInstancesCalls);
        assertEquals(2, updated.presets().get(1).parameters().size());
        assertTrue(updated.presets().get(1).parameters().get(0).enabled());
        assertFalse(updated.presets().get(1).parameters().get(1).enabled());
        assertTrue(updated.presets().get(1).groups().get(0).expanded());

        // Execute random pose against preset 1: ParamAngleX enabled, ParamAngleY disabled
        final FakeParameter paramX = new FakeParameter(
                paramIdCls.getDeclaredConstructor(String.class).newInstance("ParamAngleX"), -30.0F, 30.0F, 0.0F);
        final FakeParameter paramY = new FakeParameter(
                paramIdCls.getDeclaredConstructor(String.class).newInstance("ParamAngleY"), -30.0F, 30.0F, 7.5F);
        final FakeParameterSet parameterSet = new FakeParameterSet(List.of(paramX, paramY));
        final NativePhysicsSimulatorBridge.HostContext context = new NativePhysicsSimulatorBridge.HostContext(
                stubLoader,
                new FakeApp(),
                new Object(),
                new Object(),
                new Object(),
                source,
                new Object(),
                parameterSet);

        final List<String> randomized = NativeRandomPoseBridge.executeRandomPose(context, null);
        assertEquals(List.of("ParamAngleX"), randomized, "only enabled parameters must be randomized");
        assertTrue(paramX.value >= -30.0F && paramX.value <= 30.0F);
        assertEquals(7.5F, paramY.value, 1e-6F, "disabled parameter value must remain untouched");
        assertEquals(2, source.updateModelInstancesCalls);

        // Out-of-range presetIndex must fail closed
        assertThrows(IllegalArgumentException.class, () -> NativeRandomPoseBridge.executeRandomPose(context, 99));
    }

    @Test
    void transactionalUpdateAdmitsSimpleUndoMarksDirtyPublishesCommitAndRefreshesOnUndoRedo() throws Exception {
        final Object manager = newCopyableManager();
        final StubModelSource source = new StubModelSource(manager);
        final FakeAuthoringWriter writer = new FakeAuthoringWriter(stubLoader);
        final List<String> committed = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(
                writer, createUndoResolver(), (subject, label) -> committed.add(subject + "|" + label));

        final RandomPoseCatalog before = NativeRandomPoseBridge.readCatalog(source);
        final RandomPoseUpdateRequest request = new RandomPoseUpdateRequest(
                1,
                1,
                List.of(
                        new RandomPoseParameterEntry("ParamAngleX", true),
                        new RandomPoseParameterEntry("ParamAngleY", false)),
                List.of(new RandomPoseGroupEntry("ParamGroupHead", true)));

        final RandomPoseCatalog after = NativeRandomPoseBridge.updateConfig(stubLoader, source, runtime, request);

        assertEquals(1, writer.applyCount, "exactly one authoring transaction must execute");
        assertEquals("cubism.model.physics.update-random-pose", writer.lastWrite.operationId());
        assertEquals("Turboism: Update Random Pose Settings", writer.lastWrite.label());
        assertEquals("physics:random-pose", writer.lastWrite.targetIdentity());
        assertEquals("PhysicsSimulator.updateRandomPoseConfig", writer.lastWrite.refusalLabel());
        assertTrue(
                writer.lastWrite.refreshRequirements().contains(EditorRefreshRequirement.MARK_DIRTY),
                "transaction must request MARK_DIRTY");
        assertTrue(
                writer.lastWrite.refreshRequirements().contains(EditorRefreshRequirement.MODEL_INSTANCES),
                "transaction must request MODEL_INSTANCES");
        assertTrue(
                writer.lastWrite.refreshRequirements().contains(EditorRefreshRequirement.CANVAS),
                "transaction must request CANVAS");
        assertEquals(1, writer.lastEdit.undos.size(), "exactly one SimpleUndo must be admitted");
        assertEquals(
                manager, writer.lastEdit.undos.get(0).target, "SimpleUndo target must be CRandomPoseSettingManager");
        assertEquals(
                List.of("physics:random-pose|Turboism: Update Random Pose Settings"),
                committed,
                "afterCommit must publish semantic commit notification");
        assertEquals(1, after.currentIndex());
        assertTrue(readIntField(manager, "deepCopyCalls") >= 1, "before-state deepCopy must be captured");
        assertEquals(1, readIntField(manager, "verifyCalls"));
        assertEquals(1, source.updateModelInstancesCalls);

        // Simulate native Undo replay: restores before snapshot and invokes replay listener.
        writer.lastEdit.undos.get(0).replayUndo(stubLoader);
        assertEquals(before, NativeRandomPoseBridge.readCatalog(source), "Undo must restore prior catalog");
        assertEquals(2, readIntField(manager, "verifyCalls"), "Undo replay listener must invoke verify()");
        assertEquals(2, source.updateModelInstancesCalls, "Undo replay listener must invoke updateModelInstances()");

        // Simulate native Redo replay: reapplies after snapshot and invokes replay listener.
        writer.lastEdit.undos.get(0).replayRedo(stubLoader);
        assertEquals(after, NativeRandomPoseBridge.readCatalog(source), "Redo must restore updated catalog");
        assertEquals(3, readIntField(manager, "verifyCalls"), "Redo replay listener must invoke verify()");
        assertEquals(3, source.updateModelInstancesCalls, "Redo replay listener must invoke updateModelInstances()");
    }

    @Test
    void identicalUpdateShortCircuitsWithoutAdmittingUndoOrMarkingDirty() throws Exception {
        final Object manager = newCopyableManager();
        final StubModelSource source = new StubModelSource(manager);
        final FakeAuthoringWriter writer = new FakeAuthoringWriter(stubLoader);
        final List<String> committed = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(
                writer, createUndoResolver(), (subject, label) -> committed.add(subject + "|" + label));

        final RandomPoseUpdateRequest request = new RandomPoseUpdateRequest(
                1,
                1,
                List.of(
                        new RandomPoseParameterEntry("ParamAngleX", true),
                        new RandomPoseParameterEntry("ParamAngleY", false)),
                List.of(new RandomPoseGroupEntry("ParamGroupHead", true)));

        final RandomPoseCatalog first = NativeRandomPoseBridge.updateConfig(stubLoader, source, runtime, request);
        assertEquals(1, writer.applyCount);
        assertEquals(1, committed.size());

        // Repeating the identical request must short-circuit with no new Undo entry or refresh.
        final RandomPoseCatalog second = NativeRandomPoseBridge.updateConfig(stubLoader, source, runtime, request);
        assertEquals(first, second);
        assertEquals(1, writer.applyCount, "identical write must not open a new transaction");
        assertEquals(1, committed.size(), "identical write must not publish a duplicate commit");
        assertEquals(1, readIntField(manager, "verifyCalls"), "identical write must not invoke verify()");
        assertEquals(1, source.updateModelInstancesCalls, "identical write must not refresh model instances");

        // An empty request with no fields set must also short-circuit.
        final RandomPoseCatalog empty = NativeRandomPoseBridge.updateConfig(
                stubLoader, source, runtime, new RandomPoseUpdateRequest(null, null, List.of(), List.of()));
        assertEquals(first, empty);
        assertEquals(1, writer.applyCount, "empty write must not open a transaction");
    }

    @Test
    void outOfRangeIndicesFailBeforeOpeningTransaction() throws Exception {
        final Object manager = newCopyableManager();
        final StubModelSource source = new StubModelSource(manager);
        final FakeAuthoringWriter writer = new FakeAuthoringWriter(stubLoader);
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(writer, createUndoResolver(), (s, l) -> {});

        assertThrows(
                IllegalArgumentException.class,
                () -> NativeRandomPoseBridge.updateConfig(
                        stubLoader, source, runtime, new RandomPoseUpdateRequest(99, null, List.of(), List.of())));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeRandomPoseBridge.updateConfig(
                        stubLoader,
                        source,
                        runtime,
                        new RandomPoseUpdateRequest(
                                null, 99, List.of(new RandomPoseParameterEntry("ParamAngleX", false)), List.of())));
        assertEquals(0, writer.applyCount, "invalid indices must be rejected before transaction admission");
    }

    @Test
    void failedMutationCompensatesViaDeepCopyAndReinit() throws Exception {
        final Object manager = newCopyableManager();
        final StubModelSource source = new StubModelSource(manager);
        final FakeAuthoringWriter writer = new FakeAuthoringWriter(stubLoader);
        final List<String> committed = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(
                writer, createUndoResolver(), (subject, label) -> committed.add(subject + "|" + label));

        final RandomPoseCatalog before = NativeRandomPoseBridge.readCatalog(source);
        setBooleanField(manager, "failNextVerify", true);

        final RandomPoseUpdateRequest request = new RandomPoseUpdateRequest(
                1,
                1,
                List.of(new RandomPoseParameterEntry("ParamAngleX", false)),
                List.of(new RandomPoseGroupEntry("ParamGroupHead", true)));

        assertThrows(
                IllegalStateException.class,
                () -> NativeRandomPoseBridge.updateConfig(stubLoader, source, runtime, request));
        assertTrue(writer.compensated, "failed mutation must trigger compensation");
        assertTrue(writer.restoredVerified, "restored postcondition must confirm rollback");
        assertEquals(1, readIntField(manager, "reinitCalls"), "compensation must call reinit()");
        assertEquals(before, NativeRandomPoseBridge.readCatalog(source), "manager state must be restored to before");
        assertTrue(committed.isEmpty(), "failed transaction must not publish afterCommit");
    }

    @Test
    void failedPostconditionVerificationCompensatesViaDeepCopyAndReinit() throws Exception {
        final Object manager = newCopyableManager();
        final StubModelSource source = new StubModelSource(manager);
        final FakeAuthoringWriter writer = new FakeAuthoringWriter(stubLoader);
        final List<String> committed = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(
                writer, createUndoResolver(), (subject, label) -> committed.add(subject + "|" + label));

        // Seed non-empty initial state so rollback restores a non-trivial catalog.
        final RandomPoseCatalog seeded = NativeRandomPoseBridge.updateConfig(
                stubLoader,
                source,
                runtime,
                new RandomPoseUpdateRequest(
                        1,
                        0,
                        List.of(new RandomPoseParameterEntry("ParamAngleX", true)),
                        List.of(new RandomPoseGroupEntry("ParamGroupHead", false))));
        committed.clear();

        // Simulate a host verify() that silently wipes the mutation so verifyApplied returns false.
        setBooleanField(manager, "dropMutationOnVerify", true);
        final RandomPoseUpdateRequest nextRequest = new RandomPoseUpdateRequest(
                0,
                1,
                List.of(new RandomPoseParameterEntry("ParamAngleY", false)),
                List.of(new RandomPoseGroupEntry("ParamGroupBody", true)));

        assertThrows(
                IllegalStateException.class,
                () -> NativeRandomPoseBridge.updateConfig(stubLoader, source, runtime, nextRequest));
        assertTrue(writer.compensated, "failed verifyApplied must trigger compensation");
        assertTrue(writer.restoredVerified, "restored postcondition must confirm rollback");
        assertEquals(1, readIntField(manager, "reinitCalls"), "compensation must call reinit()");
        assertEquals(seeded, NativeRandomPoseBridge.readCatalog(source), "manager state must be restored to seeded");
        assertTrue(committed.isEmpty(), "failed postcondition must not publish afterCommit");
    }

    @Test
    void updateRandomPoseConfigFailsClosedWithoutAuthoringRuntime() {
        NativePhysicsSimulatorBridge.disconnectAuthoringRuntime();
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeRandomPoseBridge.updateRandomPoseConfig(
                        new RandomPoseUpdateRequest(0, null, List.of(), List.of())));
    }

    private static Object newCopyableManager() throws Exception {
        final Class<?> managerCls =
                Class.forName("com.live2d.cubism.doc.model.randomPose.CRandomPoseSettingManager", true, stubLoader);
        return managerCls.getDeclaredConstructor().newInstance();
    }

    private static int readIntField(final Object target, final String fieldName) throws Exception {
        return target.getClass().getField(fieldName).getInt(target);
    }

    private static void setBooleanField(final Object target, final String fieldName, final boolean value)
            throws Exception {
        target.getClass().getField(fieldName).setBoolean(target, value);
    }

    private static VerifiedMemberResolver createUndoResolver() {
        final String simpleUndoOwner = FakeSimpleUndo.class.getName().replace('.', '/');
        final String listenerOwner = FakeUndoListener.class.getName().replace('.', '/');
        final String editOwner = FakeCompoundEdit.class.getName().replace('.', '/');
        final List<StaticSelector> selectors = List.of(
                StaticSelector.constructor(
                        "cubism.editor-model.simple-undo.create",
                        simpleUndoOwner,
                        "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-model.undo.add-listener",
                        simpleUndoOwner,
                        "addUndoListener",
                        "(Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("cubism.editor-model.undo-listener.class", listenerOwner),
                StaticSelector.method(
                        "cubism.editor-model.undo.add",
                        editOwner,
                        "addEdit",
                        "(Ljava/lang/Object;Z)Z",
                        StaticSelector.ACCESS_PUBLIC));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "editor-random-pose",
                Set.of("cubism.editor-model.random-pose.write"),
                selectors,
                NativeRandomPoseBridgeTest.class.getClassLoader());
    }

    public interface FakeUndoListener {
        void onUndoReplay(Object event);
    }

    public static final class FakeSimpleUndo {
        final String label;
        final Object target;
        final List<FakeUndoListener> listeners = new ArrayList<>();
        Object beforeSnapshot;
        Object afterSnapshot;

        public FakeSimpleUndo(final String label, final Object target, final Object unused) {
            this.label = label;
            this.target = target;
        }

        public void addUndoListener(final Object listener) {
            listeners.add((FakeUndoListener) listener);
        }

        void captureBefore(final ClassLoader loader) {
            beforeSnapshot = copyTarget(loader, target);
        }

        void captureAfter(final ClassLoader loader) {
            afterSnapshot = copyTarget(loader, target);
        }

        void replayUndo(final ClassLoader loader) {
            reinitTarget(loader, target, beforeSnapshot);
            for (final FakeUndoListener listener : listeners) {
                listener.onUndoReplay(this);
            }
        }

        void replayRedo(final ClassLoader loader) {
            reinitTarget(loader, target, afterSnapshot);
            for (final FakeUndoListener listener : listeners) {
                listener.onUndoReplay(this);
            }
        }

        private static Object copyTarget(final ClassLoader loader, final Object target) {
            final Object ctx = NativePhysicsSimulatorBridge.newInstance(
                    NativePhysicsSimulatorBridge.type(loader, "com.live2d.core.a"), new Class<?>[0]);
            return NativePhysicsSimulatorBridge.invoke(target, "deepCopy", ctx);
        }

        private static void reinitTarget(final ClassLoader loader, final Object target, final Object snapshot) {
            final Object ctx = NativePhysicsSimulatorBridge.newInstance(
                    NativePhysicsSimulatorBridge.type(loader, "com.live2d.core.a"), new Class<?>[0]);
            NativePhysicsSimulatorBridge.invoke(target, "reinit", snapshot, ctx);
        }
    }

    public static final class FakeCompoundEdit {
        final List<FakeSimpleUndo> undos = new ArrayList<>();

        public boolean addEdit(final Object undo, final boolean significant) {
            undos.add((FakeSimpleUndo) undo);
            return true;
        }
    }

    private static final class FakeAuthoringWriter implements EditorAuthoringWriter {
        private final ClassLoader loader;
        int applyCount;
        EditorAuthoringWrite lastWrite;
        FakeCompoundEdit lastEdit;
        boolean compensated;
        boolean restoredVerified;

        FakeAuthoringWriter(final ClassLoader loader) {
            this.loader = loader;
        }

        @Override
        public void apply(final EditorAuthoringWrite write) {
            applyCount++;
            lastWrite = write;
            lastEdit = new FakeCompoundEdit();
            compensated = false;
            restoredVerified = false;
            final EditorUndoContribution contribution = write.contribution(() -> true);
            contribution.undoAdmission().admit(lastEdit, write.label());
            for (final FakeSimpleUndo undo : lastEdit.undos) {
                undo.captureBefore(loader);
            }
            try {
                contribution.mutation().run();
                if (!contribution.applied().getAsBoolean()) {
                    throw new IllegalStateException("Postcondition readback failed for " + write.operationId());
                }
            } catch (RuntimeException failure) {
                compensated = true;
                contribution.compensation().run();
                restoredVerified = contribution.restored().getAsBoolean();
                throw failure;
            }
            for (final FakeSimpleUndo undo : lastEdit.undos) {
                undo.captureAfter(loader);
            }
            contribution.afterCommit().run();
        }
    }

    public static final class StubModelSource {
        private final Object manager;
        int updateModelInstancesCalls;

        StubModelSource(final Object manager) {
            this.manager = manager;
        }

        public Object getRandomPoseSetting() {
            return manager;
        }

        public void updateModelInstances() {
            updateModelInstancesCalls++;
        }
    }

    public static final class FakeManager {
        private final List<Object> settings;
        private int currentIndex;
        int verifyCalls;

        FakeManager(final List<Object> settings) {
            this.settings = settings;
        }

        public List<Object> getSettings() {
            return settings;
        }

        public int getCurrentIndex() {
            return currentIndex;
        }

        public void setCurrentIndex(final int currentIndex) {
            this.currentIndex = currentIndex;
        }

        public Object getCurrent() {
            return settings.get(currentIndex);
        }

        public void verify() {
            verifyCalls++;
        }
    }

    public static final class FakeModelSource {
        private final FakeManager manager;
        int updateModelInstancesCalls;

        FakeModelSource(final FakeManager manager) {
            this.manager = manager;
        }

        public FakeManager getRandomPoseSetting() {
            return manager;
        }

        public void updateModelInstances() {
            updateModelInstancesCalls++;
        }
    }

    public static final class FakeParameterSet {
        private final List<Object> parameters;

        FakeParameterSet(final List<Object> parameters) {
            this.parameters = parameters;
        }

        public List<Object> getParameters() {
            return parameters;
        }
    }

    public static final class FakeParameter {
        private final Object id;
        private final FakeParameterSource source;
        float value;

        FakeParameter(final Object id, final float min, final float max, final float initial) {
            this.id = id;
            this.source = new FakeParameterSource(min, max);
            this.value = initial;
        }

        public Object getId() {
            return id;
        }

        public FakeParameterSource getSource() {
            return source;
        }

        public void setValue(final float value) {
            this.value = value;
        }
    }

    public static final class FakeParameterSource {
        private final float min;
        private final float max;

        FakeParameterSource(final float min, final float max) {
            this.min = min;
            this.max = max;
        }

        public float getMinValue() {
            return min;
        }

        public float getMaxValue() {
            return max;
        }
    }

    public static final class FakeApp {
        public Object getCompletePack() {
            return null;
        }
    }
}
