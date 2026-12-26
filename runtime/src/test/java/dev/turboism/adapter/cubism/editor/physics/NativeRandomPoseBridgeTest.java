package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
                import com.live2d.cubism.doc.model.id.CParameterGroupId;
                import com.live2d.cubism.doc.model.id.CParameterId;
                import java.util.LinkedHashMap;
                import java.util.Map;
                public final class CRandomPoseSetting {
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
