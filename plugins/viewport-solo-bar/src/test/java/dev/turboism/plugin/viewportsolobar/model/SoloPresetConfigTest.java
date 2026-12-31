package dev.turboism.plugin.viewportsolobar.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class SoloPresetConfigTest {

    @Test
    void loadsBundledJsonPresetsAndBuildsVersionSafeRequests() {
        final SoloPresetConfig config = SoloPresetConfig.loadDefault();
        assertEquals(SoloPresetMode.DIM, config.defaultMode());

        final SoloPresetSpec dim = config.preset(SoloPresetMode.DIM);
        final SoloPresetSpec hide = config.preset(SoloPresetMode.HIDE);
        assertTrue(dim.maskColorRgba().alpha() > config.hideAlphaThreshold());
        assertEquals(0.0f, hide.maskColorRgba().alpha());

        // Cubism 5.0.00 - 5.2.03: never populate 5.3 display controls
        final ModelingSoloUpdateRequest legacyRequest =
                hide.toUpdateRequest(Optional.of(true), Optional.of(List.of("M_Eye")), false);
        assertFalse(legacyRequest.modifiesDisplayControls());
        assertTrue(legacyRequest.applyOpacity().isEmpty());
        assertTrue(legacyRequest.applyColor().isEmpty());
        assertEquals(Optional.of(hide.maskColorRgba()), legacyRequest.maskColorRgba());

        // Cubism 5.3.00 - 5.3.05: populate both display controls
        final ModelingSoloUpdateRequest modernRequest =
                dim.toUpdateRequest(Optional.of(true), Optional.of(List.of("M_Eye")), true);
        assertTrue(modernRequest.modifiesDisplayControls());
        assertEquals(Optional.of(dim.applyOpacity()), modernRequest.applyOpacity());
        assertEquals(Optional.of(dim.applyColor()), modernRequest.applyColor());
    }

    @Test
    void infersModeFromObservedMaskAlpha() {
        final SoloPresetConfig config = SoloPresetConfig.loadDefault();
        final ModelingSoloState dimState = new ModelingSoloState(
                true, List.of("M_Eye"), new Color(0.1f, 0.1f, 0.1f, 0.25f), false, Optional.empty(), Optional.empty());
        final ModelingSoloState hideState = new ModelingSoloState(
                true, List.of("M_Eye"), new Color(0.0f, 0.0f, 0.0f, 0.0f), false, Optional.empty(), Optional.empty());

        assertEquals(SoloPresetMode.DIM, config.inferMode(dimState));
        assertEquals(SoloPresetMode.HIDE, config.inferMode(hideState));
    }

    @Test
    void rejectsInvalidPresetJsonFormat() {
        final byte[] badJson = """
                {
                  "format": "wrong.format/v1",
                  "defaultMode": "dim",
                  "hideAlphaThreshold": 0.05,
                  "presets": {}
                }
                """.getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> SoloPresetConfig.parse(badJson));
    }
}
