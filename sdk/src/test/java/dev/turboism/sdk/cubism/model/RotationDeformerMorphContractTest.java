package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Contract tests for RotationDeformer morph & evaluation snapshots and backward-compatible defaults. */
class RotationDeformerMorphContractTest {

    @Test
    void rotationMorphSnapshotValidatesAndDefensivelyCopiesKeys() {
        var id = new DeformerId("rot-1");
        var form = new RotationDeformerForm(15f, 10f, 20f, 1.25f, false, true);
        var base = new RotationMorphSnapshot.Form("f-base", form, 1f);
        var keyForm = new RotationMorphSnapshot.Form("f-key", form, .5f);
        var key = new RotationMorphSnapshot.Key("p-guid", 0f, keyForm);

        var snapshot = new RotationMorphSnapshot(id, "src-guid", base, List.of(key));
        assertEquals(id, snapshot.deformerId());
        assertEquals("src-guid", snapshot.sourceGuid());
        assertEquals(base, snapshot.base());
        assertEquals(List.of(key), snapshot.keys());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.keys().clear());

        assertThrows(IllegalArgumentException.class, () -> new RotationMorphSnapshot.Form(" ", form, 1f));
        assertThrows(IllegalArgumentException.class, () -> new RotationMorphSnapshot.Form("f", form, -0.1f));
        assertThrows(IllegalArgumentException.class, () -> new RotationMorphSnapshot.Form("f", form, 1.1f));
        assertThrows(IllegalArgumentException.class, () -> new RotationMorphSnapshot.Key("p", Float.NaN, keyForm));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationMorphSnapshot.Key("p", Float.POSITIVE_INFINITY, keyForm));
    }

    @Test
    void rotationEvaluationSnapshotValidatesFields() {
        var id = new DeformerId("rot-1");
        var calc = new RotationDeformerForm(30f, 1f, 2f, 1.5f, false, false);
        var interp = new RotationDeformerForm(15f, 0f, 0f, 1.0f, true, false);
        var snapshot = new RotationEvaluationSnapshot(
                id, "src-guid", 5f, calc, interp, Optional.of("f0"), true, true, false, true);
        assertEquals(id, snapshot.deformerId());
        assertEquals("src-guid", snapshot.sourceGuid());
        assertEquals(5f, snapshot.baseAngle());
        assertEquals(calc, snapshot.calculatedForm());
        assertEquals(interp, snapshot.interpolatedForm());
        assertEquals(Optional.of("f0"), snapshot.currentKeyformGuid());
        assertTrue(snapshot.currentKeyformStored());
        assertTrue(snapshot.currentKeyformIsDefault());
        assertFalse(snapshot.defaultKeyformLocked());
        assertTrue(snapshot.hasMorphTargets());

        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationEvaluationSnapshot(
                        id, " ", 0f, calc, interp, Optional.empty(), false, false, false, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationEvaluationSnapshot(
                        id, "src", Float.NaN, calc, interp, Optional.empty(), false, false, false, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationEvaluationSnapshot(
                        id, "src", 0f, calc, interp, Optional.of(" "), true, false, false, false));
    }

    @Test
    void defaultMethodsThrowUnsupportedOperationExceptionForBackwardCompatibility() {
        var rotation = (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new AssertionError("unexpected non-default call: " + method.getName());
                });
        var param = new ParameterId("ParamMorph");
        var form = new RotationDeformerForm(0f, 0f, 0f, 1f, false, false);

        assertThrows(UnsupportedOperationException.class, rotation::evaluationSnapshot);
        assertThrows(UnsupportedOperationException.class, rotation::morphSnapshot);
        assertThrows(UnsupportedOperationException.class, () -> rotation.createOpacityMorphKeyform(param, 1f, 0.5f));
        assertThrows(UnsupportedOperationException.class, () -> rotation.createMorphKeyform(param, 1f, form));
    }
}
