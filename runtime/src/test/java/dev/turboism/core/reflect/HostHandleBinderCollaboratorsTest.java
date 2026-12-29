package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

/** Unit tests for package-private collaborators extracted from {@link HostHandleBinder}. */
final class HostHandleBinderCollaboratorsTest {

    static final class SampleTarget {
        static final String CONSTANT = "hello";
        private final String label;

        SampleTarget(final String label) {
            this.label = label;
        }

        String join(final String prefix, final String... parts) {
            return prefix + ":" + String.join(",", parts);
        }

        float scale(final float value) {
            return value * 2.0f;
        }

        String label() {
            return label;
        }
    }

    @Test
    void executableInvokerAdaptsVarargsAndInvokesCachedMembers() throws Exception {
        final Constructor<SampleTarget> ctor = SampleTarget.class.getDeclaredConstructor(String.class);
        final SampleTarget target = HostExecutableInvoker.newInstance(ctor, "alpha");
        assertEquals("alpha", target.label());

        final Method join = SampleTarget.class.getDeclaredMethod("join", String.class, String[].class);
        assertEquals("p:a,b", HostExecutableInvoker.invokeMethod(join, target, "p", "a", "b"));
        assertEquals("p:", HostExecutableInvoker.invokeMethod(join, target, "p"));

        final Object[] adapted = HostExecutableInvoker.adaptVarargsIfNeeded(join, new Object[] {"p", "x", "y"});
        assertEquals(2, adapted.length);
        assertEquals("p", adapted[0]);
        assertArrayEquals(new String[] {"x", "y"}, (String[]) adapted[1]);
    }

    @Test
    void typeCacheChecksAssignabilityAndCachesMembers() {
        assertTrue(HostHandleTypeCache.isAssignable(int.class, Integer.class));
        assertTrue(HostHandleTypeCache.isAssignable(float.class, Float.class));
        assertTrue(HostHandleTypeCache.isAssignable(boolean.class, Boolean.class));
        assertFalse(HostHandleTypeCache.isAssignable(int.class, String.class));

        final HostHandleTypeCache cache = HostHandleTypeCache.forType(SampleTarget.class);
        assertTrue(cache.declaredFieldGetter("label").isPresent());
        assertTrue(cache.declaredFieldGetter("missingField").isEmpty());
        assertThrows(NullPointerException.class, () -> HostHandleTypeCache.forType(null));
    }

    @Test
    void handleInvokerReadsFieldsAndInvokesTypedHandles() throws Throwable {
        final SampleTarget target = new SampleTarget("beta");
        assertEquals("beta", HostHandleInvoker.readField(target, "label"));
        assertEquals("beta", HostHandleInvoker.tryInvokeZeroArg(target, "label"));
        assertEquals("hello", HostHandleInvoker.readStaticField(SampleTarget.class, "CONSTANT"));
        assertEquals(
                "hello",
                HostHandleInvoker.optionalReadStaticField(SampleTarget.class, "CONSTANT")
                        .orElseThrow());

        final MethodHandle scale = HostHandleBinder.declaredMethod(SampleTarget.class, "scale", float.class);
        assertEquals(6.0f, (float) HostHandleInvoker.invokeObjFloat(scale, target, 3.0f));
    }
}
