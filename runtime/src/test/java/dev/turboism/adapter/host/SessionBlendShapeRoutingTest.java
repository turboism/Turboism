package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link SessionModel} forwards every {@link BlendShapeOperations} method through
 * the session generation guard and rejects stale-generation calls before touching the delegate.
 */
class SessionBlendShapeRoutingTest {

    @Test
    void blendShapeExtendedOperationsForwardWhenCurrentAndRejectStaleGeneration() {
        final var host = new DynamicCubismModelAccess();
        host.connect(() -> {
            throw new AssertionError("A retained view must not look up an active model");
        });
        final var calls = new ArrayList<String>();
        final var color = new Color(0.5f, 0.25f, 0.75f, 1f);
        final var blendDelegate = new BlendShapeOperations() {
            @Override
            public Snapshot snapshot() {
                calls.add("snapshot");
                return null;
            }

            @Override
            public Metadata metadata() {
                calls.add("metadata");
                return new Metadata("src", "base", List.of(), List.of());
            }

            @Override
            public List<WeightLimit> weightLimits() {
                calls.add("weightLimits");
                return List.of();
            }

            @Override
            public void bind(final List<Float> keys) {
                calls.add("bind");
            }

            @Override
            public void deleteKey(final float key) {
                calls.add("deleteKey:" + key);
            }

            @Override
            public void unbind() {
                calls.add("unbind");
            }

            @Override
            public void moveKey(final float fromKey, final float toKey) {
                calls.add("moveKey:" + fromKey + "->" + toKey);
            }

            @Override
            public void write(final float key, final Geometry geometry) {
                calls.add("write");
            }

            @Override
            public void writeDrawOrder(final float key, final int drawOrder) {
                calls.add("writeDrawOrder:" + key + ":" + drawOrder);
            }

            @Override
            public Map<String, Integer> formDrawOrders() {
                calls.add("formDrawOrders");
                return Map.of("f1", 700);
            }

            @Override
            public void writeMultiplyColor(final float key, final Color c) {
                calls.add("writeMultiplyColor:" + key);
            }

            @Override
            public Map<String, Color> formMultiplyColors() {
                calls.add("formMultiplyColors");
                return Map.of("f1", color);
            }

            @Override
            public void writeScreenColor(final float key, final Color c) {
                calls.add("writeScreenColor:" + key);
            }

            @Override
            public Map<String, Color> formScreenColors() {
                calls.add("formScreenColors");
                return Map.of("f1", color);
            }

            @Override
            public void setWeightLimits(final List<WeightLimit> limits) {
                calls.add("setWeightLimits");
            }
        };
        final var bindingOps = (ParameterBindingOperations) Proxy.newProxyInstance(
                ParameterBindingOperations.class.getClassLoader(),
                new Class<?>[] {ParameterBindingOperations.class},
                (p, m, a) -> "blendShapes".equals(m.getName()) ? blendDelegate : null);
        final var delegateModel = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (p, m, a) -> "parameterBindings".equals(m.getName()) ? bindingOps : null);

        final long generation = host.generation();
        final var sessionModel = new SessionModel(host, generation, generation, new ModelId("model"), delegateModel);
        final var blend = sessionModel
                .parameterBindings(new ParameterId("ParamBlend"))
                .blendShapes(ParameterBindingTarget.artMesh(new ArtMeshId("mesh")));

        assertEquals(new BlendShapeOperations.Metadata("src", "base", List.of(), List.of()), blend.metadata());
        assertEquals(List.of(), blend.weightLimits());
        blend.deleteKey(0.5f);
        blend.unbind();
        blend.moveKey(0.5f, 0.75f);
        blend.writeDrawOrder(1f, 700);
        assertEquals(Map.of("f1", 700), blend.formDrawOrders());
        blend.writeMultiplyColor(1f, color);
        assertEquals(Map.of("f1", color), blend.formMultiplyColors());
        blend.writeScreenColor(1f, color);
        assertEquals(Map.of("f1", color), blend.formScreenColors());
        assertEquals(11, calls.size());
        calls.clear();

        host.deactivate();
        assertThrows(IllegalStateException.class, blend::metadata);
        assertThrows(IllegalStateException.class, blend::weightLimits);
        assertThrows(IllegalStateException.class, () -> blend.deleteKey(0.5f));
        assertThrows(IllegalStateException.class, blend::unbind);
        assertThrows(IllegalStateException.class, () -> blend.moveKey(0.5f, 0.75f));
        assertThrows(IllegalStateException.class, () -> blend.writeDrawOrder(1f, 700));
        assertThrows(IllegalStateException.class, blend::formDrawOrders);
        assertThrows(IllegalStateException.class, () -> blend.writeMultiplyColor(1f, color));
        assertThrows(IllegalStateException.class, blend::formMultiplyColors);
        assertThrows(IllegalStateException.class, () -> blend.writeScreenColor(1f, color));
        assertThrows(IllegalStateException.class, blend::formScreenColors);
        assertTrue(calls.isEmpty());
    }
}
