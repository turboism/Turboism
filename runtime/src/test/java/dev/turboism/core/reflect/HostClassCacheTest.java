package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

final class HostClassCacheTest {

    @Test
    void forLoaderCachesPerLoaderAndSupportsBootstrapNullLoader() throws Exception {
        final ClassLoader loader = HostClassCacheTest.class.getClassLoader();
        final HostClassCache first = HostClassCache.forLoader(loader);
        final HostClassCache second = HostClassCache.forLoader(loader);
        assertSame(first, second);
        assertSame(loader, first.classLoader());

        assertSame(String.class, HostClassCache.load(null, "java.lang.String", false));
        assertSame(String.class, HostClassCache.load(null, "java.lang.String", true));
        assertEquals(Optional.of(String.class), HostClassCache.optionalLoad(null, "java.lang.String"));
        assertTrue(HostClassCache.optionalLoad(null, "dev.turboism.nonexistent.MissingBootstrapClass")
                .isEmpty());
    }

    @Test
    void staticLoadAndOptionalLoadNegativeCacheMissingClasses() throws Exception {
        final ClassLoader loader = HostClassCacheTest.class.getClassLoader();
        assertSame(HostClassCacheTest.class, HostClassCache.load(loader, HostClassCacheTest.class.getName()));
        assertSame(HostClassCacheTest.class, HostClassCache.load(loader, HostClassCacheTest.class.getName(), true));

        final String missing = "dev.turboism.core.reflect.DefinitelyMissingType";
        assertTrue(HostClassCache.optionalLoad(loader, missing).isEmpty());
        assertTrue(HostClassCache.optionalLoad(loader, missing, true).isEmpty());
        assertThrows(ClassNotFoundException.class, () -> HostClassCache.load(loader, missing));
    }
}
