package dev.turboism.plugin.mcp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class McpPluginSettingsTest {

    @Test
    void persistsValidValuesRejectsOutOfBoundsAndNotifiesLiveRuntimeSettings() {
        final Map<String, String> store = new HashMap<>();
        final List<SettingsContribution> contributed = new ArrayList<>();
        final AtomicInteger liveUpdates = new AtomicInteger();

        final PluginConfigRegistry config = (PluginConfigRegistry) Proxy.newProxyInstance(
                PluginConfigRegistry.class.getClassLoader(),
                new Class<?>[] {PluginConfigRegistry.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "readScope", "writeScope" -> (Registration) () -> {};
                    case "readString" -> Optional.ofNullable(store.get(args[0] + ":" + args[1]));
                    case "writeString" -> {
                        store.put(args[0] + ":" + args[1], (String) args[2]);
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "contributeSettings" -> {
                        contributed.add((SettingsContribution) args[0]);
                        yield (Registration) () -> {};
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final PluginServiceDirectory services = (PluginServiceDirectory) Proxy.newProxyInstance(
                PluginServiceDirectory.class.getClassLoader(),
                new Class<?>[] {PluginServiceDirectory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "find" -> args[0] == UiHostCapabilityService.class ? Optional.of(uiHost) : Optional.empty();
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final PluginLocalization localization = (PluginLocalization) Proxy.newProxyInstance(
                PluginLocalization.class.getClassLoader(),
                new Class<?>[] {PluginLocalization.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "text" -> args.length >= 2 ? args[1] : args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final PluginLogger logger = new McpHttpServerTestFixtures.CapturingLogger();
        final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "config" -> config;
                    case "services" -> services;
                    case "localization" -> localization;
                    case "logger" -> logger;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final McpPluginSettings settings = new McpPluginSettings(context, liveUpdates::incrementAndGet);
        settings.enable();

        assertEquals(McpHttpServer.DEFAULT_REQUESTS_PER_MINUTE, settings.requestsPerMinute());
        assertEquals(McpHttpServer.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES, settings.sessionIdleTimeoutMinutes());
        assertEquals(McpHttpServer.DEFAULT_REQUIRE_AUTH_FOR_READ, settings.requireAuthForRead());
        assertEquals(McpHttpServer.DEFAULT_PORT, settings.port());
        assertEquals(McpServerDefaults.DEFAULT_AUTO_PORT_FALLBACK, settings.autoPortFallback());
        assertEquals(McpServerDefaults.DEFAULT_TOOL_SHAPE, settings.defaultToolShape());
        assertEquals(McpServerDefaults.DEFAULT_TOOL_SCOPE, settings.defaultToolScope());
        assertEquals(McpServerDefaults.DEFAULT_STRICT_SCOPE, settings.defaultStrictScope());
        assertEquals(9, contributed.size());

        final SettingsControl.Text rateControl =
                (SettingsControl.Text) contributed.get(1).control();
        assertFalse(rateControl.validator().validate("2400", "9").accepted());
        assertFalse(rateControl.validator().validate("2400", "12001").accepted());
        assertTrue(rateControl.validator().validate("2400", "9000").accepted());
        rateControl.binding().write("9000");
        assertEquals(9000, settings.requestsPerMinute());
        assertEquals(1, liveUpdates.get());

        final SettingsControl.Text idleControl =
                (SettingsControl.Text) contributed.get(2).control();
        assertFalse(idleControl.validator().validate("30", "0").accepted());
        assertTrue(idleControl.validator().validate("30", "15").accepted());
        idleControl.binding().write("15");
        assertEquals(15, settings.sessionIdleTimeoutMinutes());
        assertEquals(2, liveUpdates.get());

        final SettingsControl.Toggle authControl =
                (SettingsControl.Toggle) contributed.get(3).control();
        authControl.binding().write(true);
        assertTrue(settings.requireAuthForRead());
        assertEquals(3, liveUpdates.get());

        final SettingsControl.Text portControl =
                (SettingsControl.Text) contributed.get(4).control();
        assertFalse(portControl.validator().validate("43123", "70000").accepted());
        assertTrue(portControl.validator().validate("43123", "43124").accepted());
        portControl.binding().write("43124");
        assertEquals(43124, settings.port());
        assertEquals(3, liveUpdates.get());

        final SettingsControl.Toggle fallbackControl =
                (SettingsControl.Toggle) contributed.get(5).control();
        assertTrue(fallbackControl.binding().read());
        fallbackControl.binding().write(false);
        assertFalse(settings.autoPortFallback());
        assertEquals(3, liveUpdates.get());

        final SettingsControl.Choice shapeControl =
                (SettingsControl.Choice) contributed.get(6).control();
        assertEquals("flat", shapeControl.binding().read());
        shapeControl.binding().write("grouped");
        assertEquals("grouped", settings.defaultToolShape());
        assertEquals(
                dev.turboism.plugin.mcp.transport.McpToolShape.GROUPED,
                dev.turboism.plugin.mcp.transport.McpToolShape.parse(settings.defaultToolShape()));

        final SettingsControl.Choice scopeControl =
                (SettingsControl.Choice) contributed.get(7).control();
        assertEquals("all", scopeControl.binding().read());
        scopeControl.binding().write("modeling");
        assertEquals("modeling", settings.defaultToolScope());
        assertEquals(
                dev.turboism.plugin.mcp.transport.McpCapabilityScope.MODELING,
                dev.turboism.plugin.mcp.transport.McpCapabilityScope.parse(settings.defaultToolScope()));

        final SettingsControl.Toggle strictControl =
                (SettingsControl.Toggle) contributed.get(8).control();
        assertFalse(strictControl.binding().read());
        strictControl.binding().write(true);
        assertTrue(settings.defaultStrictScope());
        assertTrue(dev.turboism.plugin.mcp.transport.McpSessionToolPolicy.parseStrictScope(
                Boolean.toString(settings.defaultStrictScope())));
        assertEquals(3, liveUpdates.get());

        // Every editable control declares its default and writing defaultValue() restores the setting.
        assertEquals(
                Optional.of(Integer.toString(McpServerDefaults.DEFAULT_REQUESTS_PER_MINUTE)),
                rateControl.binding().defaultValue());
        assertEquals(
                Optional.of(Integer.toString(McpServerDefaults.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES)),
                idleControl.binding().defaultValue());
        assertEquals(
                Optional.of(McpServerDefaults.DEFAULT_REQUIRE_AUTH_FOR_READ),
                authControl.binding().defaultValue());
        assertEquals(
                Optional.of(Integer.toString(McpServerDefaults.DEFAULT_PORT)),
                portControl.binding().defaultValue());
        assertEquals(
                Optional.of(McpServerDefaults.DEFAULT_AUTO_PORT_FALLBACK),
                fallbackControl.binding().defaultValue());
        assertEquals(
                Optional.of(McpServerDefaults.DEFAULT_TOOL_SHAPE),
                shapeControl.binding().defaultValue());
        assertEquals(
                Optional.of(McpServerDefaults.DEFAULT_TOOL_SCOPE),
                scopeControl.binding().defaultValue());
        assertEquals(
                Optional.of(McpServerDefaults.DEFAULT_STRICT_SCOPE),
                strictControl.binding().defaultValue());

        rateControl.binding().write(rateControl.binding().defaultValue().orElseThrow());
        idleControl.binding().write(idleControl.binding().defaultValue().orElseThrow());
        authControl.binding().write(authControl.binding().defaultValue().orElseThrow());
        portControl.binding().write(portControl.binding().defaultValue().orElseThrow());
        fallbackControl.binding().write(fallbackControl.binding().defaultValue().orElseThrow());
        shapeControl.binding().write(shapeControl.binding().defaultValue().orElseThrow());
        scopeControl.binding().write(scopeControl.binding().defaultValue().orElseThrow());
        strictControl.binding().write(strictControl.binding().defaultValue().orElseThrow());

        assertEquals(McpServerDefaults.DEFAULT_REQUESTS_PER_MINUTE, settings.requestsPerMinute());
        assertEquals(McpServerDefaults.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES, settings.sessionIdleTimeoutMinutes());
        assertEquals(McpServerDefaults.DEFAULT_REQUIRE_AUTH_FOR_READ, settings.requireAuthForRead());
        assertEquals(McpServerDefaults.DEFAULT_PORT, settings.port());
        assertEquals(McpServerDefaults.DEFAULT_AUTO_PORT_FALLBACK, settings.autoPortFallback());
        assertEquals(McpServerDefaults.DEFAULT_TOOL_SHAPE, settings.defaultToolShape());
        assertEquals(McpServerDefaults.DEFAULT_TOOL_SCOPE, settings.defaultToolScope());
        assertEquals(McpServerDefaults.DEFAULT_STRICT_SCOPE, settings.defaultStrictScope());

        // Invalid persisted values must safely fall back to defaults.
        store.put(McpPluginSettings.CONFIG_FILE + ":" + McpPluginSettings.KEY_DEFAULT_TOOL_SHAPE, "unknown-shape");
        store.put(McpPluginSettings.CONFIG_FILE + ":" + McpPluginSettings.KEY_DEFAULT_TOOL_SCOPE, "invalid-scope");
        store.put(McpPluginSettings.CONFIG_FILE + ":" + McpPluginSettings.KEY_DEFAULT_STRICT_SCOPE, "maybe");
        assertEquals("flat", settings.defaultToolShape());
        assertEquals("all", settings.defaultToolScope());
        assertFalse(settings.defaultStrictScope());

        settings.disable();
    }
}
