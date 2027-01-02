package dev.turboism.adapter.cubism.editor.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorGlueAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorKeyformWriter;
import dev.turboism.adapter.cubism.editor.object.EditorOrdinaryKeyformWriteSupport;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorGlueAuthoringReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueKeyform;
import dev.turboism.sdk.cubism.model.GlueKeyformValues;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport.Check;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport.Operation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class EditorGlueKeyformAccessTest {

    private static final String M = "cubism.editor-model.";
    private static final String H = "cubism.editor-history.semantic.";

    @Test
    void glueKeyformReadsWritesBatchNoOpsRejectsDefaultSharedStaleAndCompensatesFailure() {
        final var source = new FakeGlueSource();
        final var resolver = resolver("5.3.04", null);
        final var writeCalls = new AtomicInteger();
        final EditorKeyformWriter writer = (form, prop, label, mutation, applied, comp, restored) -> {
            writeCalls.incrementAndGet();
            try {
                mutation.run();
                if (!applied.getAsBoolean()) {
                    comp.run();
                    assertTrue(restored.getAsBoolean());
                    throw new IllegalStateException("postcondition failed");
                }
            } catch (RuntimeException ex) {
                comp.run();
                assertTrue(restored.getAsBoolean());
                throw ex;
            }
        };

        // Support metadata reports GLUE_VALUES present.
        final var support = EditorOrdinaryKeyformWriteSupport.readGlue(resolver, true);
        assertEquals(Check.PRESENT, support.selectorsFor(Operation.GLUE_VALUES));
        final var missingSet =
                EditorOrdinaryKeyformWriteSupport.readGlue(resolver("5.3.04", M + "glue-form.set-intensity"), true);
        assertEquals(Check.ABSENT, missingSet.selectorsFor(Operation.GLUE_VALUES));

        EditorHostThread.dispatch("glue keyform test", () -> {
            final GlueAuthoringSnapshot before =
                    new EditorGlueAuthoringReadAccess(resolver).read(new GlueId("Glue1"), source);
            assertEquals(3, before.forms().size());
            assertEquals(0.5f, before.forms().get(1).intensity());

            // Default keyform lookup is readable and marked defaultKeyform() == true, but rejects writes.
            final GlueKeyform defaultKf = EditorGlueKeyformAccess.open(
                    resolver,
                    new GlueId("Glue1"),
                    () -> source,
                    List.of(new Coordinate("param-x", 0f)),
                    () -> {},
                    writer);
            assertTrue(defaultKf.defaultKeyform());
            assertThrows(UnsupportedOperationException.class, () -> defaultKf.setIntensity(0.25f));
            assertEquals(0, writeCalls.get());

            // Non-default keyform lookup and single-keyform write.
            final GlueKeyform rightKf = EditorGlueKeyformAccess.open(
                    resolver,
                    new GlueId("Glue1"),
                    () -> source,
                    List.of(new Coordinate("param-x", 1f)),
                    () -> {},
                    writer);
            assertFalse(rightKf.defaultKeyform());
            assertEquals("gf2", rightKf.snapshot().formGuid());
            rightKf.setIntensity(0.8f);
            assertEquals(1, writeCalls.get());
            assertEquals(0.8f, rightKf.snapshot().intensity());

            // Equal intensity is a no-op.
            rightKf.setIntensity(0.8f);
            assertEquals(1, writeCalls.get());

            // Batch write updates multiple non-default keyforms in one write call.
            final GlueAuthoringSnapshot mid =
                    new EditorGlueAuthoringReadAccess(resolver).read(new GlueId("Glue1"), source);
            EditorGlueKeyformAccess.writeValues(
                    resolver,
                    new GlueId("Glue1"),
                    () -> source,
                    mid,
                    List.of(
                            new GlueKeyformValues(List.of(new Coordinate("param-x", -1f)), "gf0", Optional.of(0.2f)),
                            new GlueKeyformValues(List.of(new Coordinate("param-x", 1f)), "gf2", Optional.of(0.9f))),
                    () -> {},
                    writer);
            assertEquals(2, writeCalls.get());
            final GlueAuthoringSnapshot afterBatch =
                    new EditorGlueAuthoringReadAccess(resolver).read(new GlueId("Glue1"), source);
            assertEquals(0.2f, afterBatch.forms().get(0).intensity());
            assertEquals(0.5f, afterBatch.forms().get(1).intensity());
            assertEquals(0.9f, afterBatch.forms().get(2).intensity());

            // Stale expected snapshot is rejected before calling writer.
            assertThrows(
                    IllegalStateException.class,
                    () -> EditorGlueKeyformAccess.writeValues(
                            resolver,
                            new GlueId("Glue1"),
                            () -> source,
                            mid,
                            List.of(new GlueKeyformValues(
                                    List.of(new Coordinate("param-x", 1f)), "gf2", Optional.of(0.1f))),
                            () -> {},
                            writer));
            assertEquals(2, writeCalls.get());

            // Failure during setter triggers compensation rollback to exact prior values.
            source.forms.get(2).failNext = true;
            assertThrows(
                    RuntimeException.class,
                    () -> EditorGlueKeyformAccess.writeValues(
                            resolver,
                            new GlueId("Glue1"),
                            () -> source,
                            afterBatch,
                            List.of(
                                    new GlueKeyformValues(
                                            List.of(new Coordinate("param-x", -1f)), "gf0", Optional.of(0.7f)),
                                    new GlueKeyformValues(
                                            List.of(new Coordinate("param-x", 1f)), "gf2", Optional.of(0.3f))),
                            () -> {},
                            writer));
            assertEquals(afterBatch, new EditorGlueAuthoringReadAccess(resolver).read(new GlueId("Glue1"), source));

            // Undeclared coordinate key fails with IllegalArgumentException.
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EditorGlueKeyformAccess.open(
                            resolver,
                            new GlueId("Glue1"),
                            () -> source,
                            List.of(new Coordinate("param-x", 0.5f)),
                            () -> {},
                            writer));

            // Shared form reference is rejected on write.
            source.grid.rows.get("gf2").add(source.grid.rows.get("gf0").remove(0));
            final GlueAuthoringSnapshot shared =
                    new EditorGlueAuthoringReadAccess(resolver).read(new GlueId("Glue1"), source);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EditorGlueKeyformAccess.writeValues(
                            resolver,
                            new GlueId("Glue1"),
                            () -> source,
                            shared,
                            List.of(new GlueKeyformValues(
                                    List.of(new Coordinate("param-x", 1f)), "gf2", Optional.of(0.4f))),
                            () -> {},
                            writer));
            return null;
        });
    }

    private static VerifiedMemberResolver resolver(final String version, final String omitAlias) {
        final var map = new LinkedHashMap<String, StaticSelector>();
        final List<StaticSelector> all = List.of(
                method(M + "parameter-controllable-source.guid", FakeGlueSource.class, "guid"),
                method(M + "guid.value", Guid.class, "value"),
                method(M + "form-guid.value", Guid.class, "value"),
                method(M + "glue-source.target-art-mesh-a", FakeGlueSource.class, "targetA"),
                method(M + "glue-source.target-art-mesh-b", FakeGlueSource.class, "targetB"),
                method(M + "art-mesh-source.guid", FakeArtMesh.class, "guid"),
                method(M + "glue-source.bind-vertex-uids", FakeGlueSource.class, "bindVertexUids"),
                method(M + "glue-source.weights", FakeGlueSource.class, "weights"),
                method(M + "glue-source.keyforms", FakeGlueSource.class, "keyforms"),
                method(M + "glue-form.intensity", FakeGlueForm.class, "intensity"),
                method(M + "glue-form.set-intensity", FakeGlueForm.class, "setIntensity", float.class),
                method(H + "form.guid", FakeGlueForm.class, "guid"),
                method(M + "parameter-controllable.keyform-grid", FakeGlueSource.class, "grid"),
                method(M + "keyform-grid.bindings", FakeGrid.class, "bindings"),
                method(H + "keyform-grid.forms-for-guid", FakeGrid.class, "rowsFor", Guid.class),
                method(H + "keyform-binding.parameter", FakeBinding.class, "parameter"),
                method(M + "keyform-binding.parameter-guid", FakeBinding.class, "parameterGuid"),
                method(M + "keyform-binding.parameter-id", FakeBinding.class, "parameterId"),
                method(M + "keyform-binding.keys", FakeBinding.class, "keys"),
                method(H + "keyform-on-grid.access-key", FakeRow.class, "accessKey"),
                method(H + "keyform-access-key.coordinates", FakeAccessKey.class, "coordinates"),
                method(H + "key-on-parameter.binding", FakeCoordinate.class, "binding"),
                method(H + "key-on-parameter.value", FakeCoordinate.class, "value"),
                method(M + "parameter-source.minimum", FakeParameter.class, "min"),
                method(M + "parameter-source.default", FakeParameter.class, "def"),
                method(M + "parameter-source.maximum", FakeParameter.class, "max"),
                method(M + "id.value", Id.class, "value"));
        for (final var s : all) {
            if (!s.alias().equals(omitAlias)) map.put(s.alias(), s);
        }
        for (final var alias : EditorHistoryReadSelectorContract.REQUIRED_ALIASES) {
            if (!alias.equals(omitAlias)) {
                map.putIfAbsent(alias, StaticSelector.classSelector(alias, "host/Unused"));
            }
        }
        for (final var alias : EditorGlueKeyformSelectorContract.REQUIRED_ALIASES) {
            if (!alias.equals(omitAlias)) {
                map.putIfAbsent(alias, StaticSelector.classSelector(alias, "host/Unused"));
            }
        }
        for (final var alias : EditorGlueAuthoringReadSelectorContract.REQUIRED_ALIASES) {
            if (!alias.equals(omitAlias)) {
                map.putIfAbsent(alias, StaticSelector.classSelector(alias, "host/Unused"));
            }
        }
        final var caps = new HashSet<String>();
        caps.addAll(EditorGlueAuthoringReadSelectorContract.CAPABILITY_IDS);
        caps.add(EditorGlueKeyformSelectorContract.CAPABILITY_ID);
        caps.add("cubism.editor-history.read");
        return TestVerifiedResolvers.create(
                version,
                EditorGlueKeyformSelectorContract.ADAPTER_SLICE_ID,
                caps,
                List.copyOf(map.values()),
                FakeGlueSource.class.getClassLoader());
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final Class<?>... params) {
        try {
            final Method m = owner.getMethod(name, params);
            return StaticSelector.method(
                    alias, owner.getName().replace('.', '/'), name, descriptor(m), StaticSelector.ACCESS_PUBLIC);
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    private static String descriptor(final Method m) {
        final StringBuilder sb = new StringBuilder("(");
        for (final Class<?> p : m.getParameterTypes()) sb.append(typeDesc(p));
        sb.append(')').append(typeDesc(m.getReturnType()));
        return sb.toString();
    }

    private static String typeDesc(final Class<?> t) {
        if (t == void.class) return "V";
        if (t == float.class) return "F";
        if (t == int.class) return "I";
        if (t == boolean.class) return "Z";
        if (t.isArray()) return t.getName().replace('.', '/');
        return "L" + t.getName().replace('.', '/') + ";";
    }

    public record Guid(String value) {}

    public record Id(String value) {}

    public static final class FakeParameter {
        public Guid guid() {
            return new Guid("param-x");
        }

        public Id id() {
            return new Id("ParamAngleX");
        }

        public float min() {
            return -1f;
        }

        public float def() {
            return 0f;
        }

        public float max() {
            return 1f;
        }
    }

    public record FakeArtMesh(Guid guid) {}

    public static final class FakeBinding {
        final FakeParameter param = new FakeParameter();

        public FakeParameter parameter() {
            return param;
        }

        public Guid parameterGuid() {
            return param.guid();
        }

        public Id parameterId() {
            return param.id();
        }

        public List<Float> keys() {
            return List.of(-1f, 0f, 1f);
        }
    }

    public record FakeCoordinate(FakeBinding binding, float value) {}

    public record FakeAccessKey(List<FakeCoordinate> coordinates) {}

    public record FakeRow(FakeAccessKey accessKey) {}

    public static final class FakeGrid {
        final FakeBinding binding = new FakeBinding();
        final Map<String, List<FakeRow>> rows = new HashMap<>();

        FakeGrid() {
            rows.put(
                    "gf0",
                    new ArrayList<>(
                            List.of(new FakeRow(new FakeAccessKey(List.of(new FakeCoordinate(binding, -1f)))))));
            rows.put(
                    "gf1",
                    new ArrayList<>(List.of(new FakeRow(new FakeAccessKey(List.of(new FakeCoordinate(binding, 0f)))))));
            rows.put(
                    "gf2",
                    new ArrayList<>(List.of(new FakeRow(new FakeAccessKey(List.of(new FakeCoordinate(binding, 1f)))))));
        }

        public List<FakeBinding> bindings() {
            return List.of(binding);
        }

        public List<FakeRow> rowsFor(final Guid guid) {
            return rows.getOrDefault(guid.value(), List.of());
        }
    }

    public static final class FakeGlueForm {
        final Guid guid;
        float intensity;
        boolean failNext;

        FakeGlueForm(final String guid, final float intensity) {
            this.guid = new Guid(guid);
            this.intensity = intensity;
        }

        public Guid guid() {
            return guid;
        }

        public float intensity() {
            return intensity;
        }

        public void setIntensity(final float value) {
            if (failNext) {
                failNext = false;
                throw new IllegalStateException("simulated Glue intensity write failure");
            }
            this.intensity = value;
        }
    }

    public static final class FakeGlueSource {
        final FakeGrid grid = new FakeGrid();
        final List<FakeGlueForm> forms =
                List.of(new FakeGlueForm("gf0", 0.25f), new FakeGlueForm("gf1", 0.5f), new FakeGlueForm("gf2", 0.75f));

        final FakeArtMesh meshA = new FakeArtMesh(new Guid("mesh-a"));
        final FakeArtMesh meshB = new FakeArtMesh(new Guid("mesh-b"));

        public Guid guid() {
            return new Guid("glue-src-1");
        }

        public FakeArtMesh targetA() {
            return meshA;
        }

        public FakeArtMesh targetB() {
            return meshB;
        }

        public long[] bindVertexUids() {
            return new long[] {1L, 2L};
        }

        public float[] weights() {
            return new float[] {0.5f, 0.5f};
        }

        public List<FakeGlueForm> keyforms() {
            return forms;
        }

        public FakeGrid grid() {
            return grid;
        }
    }
}
