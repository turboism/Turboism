package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class NativeParameterControllerBridgeTest {

    @Test
    void trackingWeightAndControllerSpecValidateInvariants() {
        final ParameterControllerTargetTracking valid = new ParameterControllerTargetTracking("target-guid-1", 50.0F);
        assertEquals("target-guid-1", valid.targetControllerGuid());
        assertEquals(50.0F, valid.weight());

        assertThrows(
                IllegalArgumentException.class, () -> new ParameterControllerTargetTracking("target-guid-1", -0.1F));
        assertThrows(
                IllegalArgumentException.class, () -> new ParameterControllerTargetTracking("target-guid-1", 100.1F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllerTargetTracking("target-guid-1", Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> new ParameterControllerTargetTracking("  ", 50.0F));

        final ParameterControllers.ControllerSpec spec = new ParameterControllers.ControllerSpec(
                null,
                "HeadAim",
                ParameterControllerKind.DIRECTION,
                true,
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY")),
                valid);
        assertEquals("HeadAim", spec.name());
        assertEquals(ParameterControllerKind.DIRECTION, spec.kind());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllers.ControllerSpec(
                        "   ", "HeadAim", ParameterControllerKind.SINGLE_POINT, false, List.of(), null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllers.ControllerSpec(
                        null, "   ", ParameterControllerKind.SINGLE_POINT, false, List.of(), null));
    }

    @Test
    void failsClosedWhenParameterControllerCapabilityIsNotAuthorized() {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                "fixture",
                Set.of("cubism.editor-model.objects.read"),
                Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                List.of(EditorTestFixtures.method(
                        "cubism.editor-model.objects.read.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                NativeParameterControllerBridgeTest.class.getClassLoader());
        final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null);
        assertThrows(
                UnsupportedOperationException.class,
                () -> access.parameterControllers("model-1", new Object(), new Object()));
    }
}
