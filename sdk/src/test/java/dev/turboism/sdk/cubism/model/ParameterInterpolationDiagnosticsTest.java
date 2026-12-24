package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Verifies additive ParameterInterpolationDiagnostics and fail-closed BlendShape interpolation defaults. */
final class ParameterInterpolationDiagnosticsTest {
    private static final ParameterInterpolation ELLIPSE =
            new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 2, 1.0f);

    @Test
    void parameterInterpolationPreservesThreeComponentBinaryAndSourceLayout() {
        final RecordComponent[] components = ParameterInterpolation.class.getRecordComponents();
        assertEquals(3, components.length);
        assertEquals("method", components[0].getName());
        assertEquals(ParameterInterpolation.Method.class, components[0].getType());
        assertEquals("insertPointCount", components[1].getName());
        assertEquals(int.class, components[1].getType());
        assertEquals("angleScale", components[2].getName());
        assertEquals(float.class, components[2].getType());
    }

    @Test
    void diagnosticsValidatesInputsAndDefensivelyCopiesExtendedKeys() {
        final List<Float> mutable = new ArrayList<>(List.of(0.0f, 0.5f, 1.0f));
        final ParameterInterpolationDiagnostics diagnostics =
                new ParameterInterpolationDiagnostics(ELLIPSE, true, false, true, mutable);
        mutable.add(2.0f);

        assertEquals(ELLIPSE, diagnostics.settings());
        assertTrue(diagnostics.enabled());
        assertFalse(diagnostics.illegal());
        assertTrue(diagnostics.containsIllegal());
        assertEquals(List.of(0.0f, 0.5f, 1.0f), diagnostics.extendedKeys());
        assertThrows(
                UnsupportedOperationException.class,
                () -> diagnostics.extendedKeys().add(3.0f));

        assertThrows(
                NullPointerException.class,
                () -> new ParameterInterpolationDiagnostics(null, false, false, false, List.of()));
        assertThrows(
                NullPointerException.class,
                () -> new ParameterInterpolationDiagnostics(ELLIPSE, false, false, false, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterInterpolationDiagnostics(ELLIPSE, false, false, false, List.of(Float.NaN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterInterpolationDiagnostics(
                        ELLIPSE, false, false, false, List.of(Float.POSITIVE_INFINITY)));
    }

    @Test
    void defaultDiagnosticsAndBlendShapeInterpolationMethodsFailClosed() {
        final ParameterBindingTarget target = ParameterBindingTarget.artMesh(new ArtMeshId("ArtMesh1"));
        final ParameterId paramId = new ParameterId("ParamBlend");

        final ParameterBindingOperations bindingOps = defaultProxy(ParameterBindingOperations.class);
        assertThrows(UnsupportedOperationException.class, () -> bindingOps.interpolationDiagnostics(target));

        final MorphTargets morphTargets = defaultProxy(MorphTargets.class);
        assertThrows(UnsupportedOperationException.class, () -> morphTargets.interpolationDiagnostics(paramId));

        final BlendShapeOperations blendOps = defaultProxy(BlendShapeOperations.class);
        assertThrows(UnsupportedOperationException.class, blendOps::interpolation);
        assertThrows(UnsupportedOperationException.class, blendOps::interpolationDiagnostics);
        assertThrows(UnsupportedOperationException.class, () -> blendOps.setInterpolation(ELLIPSE));
        assertThrows(UnsupportedOperationException.class, blendOps::removeInterpolation);
        assertThrows(UnsupportedOperationException.class, blendOps::bakeExtendedInterpolation);
    }

    @SuppressWarnings("unchecked")
    private static <T> T defaultProxy(final Class<T> iface) {
        return (T) java.lang.reflect.Proxy.newProxyInstance(
                iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new AssertionError("Unexpected non-default method: " + method.getName());
                });
    }
}
