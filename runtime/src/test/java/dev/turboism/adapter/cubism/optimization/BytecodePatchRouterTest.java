package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter.PatchStep;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Dispatch contract of the declarative bytecode router.
 *
 * <p>These cases pin the three facts a transformer depends on: route precedence, per-route step
 * chaining, and the release-or-own rule of a candidate route.</p>
 */
class BytecodePatchRouterTest {

    private static final byte[] ORIGINAL = "original".getBytes(StandardCharsets.UTF_8);

    @Test
    void exactRouteChainsItsStepsBeforeAnyPrefixRoute() {
        final BytecodePatchRouter router = BytecodePatchRouter.builder()
                .prefix("com/live2d/shader/", appending("prefix"))
                .exact("com/live2d/util/a", appending("first"), appending("second"))
                .build();

        assertArrayEquals(
                "originalfirstsecond".getBytes(StandardCharsets.UTF_8),
                router.route("com/live2d/util/a", null, ORIGINAL));
        assertArrayEquals(
                "originalprefix".getBytes(StandardCharsets.UTF_8), router.route("com/live2d/shader/b", null, ORIGINAL));
    }

    @Test
    void aCandidateRouteReleasesTheClassAndAClaimingRouteOwnsIt() {
        final List<String> visited = new ArrayList<>();
        final BytecodePatchRouter router = BytecodePatchRouter.builder()
                .candidate(name -> name.startsWith("com/"), (name, loader, bytes) -> {
                    visited.add("candidate");
                    return null;
                })
                .claim(name -> name.startsWith("com/"), (name, loader, bytes) -> {
                    visited.add("claim");
                    return null;
                })
                .otherwise((name, loader, bytes) -> {
                    visited.add("tail");
                    return null;
                })
                .build();

        assertNull(router.route("com/live2d/Target", null, ORIGINAL));
        assertEquals(List.of("candidate", "claim"), visited);

        visited.clear();
        assertNull(router.route("other/Target", null, ORIGINAL));
        assertEquals(List.of("tail"), visited);
    }

    @Test
    void aFailingStepLeavesTheClassUntouched() {
        final BytecodePatchRouter router = BytecodePatchRouter.builder()
                .exact("com/live2d/Target", (name, loader, bytes) -> {
                    throw new IllegalStateException("declined by shape");
                })
                .build();

        assertNull(router.route("com/live2d/Target", null, ORIGINAL));
    }

    @Test
    void anExactRouteUnderAPrefixRouteIsRejected() {
        assertThrows(
                IllegalStateException.class,
                () -> BytecodePatchRouter.builder()
                        .prefix("com/live2d/util/", appending("prefix"))
                        .exact("com/live2d/util/a", appending("exact"))
                        .build());
    }

    @Test
    void aRouteDeclaredAfterTheTailIsRejected() {
        assertThrows(
                IllegalStateException.class,
                () -> BytecodePatchRouter.builder()
                        .otherwise(appending("tail"))
                        .exact("com/live2d/Target", appending("late")));
    }

    /**
     * Builds a step that appends one marker to the current bytes.
     *
     * @param marker text the step appends
     * @return the appending step
     */
    private static PatchStep appending(final String marker) {
        return (internalName, loader, classfileBuffer) -> {
            final byte[] suffix = marker.getBytes(StandardCharsets.UTF_8);
            final byte[] combined = new byte[classfileBuffer.length + suffix.length];
            System.arraycopy(classfileBuffer, 0, combined, 0, classfileBuffer.length);
            System.arraycopy(suffix, 0, combined, classfileBuffer.length, suffix.length);
            return combined;
        };
    }
}
