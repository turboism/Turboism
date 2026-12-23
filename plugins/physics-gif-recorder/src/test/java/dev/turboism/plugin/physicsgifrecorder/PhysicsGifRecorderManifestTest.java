package dev.turboism.plugin.physicsgifrecorder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.json.Json;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class PhysicsGifRecorderManifestTest {

    @Test
    void previewCaptureCapabilityDeclaresItsRequiredPermissionsWithoutModelWrite() throws Exception {
        final Map<String, ?> manifest = readManifest();
        final List<?> capabilities = (List<?>) manifest.get("capabilities");
        assertNotNull(capabilities, "the manifest must declare capabilities");
        assertTrue(capabilities.contains("cubism.preview.capture"), "the plugin drives the preview capture capability");

        final List<?> permissions = (List<?>) manifest.get("permissions");
        assertNotNull(permissions, "the manifest must declare permissions");
        final List<String> ids = permissions.stream()
                .map(entry -> String.valueOf(((Map<?, ?>) entry).get("id")))
                .toList();

        assertTrue(ids.contains("turboism.ui.viewport.read"), "cubism.preview.capture requires viewport read");
        assertTrue(ids.contains("turboism.process.run"), "gifsicle optimization requires process execution");
        assertFalse(ids.contains("turboism.cubism.model.write"), "recorder must not request model write permission");
    }

    private static Map<String, ?> readManifest() throws Exception {
        try (InputStream stream = PhysicsGifRecorderManifestTest.class
                .getClassLoader()
                .getResourceAsStream("META-INF/turboism/plugin.json")) {
            assertNotNull(stream, "missing plugin.json");
            return Json.parseObject(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
