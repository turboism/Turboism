package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.permission.PermissionCheckedTestWrappers;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.model.ArtPath;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Verifies fail-closed {@code [1, 200]} {@code divNum} bounds enforcement on permission-checked {@link ArtPath}. */
final class PermissionCheckedArtPathDivNumBoundsTest {

    @Test
    void setDivNumRejectsOutOfRangeValuesBeforeDelegateAndAcceptsBoundaryValues() {
        final CubismPermissionGate gate = new CubismPermissionGate(
                "test.artpath.bounds",
                List.of(readPermission(true), writePermission(true)),
                ignored -> {},
                FIXED_CLOCK);
        final CubismFacadeImpl facade =
                CubismFacadeImpl.builder(emptySource(), gate).build();

        final AtomicInteger currentDivNum = new AtomicInteger(20);
        final List<Integer> delegateCalls = new ArrayList<>();
        final ArtPath delegate = (ArtPath) Proxy.newProxyInstance(
                ArtPath.class.getClassLoader(),
                new Class<?>[] {ArtPath.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ArtPathId("ArtPath1");
                    case "divNum" -> currentDivNum.get();
                    case "setDivNum" -> {
                        final int value = (Integer) args[0];
                        delegateCalls.add(value);
                        currentDivNum.set(value);
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final ArtPath checked =
                PermissionCheckedTestWrappers.wrapArtPath(facade.permissionSupport(), new Object(), delegate);

        for (final int invalid : new int[] {0, -1, -50, 201, 999}) {
            final IllegalArgumentException error =
                    assertThrows(IllegalArgumentException.class, () -> checked.setDivNum(invalid));
            assertEquals("divNum must be in [1, 200], got: " + invalid, error.getMessage());
        }
        assertEquals(List.of(), delegateCalls);

        checked.setDivNum(1);
        checked.setDivNum(200);
        assertEquals(List.of(1, 200), delegateCalls);
        assertEquals(200, checked.divNum());
    }
}
