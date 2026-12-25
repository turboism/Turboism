package dev.turboism.sdk.cubism.owmodelsettings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsCapabilities;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PartSettingUpdate;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEntrySnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsUpdateRequest;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class OwModelSettingsServiceTest {

    @Test
    void unavailableSentinelFailsClosedAndCubismFacadeDefaultsToUnavailable() {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final OwModelSettingsService service = facade.owModelSettings();

        final IllegalStateException capEx = assertThrows(IllegalStateException.class, service::capabilities);
        assertTrue(capEx.getMessage().contains("capabilities"));
        assertThrows(IllegalStateException.class, service::readPhysics);
        assertThrows(IllegalStateException.class, () -> service.applyPhysicsToModel(0.016f));
        assertThrows(IllegalStateException.class, service::readModelSettings);
        assertThrows(
                IllegalStateException.class,
                () -> service.updateModelSettings(new ModelSettingsUpdateRequest(true, false, List.of())));
        assertThrows(IllegalStateException.class, service::readTextureSettings);
        assertThrows(
                IllegalStateException.class,
                () -> service.updateTextureSettings(new TextureSettingsUpdateRequest(true, null, null)));
    }

    @Test
    void recordsValidateAndDefensivelyCopy() {
        final ModelSettingsCapabilities caps = new ModelSettingsCapabilities(
                true, true, true, false, "OWTextureSettingWidget unavailable on 5.0.00..5.0.02");
        assertTrue(caps.modelSettingsSupported());
        assertFalse(caps.textureSettingsSupported());

        final List<String> settingIds = new ArrayList<>(List.of("PhysicsSetting1"));
        final PhysicsSettingsSnapshot physics =
                new PhysicsSettingsSnapshot(true, "model.physics3.json", 60, 1, settingIds);
        settingIds.clear();
        assertEquals(List.of("PhysicsSetting1"), physics.settingIds());

        final List<TextureEntrySnapshot> textures = new ArrayList<>(List.of(new TextureEntrySnapshot(0, "tex_00.png")));
        final TextureSettingsSnapshot texSnap = new TextureSettingsSnapshot(true, null, textures);
        textures.clear();
        assertEquals(1, texSnap.textures().size());

        assertThrows(IllegalArgumentException.class, () -> new PartSettingUpdate("Part01", -0.1f));
        assertThrows(IllegalArgumentException.class, () -> new PartSettingUpdate("Part01", 1.1f));
        assertThrows(IllegalArgumentException.class, () -> new TextureSettingsUpdateRequest(null, -1, null));
    }
}
