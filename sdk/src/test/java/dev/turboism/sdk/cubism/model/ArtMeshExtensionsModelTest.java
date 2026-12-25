package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class ArtMeshExtensionsModelTest {

    @Test
    void artMeshSmoothingSettingsValidatesDivisionsAndProvidesDisabledDefault() {
        final ArtMeshSmoothingSettings disabled = ArtMeshSmoothingSettings.disabled();
        assertFalse(disabled.enabled());
        assertEquals(ArtMeshSmoothingSettings.DEFAULT_DIVISIONS, disabled.divisions());
        assertFalse(disabled.useEdgeRefine());

        final ArtMeshSmoothingSettings custom = new ArtMeshSmoothingSettings(true, 4, true);
        assertTrue(custom.enabled());
        assertEquals(4, custom.divisions());
        assertTrue(custom.useEdgeRefine());

        final ArtMeshSmoothingSettings max =
                new ArtMeshSmoothingSettings(true, ArtMeshSmoothingSettings.MAX_DIVISIONS, false);
        assertEquals(ArtMeshSmoothingSettings.MAX_DIVISIONS, max.divisions());

        assertThrows(IllegalArgumentException.class, () -> new ArtMeshSmoothingSettings(true, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new ArtMeshSmoothingSettings(true, -2, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtMeshSmoothingSettings(true, ArtMeshSmoothingSettings.MAX_DIVISIONS + 1, true));
    }

    @Test
    void autoMeshPresetValidatesNameAndOptions() {
        final NativeAutoMeshOptions options = NativeAutoMeshOptions.standard();
        final AutoMeshPreset builtIn = new AutoMeshPreset("Large", options, true);
        assertEquals("Large", builtIn.name());
        assertTrue(builtIn.builtIn());
        assertEquals(options, builtIn.options());

        final AutoMeshPreset user = new AutoMeshPreset("Custom Hair", options, false);
        assertFalse(user.builtIn());

        assertThrows(NullPointerException.class, () -> new AutoMeshPreset(null, options, true));
        assertThrows(IllegalArgumentException.class, () -> new AutoMeshPreset("   ", options, true));
        assertThrows(NullPointerException.class, () -> new AutoMeshPreset("Valid", null, false));
    }

    @Test
    void autoMeshPresetCatalogFindAndApplyToDelegateToDrawable() {
        final NativeAutoMeshOptions largeOpts = new NativeAutoMeshOptions(80, 80, 14, 14, 5, 1.0f, 15, 0);
        final NativeAutoMeshOptions userOpts = new NativeAutoMeshOptions(25, 20, 8, 6, 3, 1.25f, 12, 16);
        final AutoMeshPreset builtIn = new AutoMeshPreset("Large", largeOpts, true);
        final AutoMeshPreset user = new AutoMeshPreset("CustomFine", userOpts, false);

        final AutoMeshPresetCatalog catalog = new AutoMeshPresetCatalog() {
            @Override
            public List<AutoMeshPreset> presets() {
                return List.of(builtIn, user);
            }

            @Override
            public List<AutoMeshPreset> defaultPresets() {
                return List.of(builtIn);
            }

            @Override
            public List<AutoMeshPreset> userPresets() {
                return List.of(user);
            }
        };

        assertEquals(builtIn, catalog.find("Large").orElseThrow());
        assertEquals(user, catalog.find("customfine").orElseThrow());
        assertTrue(catalog.find("DoesNotExist").isEmpty());

        final AtomicReference<NativeAutoMeshOptions> written = new AtomicReference<>();
        final Drawable drawable = (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                    if ("setStoredAutoMeshOptions".equals(method.getName())) {
                        written.set((NativeAutoMeshOptions) args[0]);
                        return null;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        catalog.applyTo(drawable, "customfine");
        assertEquals(userOpts, written.get());

        assertThrows(NoSuchElementException.class, () -> catalog.applyTo(drawable, "MissingPreset"));
    }

    @Test
    void defaultMethodsOnDrawableAndCubismModelFailFastWhenUnimplemented() {
        final Drawable minimalDrawable = (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        assertThrows(UnsupportedOperationException.class, minimalDrawable::smoothing);
        assertThrows(
                UnsupportedOperationException.class,
                () -> minimalDrawable.setSmoothing(ArtMeshSmoothingSettings.disabled()));
        assertThrows(UnsupportedOperationException.class, minimalDrawable::meshLocked);
        assertThrows(UnsupportedOperationException.class, () -> minimalDrawable.setMeshLocked(true));
        assertThrows(UnsupportedOperationException.class, minimalDrawable::storedAutoMeshOptions);
        assertThrows(
                UnsupportedOperationException.class,
                () -> minimalDrawable.setStoredAutoMeshOptions(NativeAutoMeshOptions.standard()));
        assertThrows(UnsupportedOperationException.class, minimalDrawable::meshSnapshot);

        final CubismModel minimalModel = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        assertThrows(UnsupportedOperationException.class, minimalModel::autoMeshPresets);
    }
}
