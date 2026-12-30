package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.TestKotlinMutableProperty;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link HostKotlinInterop} property reflection helpers. */
final class HostKotlinInteropTest {

    @Test
    void propertyNameAndReadPropertyResolveKotlinPropertyThroughHostClassLoader() {
        final ClassLoader loader = HostKotlinInteropTest.class.getClassLoader();
        final TestKotlinMutableProperty<String, Integer> lengthProp =
                new TestKotlinMutableProperty<>("length", String::length);

        assertEquals(Optional.of("length"), HostKotlinInterop.propertyName(loader, lengthProp));
        final HostKotlinInterop.PropertyRead read = HostKotlinInterop.readProperty(loader, lengthProp, "hello");
        assertTrue(read.succeeded());
        assertEquals(5, read.value());
    }

    @Test
    void readPropertyPreservesLegitimateNullValue() {
        final ClassLoader loader = HostKotlinInteropTest.class.getClassLoader();
        final TestKotlinMutableProperty<Object, Object> nullableProp =
                new TestKotlinMutableProperty<>("memo", receiver -> null);

        final HostKotlinInterop.PropertyRead read = HostKotlinInterop.readProperty(loader, nullableProp, new Object());
        assertTrue(read.succeeded());
        assertNull(read.value());
    }

    @Test
    void failsClosedWhenClassLoaderMissingOrGetterThrowsOrNotKotlinProperty() {
        final ClassLoader loader = HostKotlinInteropTest.class.getClassLoader();
        final ClassLoader isolatedLoader = new ClassLoader(null) {};
        final TestKotlinMutableProperty<Object, Object> throwingProp =
                new TestKotlinMutableProperty<>("memo", receiver -> {
                    throw new IllegalStateException("boom");
                });

        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(null, throwingProp));
        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(loader, null));
        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(loader, "not-a-kcallable"));
        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(isolatedLoader, throwingProp));

        assertFalse(
                HostKotlinInterop.readProperty(null, throwingProp, new Object()).succeeded());
        assertFalse(HostKotlinInterop.readProperty(loader, null, new Object()).succeeded());
        assertFalse(HostKotlinInterop.readProperty(loader, "not-a-kproperty", new Object())
                .succeeded());
        assertFalse(HostKotlinInterop.readProperty(isolatedLoader, throwingProp, new Object())
                .succeeded());
        assertFalse(HostKotlinInterop.readProperty(loader, throwingProp, new Object())
                .succeeded());
    }
}
