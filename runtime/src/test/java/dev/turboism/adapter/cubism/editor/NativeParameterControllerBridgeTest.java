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

    @Test
    void calculationOrderAndPreviewBakeRecordsValidateInvariants() {
        final ParameterControllers.CalculationOrderEntry entry =
                new ParameterControllers.CalculationOrderEntry("track-1", "head-1", List.of("head-1"), true);
        assertEquals("track-1", entry.trackGuid());
        assertEquals("head-1", entry.headControllerGuid());
        assertEquals(List.of("head-1"), entry.controllerGuids());
        assertEquals(true, entry.enabled());
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllers.CalculationOrderEntry("  ", "head-1", List.of(), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllers.CalculationOrderEntry("track-1", "  ", List.of(), true));

        final ParameterControllers.CalculationOrderUpdate update =
                new ParameterControllers.CalculationOrderUpdate("head-1", false);
        assertEquals("head-1", update.headControllerGuid());
        assertEquals(false, update.enabled());
        assertThrows(IllegalArgumentException.class, () -> new ParameterControllers.CalculationOrderUpdate("  ", true));

        final ParameterControllers.PreviewBakeResult bakeResult =
                new ParameterControllers.PreviewBakeResult(2, List.of("head-1", "head-2"), true);
        assertEquals(2, bakeResult.bakedGroupCount());
        assertEquals(List.of("head-1", "head-2"), bakeResult.bakedHeadControllerGuids());
        assertEquals(true, bakeResult.succeeded());
        assertThrows(
                IllegalArgumentException.class, () -> new ParameterControllers.PreviewBakeResult(-1, List.of(), false));
    }

    @Test
    void cubism52ParameterControllerMethodsFailClosedOn51OrUnauthorizedResolver() {
        final VerifiedMemberResolver resolver51 = TestVerifiedResolvers.create(
                "5.1.03",
                "fixture",
                Set.of("cubism.editor-model.objects.read"),
                Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                List.of(EditorTestFixtures.method(
                        "cubism.editor-model.objects.read.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                NativeParameterControllerBridgeTest.class.getClassLoader());
        final Object doc = new Object();
        final Object src = new Object();
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.convertToLineController(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, "p1", "p2"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.splitLineController(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, "l1"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.reverseLineControllerDirection(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, "l1"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.calculationOrder(resolver51, doc));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.setCalculationOrder(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, List.of()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.previewBake(resolver51, (id, m) -> {}, null, "m1", doc));
    }
}
