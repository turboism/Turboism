package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Verifies fail-closed {@code [1, 200]} {@code divNum} bounds enforcement on {@link SessionArtPaths}. */
final class SessionArtPathDivNumBoundsTest {

    @Test
    void setDivNumRejectsOutOfRangeValuesBeforeDelegateAndAcceptsBoundaryValues() {
        final DynamicCubismModelAccess host = new DynamicCubismModelAccess();
        host.connect(() -> {
            throw new AssertionError("A retained view must not look up an active model");
        });
        final AtomicInteger currentDivNum = new AtomicInteger(20);
        final List<Integer> delegateCalls = new ArrayList<>();
        final ArtPath delegateArtPath = (ArtPath) Proxy.newProxyInstance(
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
        final ArtPaths delegateArtPaths = (ArtPaths) Proxy.newProxyInstance(
                ArtPaths.class.getClassLoader(),
                new Class<?>[] {ArtPaths.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "find" -> delegateArtPath;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final SessionArtPaths sessionArtPaths = new SessionArtPaths(host, host.generation(), delegateArtPaths);
        final ArtPath sessionArtPath = sessionArtPaths.find(new ArtPathId("ArtPath1"));

        for (final int invalid : new int[] {0, -1, -50, 201, 999}) {
            final IllegalArgumentException error =
                    assertThrows(IllegalArgumentException.class, () -> sessionArtPath.setDivNum(invalid));
            assertEquals("divNum must be in [1, 200], got: " + invalid, error.getMessage());
        }
        assertEquals(List.of(), delegateCalls);

        sessionArtPath.setDivNum(1);
        sessionArtPath.setDivNum(200);
        assertEquals(List.of(1, 200), delegateCalls);
        assertEquals(200, sessionArtPath.divNum());
    }
}
