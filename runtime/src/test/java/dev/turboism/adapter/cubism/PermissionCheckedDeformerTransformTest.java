package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.permission.PermissionCheckedTestWrappers;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.jupiter.api.Test;

final class PermissionCheckedDeformerTransformTest {

    @Test
    void permissionCheckedDeformerForwardsTransformsAndEnforcesReadPermission() {
        final Deformer delegate = (Deformer) Proxy.newProxyInstance(
                Deformer.class.getClassLoader(), new Class<?>[] {Deformer.class}, (p, m, a) -> switch (m.getName()) {
                    case "transformLocalToCanvas" -> {
                        final Point2 in = (Point2) a[0];
                        yield new Point2(in.x() + 10f, in.y() * 2f);
                    }
                    case "transformCanvasToLocal" -> {
                        final Point2 in = (Point2) a[0];
                        yield new Point2(in.x() - 10f, in.y() / 2f);
                    }
                    default -> throw new UnsupportedOperationException(m.getName());
                });

        final CubismFacadeImpl readAllowedFacade = CubismFacadeImpl.builder(
                        emptySource(),
                        new CubismPermissionGate(
                                "plugin.demo", List.of(readPermission(true)), ignored -> {}, FIXED_CLOCK))
                .activeScope(() -> true)
                .build();
        final Deformer allowed = PermissionCheckedTestWrappers.wrapDeformer(
                readAllowedFacade.permissionSupport(), new Object(), delegate);

        final Point2 canvas = allowed.transformLocalToCanvas(new Point2(5f, 3f));
        assertEquals(new Point2(15f, 6f), canvas);
        final Point2 local = allowed.transformCanvasToLocal(canvas);
        assertEquals(new Point2(5f, 3f), local);

        final CubismFacadeImpl readDeniedFacade = CubismFacadeImpl.builder(
                        emptySource(), new CubismPermissionGate("plugin.demo", List.of(), ignored -> {}, FIXED_CLOCK))
                .activeScope(() -> true)
                .build();
        final Deformer denied = PermissionCheckedTestWrappers.wrapDeformer(
                readDeniedFacade.permissionSupport(), new Object(), delegate);
        assertThrows(CubismPermissionException.class, () -> denied.transformLocalToCanvas(new Point2(1f, 2f)));
        assertThrows(CubismPermissionException.class, () -> denied.transformCanvasToLocal(new Point2(1f, 2f)));
    }

    @Test
    void defaultDeformerTransformMethodsFailClosedWithUnsupportedOperation() {
        final Deformer bare = (Deformer) Proxy.newProxyInstance(
                Deformer.class.getClassLoader(), new Class<?>[] {Deformer.class}, (p, m, a) -> {
                    if (m.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(p, m, a);
                    }
                    throw new UnsupportedOperationException(m.getName());
                });

        assertThrows(UnsupportedOperationException.class, () -> bare.transformLocalToCanvas(new Point2(0f, 0f)));
        assertThrows(UnsupportedOperationException.class, () -> bare.transformCanvasToLocal(new Point2(0f, 0f)));
    }
}
