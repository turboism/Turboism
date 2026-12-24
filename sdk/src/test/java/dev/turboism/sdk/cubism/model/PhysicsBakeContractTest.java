package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class PhysicsBakeContractTest {

    @Test
    void bakeTargetValidatesNonBlankFields() {
        final var target = new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1");
        assertEquals("Anim1", target.animationName());
        assertEquals("scene-1", target.sceneGuid());
        assertEquals("track-1", target.trackGuid());

        assertThrows(
                IllegalArgumentException.class, () -> new PhysicsSettings.PhysicsBakeTarget(" ", "scene-1", "track-1"));
        assertThrows(
                IllegalArgumentException.class, () -> new PhysicsSettings.PhysicsBakeTarget("Anim1", "", "track-1"));
        assertThrows(
                IllegalArgumentException.class, () -> new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", null));
    }

    @Test
    void bakeRequestValidatesAndDefensivelyCopiesFilters() {
        final var target = new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1");
        final var groups = new LinkedHashSet<>(Set.of("PhysicsSetting1"));
        final var outputs = new LinkedHashSet<>(Set.of(new ParameterId("ParamHairFront")));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                target,
                Optional.of(0),
                Optional.of(60),
                groups,
                outputs,
                Optional.of(60.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                true);

        groups.add("Mutated");
        outputs.add(new ParameterId("ParamMutated"));

        assertEquals(Set.of("PhysicsSetting1"), request.physicsGroupIds());
        assertEquals(Set.of(new ParameterId("ParamHairFront")), request.outputParameterIds());
        assertThrows(
                UnsupportedOperationException.class,
                () -> request.physicsGroupIds().add("X"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> request.outputParameterIds().add(new ParameterId("ParamX")));

        assertThrows(
                IllegalArgumentException.class,
                () -> new PhysicsSettings.PhysicsBakeRequest(
                        target,
                        Optional.of(10),
                        Optional.of(5),
                        Set.of(),
                        Set.of(),
                        Optional.empty(),
                        false,
                        PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                        false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PhysicsSettings.PhysicsBakeRequest(
                        target,
                        Optional.empty(),
                        Optional.empty(),
                        Set.of(),
                        Set.of(),
                        Optional.of(0.0),
                        false,
                        PhysicsSettings.CurveMode.EVERY_FRAME,
                        false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PhysicsSettings.PhysicsBakeRequest(
                        target,
                        Optional.empty(),
                        Optional.empty(),
                        Set.of(" "),
                        Set.of(),
                        Optional.empty(),
                        false,
                        PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                        false));
    }

    @Test
    void bakeResultValidatesAndDefensivelyCopiesCounts() {
        final var counts = new LinkedHashMap<ParameterId, Integer>();
        counts.put(new ParameterId("ParamHairFront"), 12);
        final var result = new PhysicsSettings.PhysicsBakeResult(
                "Anim1",
                "scene-1",
                "track-1",
                0,
                60,
                30.0,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                Optional.of("scene-copy-1"),
                12,
                counts);
        counts.put(new ParameterId("ParamHairBack"), 5);

        assertEquals(Map.of(new ParameterId("ParamHairFront"), 12), result.keyframeCountsByParameter());
        assertTrue(result.backupSceneGuid().isPresent());
        assertThrows(
                UnsupportedOperationException.class,
                () -> result.keyframeCountsByParameter().put(new ParameterId("X"), 1));
    }

    @Test
    void defaultCubismModelBakePhysicsFailsClosed() {
        final CubismModel stub = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.empty(),
                Optional.empty(),
                Set.of(),
                Set.of(),
                Optional.empty(),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                false);
        assertThrows(UnsupportedOperationException.class, () -> stub.bakePhysics(request));
        assertThrows(UnsupportedOperationException.class, () -> stub.bakePhysicsAsync(request));
        assertThrows(NullPointerException.class, () -> stub.bakePhysics(null));
        assertThrows(NullPointerException.class, () -> stub.bakePhysicsAsync(null));
    }
}
