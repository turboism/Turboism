package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class ProtocolDeepLinkTest {

    @Test
    void acceptsValidTurboismPluginUris() {
        assertEquals(
                Optional.of("dev.turboism.plugin.model-import-3d"),
                ProtocolDeepLink.parsePluginId("turboism://plugin/dev.turboism.plugin.model-import-3d"));
        assertEquals(
                Optional.of("model-import-3d"), ProtocolDeepLink.parsePluginId("TURBOISM://PLUGIN/model-import-3d/"));
        assertEquals(
                Optional.of("Plugin_1.2-beta"),
                ProtocolDeepLink.parsePluginId("  turboism://plugin/Plugin_1.2-beta  "));
    }

    @Test
    void rejectsMalformedInjectionAndTraversalUris() {
        assertTrue(ProtocolDeepLink.parsePluginId(null).isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("").isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("https://evil.example/plugin.jar")
                .isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("turboism://install/https://evil.example/a.jar")
                .isEmpty());
        assertTrue(
                ProtocolDeepLink.parsePluginId("turboism://plugin/foo;calc.exe").isEmpty());
        assertTrue(
                ProtocolDeepLink.parsePluginId("turboism://plugin/foo&whoami").isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("turboism://plugin/foo|bar").isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("turboism://plugin/foo?url=https://evil.example/a.jar")
                .isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("turboism://plugin/foo#frag").isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("turboism://plugin/foo/bar").isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("turboism://plugin/..").isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("turboism://plugin/a..b").isEmpty());
        assertTrue(ProtocolDeepLink.parsePluginId("turboism://plugin/" + "a".repeat(129))
                .isEmpty());
    }

    @Test
    void validatesStandalonePluginIdentifiersStrictly() {
        assertTrue(ProtocolDeepLink.isValidPluginId("dev.turboism.plugin.sample"));
        assertTrue(ProtocolDeepLink.isValidPluginId("sample_plugin-1"));
        assertFalse(ProtocolDeepLink.isValidPluginId(null));
        assertFalse(ProtocolDeepLink.isValidPluginId(""));
        assertFalse(ProtocolDeepLink.isValidPluginId("."));
        assertFalse(ProtocolDeepLink.isValidPluginId(".."));
        assertFalse(ProtocolDeepLink.isValidPluginId("foo..bar"));
        assertFalse(ProtocolDeepLink.isValidPluginId("foo bar"));
        assertFalse(ProtocolDeepLink.isValidPluginId("foo/bar"));
        assertFalse(ProtocolDeepLink.isValidPluginId("foo$(whoami)"));
    }
}
