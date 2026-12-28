package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EditorEditExtensionInterpolationRequestTest {

    @Test
    void acceptsAllSupportedInterpolationTypesAndValidBoundaries() {
        final EditorEditExtensionInterpolationRequest linearZero = new EditorEditExtensionInterpolationRequest(
                "  ParamAngleX  ",
                EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR,
                0,
                Float.MIN_VALUE);
        assertEquals("ParamAngleX", linearZero.parameterId());
        assertEquals(EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR, linearZero.interpolationType());
        assertEquals(0, linearZero.divisionCount());
        assertEquals(Float.MIN_VALUE, linearZero.radius());
        assertEquals(EditorParameterizedCommand.EDIT_EXTENSION_INTERPOLATION, linearZero.command());

        final EditorEditExtensionInterpolationRequest ellipticalMax = new EditorEditExtensionInterpolationRequest(
                "ParamAngleY", EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL, 64, 1.0f);
        assertEquals(
                EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL,
                ellipticalMax.interpolationType());
        assertEquals(64, ellipticalMax.divisionCount());
        assertEquals(1.0f, ellipticalMax.radius());

        final EditorEditExtensionInterpolationRequest snsCurve = new EditorEditExtensionInterpolationRequest(
                "ParamAngleZ", EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE, 8, 2.5f);
        assertEquals(EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE, snsCurve.interpolationType());
        assertEquals(8, snsCurve.divisionCount());
        assertEquals(2.5f, snsCurve.radius());
    }

    @Test
    void rejectsInvalidParameterIdAndNullType() {
        assertThrows(
                NullPointerException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        null, EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR, 0, 1.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        "   ", EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR, 0, 1.0f));
        assertThrows(
                NullPointerException.class,
                () -> new EditorEditExtensionInterpolationRequest("ParamAngleX", null, 0, 1.0f));
    }

    @Test
    void rejectsOutOfRangeDivisionCount() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX", EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR, -1, 1.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX", EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE, 65, 1.0f));
    }

    @Test
    void rejectsNonPositiveOrNonFiniteRadius() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX", EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR, 0, 0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX", EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL, 8, -0.5f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX",
                        EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE,
                        8,
                        Float.NaN));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX",
                        EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE,
                        8,
                        Float.POSITIVE_INFINITY));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditExtensionInterpolationRequest(
                        "ParamAngleX",
                        EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE,
                        8,
                        Float.NEGATIVE_INFINITY));
    }
}
