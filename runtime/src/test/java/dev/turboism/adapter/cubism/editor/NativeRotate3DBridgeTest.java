package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.bridge.*;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Rotate3D;
import dev.turboism.sdk.cubism.model.Rotate3DConfig;
import dev.turboism.sdk.cubism.model.Rotate3DKeyformScope;
import dev.turboism.sdk.cubism.model.Rotate3DMethod;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class NativeRotate3DBridgeTest {

    @Test
    void configSpecAndBindingSpecValidateInvariants() {
        final Rotate3DConfig.Spec validConfig = new Rotate3DConfig.Spec(
                0.5F,
                0.0F,
                0.0F,
                0.0F,
                0.0F,
                0.1F,
                30.0F,
                30.0F,
                Rotate3DMethod.YX_ORDER,
                true,
                true,
                false,
                Rotate3DKeyformScope.ALL_KEYFORMS);
        assertTrue(validConfig.depthEstimationEnabled());
        assertTrue(validConfig.symmetryX());
        assertFalse(validConfig.symmetryY());
        assertEquals(Rotate3DMethod.YX_ORDER, validConfig.rotationMethod());
        assertEquals(Rotate3DKeyformScope.ALL_KEYFORMS, validConfig.keyformScope());

        // Non-finite float rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new Rotate3DConfig.Spec(
                        Float.NaN,
                        0.0F,
                        0.0F,
                        0.0F,
                        0.0F,
                        0.0F,
                        30.0F,
                        30.0F,
                        Rotate3DMethod.YX_ORDER,
                        false,
                        false,
                        false,
                        Rotate3DKeyformScope.ALL_KEYFORMS));

        // BindingSpec requires at least one parameter and distinct X/Y
        assertThrows(
                IllegalArgumentException.class,
                () -> new Rotate3D.BindingSpec("WarpHead", null, null, validConfig, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Rotate3D.BindingSpec(
                        "WarpHead",
                        new ParameterId("ParamAngleX"),
                        new ParameterId("ParamAngleX"),
                        validConfig,
                        false));
    }

    @Test
    void failsClosedWhenRotate3DCapabilityIsNotAuthorized() {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                "fixture",
                Set.of("cubism.editor-model.objects.read"),
                Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                List.of(EditorTestFixtures.method(
                        "cubism.editor-model.objects.read.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                NativeRotate3DBridgeTest.class.getClassLoader());
        final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null);
        assertThrows(UnsupportedOperationException.class, () -> access.rotate3d("model-1", new Object(), new Object()));
    }
}
