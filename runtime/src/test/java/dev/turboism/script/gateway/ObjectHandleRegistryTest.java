package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.plugin.DisposableScope;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ObjectHandleRegistryTest {

    @Test
    void isolatesHandlesAcrossOwnersPiggybacksReleasesAndCleansUpOnScopeClose() throws Exception {
        final ObjectHandleRegistry registry = new ObjectHandleRegistry();
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();

        final ObjectHandleRegistry.OwnerBucket bucketA = registry.openBucket("owner-a", scopeA);
        registry.openBucket("owner-b", scopeB);

        final Object targetA1 = new Object();
        final Object targetA2 = new Object();
        final Object targetB1 = new Object();

        final long hA1 = registry.register("owner-a", targetA1, "dev.turboism.sdk.SampleA");
        final long hA2 = registry.register("owner-a", targetA2, "dev.turboism.sdk.SampleA");
        final long hB1 = registry.register("owner-b", targetB1, "dev.turboism.sdk.SampleB");

        assertEquals(3, registry.liveHandleCount());
        assertEquals(2, bucketA.size());
        assertSame(targetA1, registry.resolve("owner-a", hA1));
        assertSame(targetB1, registry.resolve("owner-b", hB1));

        // Cross-owner handle access or cross-owner release must be rejected / ignored
        assertThrows(IllegalArgumentException.class, () -> registry.resolve("owner-b", hA1));
        registry.releaseMany("owner-b", List.of(hA1));
        assertSame(targetA1, registry.resolve("owner-a", hA1));

        // Piggybacked weakref.finalize release from owner-a reclaims hA1 immediately
        registry.releaseMany("owner-a", List.of(hA1));
        assertEquals(1, bucketA.size());
        assertThrows(IllegalArgumentException.class, () -> registry.resolve("owner-a", hA1));

        // Closing DisposableScope A deterministically releases all remaining owner-a handles
        scopeA.close();
        assertEquals(1, registry.liveHandleCount());
        assertThrows(IllegalArgumentException.class, () -> registry.resolve("owner-a", hA2));
        assertSame(targetB1, registry.resolve("owner-b", hB1));

        scopeB.close();
        assertEquals(0, registry.liveHandleCount());
    }
}
