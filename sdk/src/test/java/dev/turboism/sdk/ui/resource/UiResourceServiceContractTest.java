package dev.turboism.sdk.ui.resource;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.plugin.PluginContext;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class UiResourceServiceContractTest {
    @Test
    void referencesAreClosedImmutableKeysNotNativeHandles() {
        assertEquals(
                List.of(
                        "ART_MESH",
                        "WARP_DEFORMER",
                        "ROTATION_DEFORMER",
                        "PART",
                        "LOCK",
                        "LOCK_PLACEHOLDER",
                        "PARAMETER",
                        "PROJECT",
                        "INSPECTOR",
                        "SCENE",
                        "TIMELINE",
                        "LOG",
                        "TREE",
                        "PARAMETER_INSPECTOR",
                        "RESOURCE"),
                Arrays.stream(CubismIcon.values()).map(Enum::name).toList());
        assertTrue(UiIconRef.class.isRecord());
        assertEquals(1, UiIconRef.class.getRecordComponents().length);
        assertEquals(CubismIcon.class, UiIconRef.class.getRecordComponents()[0].getType());
        for (CubismIcon key : CubismIcon.values()) {
            assertEquals(new UiIconRef(key), UiResourceService.unavailable().cubismIcon(key));
        }
        assertThrows(NullPointerException.class, () -> new UiIconRef(null));
        assertThrows(
                NullPointerException.class,
                () -> UiResourceService.unavailable().cubismIcon(null));
    }

    @Test
    void referenceConstructionDoesNotClaimHostAvailability() {
        final UiResourceService service = UiResourceService.unavailable();
        assertSame(service, UiResourceService.unavailable());
        for (CubismIcon key : CubismIcon.values()) {
            assertEquals(UiIconAvailability.SERVICE_UNAVAILABLE, service.availability(service.cubismIcon(key)));
        }
        assertThrows(NullPointerException.class, () -> service.availability(null));
    }

    @Test
    void oldPluginContextsDefaultToUnavailableWithoutRequiringAnOverride() throws Throwable {
        assertThrows(NoSuchMethodException.class, () -> PluginContext.class.getMethod("uiResources"));
        final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> InvocationHandler.invokeDefault(proxy, method, args));
        assertSame(
                UiResourceService.unavailable(),
                context.services().find(UiResourceService.class).orElse(UiResourceService.unavailable()));
    }
}
