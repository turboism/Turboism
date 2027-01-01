package dev.turboism.plugin.shapepasteworkbench.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.MirrorAxis;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ShapePastePresetStore} built-ins, custom preset persistence, rename/delete
 * guards, and automatic {@code 5.0.00}–{@code 5.1.03} request downgrading.
 */
final class ShapePastePresetStoreTest {

    @Test
    void customPresetCrudRoundTripsViaPluginStorage() {
        final PluginStorage storage = new InMemoryPluginStorage();
        final ShapePastePresetStore store = new ShapePastePresetStore();
        store.load(storage);

        assertEquals(5, store.allPresets().size(), "5 built-in presets should be present");
        assertEquals(
                ShapePastePreset.BUILTIN_FULL_OVERWRITE, store.lastUsedPreset().id());

        final ShapePasteAttributeFilter customFilter =
                new ShapePasteAttributeFilter(true, true, false, true, false, true, false, false, false, false, true);
        final ShapeMirrorPasteConfig customMirror =
                new ShapeMirrorPasteConfig(true, MirrorAxis.VERTICAL, 12.5f, false, true);

        final ShapePastePreset created =
                store.createCustomPreset("Face Eye Mirror", 0.65f, false, customFilter, customMirror, storage);
        assertFalse(created.builtIn());
        assertEquals(6, store.allPresets().size());
        assertEquals(created.id(), store.lastUsedPreset().id());

        // Built-ins cannot be renamed or deleted.
        assertTrue(store.renameCustomPreset(ShapePastePreset.BUILTIN_FULL_OVERWRITE, "Hacked", storage)
                .isEmpty());
        assertFalse(store.deleteCustomPreset(ShapePastePreset.BUILTIN_FULL_OVERWRITE, storage));

        // Rename custom preset.
        final Optional<ShapePastePreset> renamed =
                store.renameCustomPreset(created.id(), "Face Eye Mirror v2", storage);
        assertTrue(renamed.isPresent());
        assertEquals("Face Eye Mirror v2", renamed.get().name());

        // Reload in a fresh store instance from storage.
        final ShapePastePresetStore reloaded = new ShapePastePresetStore();
        reloaded.load(storage);
        assertEquals(6, reloaded.allPresets().size());
        assertEquals(created.id(), reloaded.lastUsedPreset().id());
        final ShapePastePreset loadedPreset = reloaded.findById(created.id()).orElseThrow();
        assertEquals("Face Eye Mirror v2", loadedPreset.name());
        assertEquals(0.65f, loadedPreset.blendWeight(), 0.001f);
        assertFalse(loadedPreset.overwriteKeyform());
        assertEquals(customFilter, loadedPreset.attributeFilter());
        assertEquals(customMirror, loadedPreset.mirrorConfig());

        // Delete custom preset resets lastUsed to default built-in.
        assertTrue(reloaded.deleteCustomPreset(created.id(), storage));
        assertEquals(5, reloaded.allPresets().size());
        assertEquals(
                ShapePastePreset.BUILTIN_FULL_OVERWRITE,
                reloaded.lastUsedPreset().id());
    }

    @Test
    void serializeSkipsBuiltInPresetsWithoutLeadingComma() {
        final ShapePastePreset custom = new ShapePastePreset(
                "custom.1234",
                "My Preset",
                false,
                0.75f,
                true,
                new ShapePasteAttributeFilter(
                        true, false, false, false, false, false, false, false, false, false, false),
                new ShapeMirrorPasteConfig(true, MirrorAxis.HORIZONTAL, 0.0f, true, true));
        final String json = ShapePastePresetStore.serialize(
                List.of(ShapePastePreset.builtInPresets().get(0), custom), custom.id());
        final ShapePastePresetStore.StoredCatalog parsed = ShapePastePresetStore.parse(json);
        assertEquals(1, parsed.customPresets().size());
        assertEquals("custom.1234", parsed.customPresets().get(0).id());
        assertEquals(custom.id(), parsed.lastUsedPresetId());
    }

    @Test
    void toPasteRequestDowngradesFilterAndMirrorOnPre52Versions() {
        final ShapePastePreset mirrorPreset = ShapePastePreset.POSITIONS_MIRROR_HORIZONTAL;

        final ShapeBlendPasteRequest fullReq =
                mirrorPreset.toRequest("sess-1", List.of("ArtMesh1"), ShapePasteCapabilities.forVersion("5.3.05"));
        assertTrue(fullReq.attributeFilter().positions());
        assertFalse(fullReq.attributeFilter().opacity());
        assertTrue(fullReq.mirrorConfig().enabled());
        assertEquals(MirrorAxis.HORIZONTAL, fullReq.mirrorConfig().axis());

        final ShapeBlendPasteRequest degradedReq =
                mirrorPreset.toRequest("sess-1", List.of("ArtMesh1"), ShapePasteCapabilities.forVersion("5.1.03"));
        assertEquals(ShapePasteAttributeFilter.all(), degradedReq.attributeFilter());
        assertFalse(degradedReq.mirrorConfig().enabled());
        assertEquals(MirrorAxis.NONE, degradedReq.mirrorConfig().axis());
    }
}
