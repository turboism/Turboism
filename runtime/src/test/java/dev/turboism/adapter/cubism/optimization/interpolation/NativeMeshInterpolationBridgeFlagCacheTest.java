package dev.turboism.adapter.cubism.optimization.interpolation;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class NativeMeshInterpolationBridgeFlagCacheTest {

    private static final String PROP_COEFFICIENTS = "turboism.meshInterpolation.coefficients";
    private static final String PROP_LOCAL_REFRESH = "turboism.meshInterpolation.localRefresh";
    private static final String PROP_CURVE_CACHE = "turboism.meshInterpolation.curveCache";
    private static final String PROP_DIRECT_UPDATES = "turboism.meshInterpolation.directUpdates";

    @Test
    void featureFlagsAreCachedAndRefreshedOnLifecycleEnableOrExplicitRefresh() {
        final String prevCoeff = System.getProperty(PROP_COEFFICIENTS);
        final String prevLocal = System.getProperty(PROP_LOCAL_REFRESH);
        final String prevCurve = System.getProperty(PROP_CURVE_CACHE);
        final String prevDirect = System.getProperty(PROP_DIRECT_UPDATES);
        try {
            System.clearProperty(PROP_COEFFICIENTS);
            System.clearProperty(PROP_LOCAL_REFRESH);
            System.clearProperty(PROP_CURVE_CACHE);
            System.clearProperty(PROP_DIRECT_UPDATES);
            NativeMeshInterpolationBridge.coefficientDefault(false);
            NativeMeshInterpolationBridge.refreshFeatureFlags();
            assertFalse(NativeMeshInterpolationBridge.coefficientsEnabled());

            // Changing system property does not take effect until refreshFeatureFlags() or lifecycle enable.
            System.setProperty(PROP_COEFFICIENTS, "true");
            assertFalse(
                    NativeMeshInterpolationBridge.coefficientsEnabled(),
                    "cached flag must not re-read System.getProperty on every call");

            NativeMeshInterpolationBridge.refreshFeatureFlags();
            assertTrue(NativeMeshInterpolationBridge.coefficientsEnabled());

            // Lifecycle enable refreshes cached flags from system properties.
            System.setProperty(PROP_COEFFICIENTS, "false");
            assertTrue(NativeMeshInterpolationBridge.coefficientsEnabled());
            NativeMeshInterpolationBridge.enabled(true);
            assertFalse(NativeMeshInterpolationBridge.coefficientsEnabled());

            // coefficientDefault also refreshes cached flags.
            System.clearProperty(PROP_COEFFICIENTS);
            NativeMeshInterpolationBridge.coefficientDefault(true);
            assertTrue(NativeMeshInterpolationBridge.coefficientsEnabled());
        } finally {
            restore(PROP_COEFFICIENTS, prevCoeff);
            restore(PROP_LOCAL_REFRESH, prevLocal);
            restore(PROP_CURVE_CACHE, prevCurve);
            restore(PROP_DIRECT_UPDATES, prevDirect);
            NativeMeshInterpolationBridge.coefficientDefault(false);
            NativeMeshInterpolationBridge.enabled(false);
            NativeMeshInterpolationBridge.refreshFeatureFlags();
        }
    }

    private static void restore(final String key, final String previous) {
        if (previous == null) System.clearProperty(key);
        else System.setProperty(key, previous);
    }
}
