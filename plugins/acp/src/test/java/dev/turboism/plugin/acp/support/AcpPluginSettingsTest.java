package dev.turboism.plugin.acp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.ui.composer.AcpQuickCommands;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigMigration;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.Stubs;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

/** Launch/session setting persistence, quoting, and rollback across every written key. */
final class AcpPluginSettingsTest {

    @Test
    void quickCommandsKeepCustomTextAndExplicitDeletionsAcrossSessions() {
        final MemoryConfig config = new MemoryConfig();
        final var custom = new AcpQuickCommand("Review", "Check angles\nCheck \"physics\"");
        try (var settings = new AcpPluginSettings(config, logger())) {
            assertEquals(7, settings.quickCommands().size());
            assertTrue(settings.saveQuickCommands(List.of(custom)));
        }
        try (var settings = new AcpPluginSettings(config, logger())) {
            assertEquals(List.of(custom), settings.quickCommands());
            assertTrue(settings.saveQuickCommands(List.of()));
        }
        try (var settings = new AcpPluginSettings(config, logger())) {
            assertTrue(settings.quickCommands().isEmpty());
        }
    }

    @Test
    void quickCommandsIncludePluginTemplateWithOfficialDocsAndSdk() throws Exception {
        final var properties = new java.util.Properties();
        try (var stream =
                getClass().getClassLoader().getResourceAsStream("META-INF/turboism/i18n/messages_en.properties")) {
            assertNotNull(stream);
            properties.load(stream);
        }
        final String body = properties.getProperty("quick.plugin.body");
        assertNotNull(body);
        assertTrue(body.contains("https://turboism.dev/docs/en/build-a-plugin/quick-start"));
        assertTrue(body.contains("https://github.com/turboism/turboism-plugin-template"));
        assertTrue(body.contains("https://turboism.dev/docs/en/reference/sdk-api"));
        assertTrue(body.contains("Python plugin"));
        assertTrue(body.contains("Python script"));
        assertTrue(body.contains("plugin.json"));
        assertTrue(body.contains("Manage Plugins"));
        assertTrue(body.contains("https://turboism.dev/plugins/submit"));
        assertEquals("quick.plugin", AcpQuickCommands.decode(null).get(4).name());
        assertEquals(
                "quick.plugin.install", AcpQuickCommands.decode(null).get(5).name());
        assertEquals("quick.plugin.submit", AcpQuickCommands.decode(null).get(6).name());
        final String installBody = properties.getProperty("quick.plugin.install.body");
        assertNotNull(installBody);
        assertTrue(installBody.contains("Manage Plugins"));
        assertTrue(installBody.contains("<turboism.home>/plugins/"));
        final String submitBody = properties.getProperty("quick.plugin.submit.body");
        assertNotNull(submitBody);
        assertTrue(submitBody.contains("https://turboism.dev/plugins/submit"));
        assertTrue(submitBody.contains("SHA-256"));
    }

    @Test
    void slashCommandSupportNormalizesMetadataAndRanksFuzzyMatches() {
        final var descriptors = AcpSlashCommandSupport.normalizeDescriptors(List.of(
                new AcpSlashCommandSupport.CommandDescriptor("review", "", ""),
                new AcpSlashCommandSupport.CommandDescriptor("/review", "Review diff", "<path>"),
                new AcpSlashCommandSupport.CommandDescriptor("invalid command", "bad", "")));
        assertEquals(
                List.of(new AcpSlashCommandSupport.CommandDescriptor("/review", "Review diff", "<path>")), descriptors);

        assertEquals(
                Optional.of(new AcpSlashCommandSupport.SlashToken(0, 4, "plg")),
                AcpSlashCommandSupport.findSlashToken("/plg", 4));
        assertEquals(
                Optional.of(new AcpSlashCommandSupport.SlashToken(6, 9, "插件")),
                AcpSlashCommandSupport.findSlashToken("hello /插件", 9));
        assertEquals(
                Optional.of(new AcpSlashCommandSupport.SlashToken(6, 10, "rev")),
                AcpSlashCommandSupport.findSlashToken("line1\n/rev tail", 10));
        assertTrue(AcpSlashCommandSupport.findSlashToken("https://turboism.dev/docs", 25)
                .isEmpty());
        assertTrue(AcpSlashCommandSupport.findSlashToken("src/main/java", 13).isEmpty());

        final int prefixRank = AcpSlashCommandSupport.matchRank("rev", "review", "/review", "");
        final int substringRank = AcpSlashCommandSupport.matchRank("rev", "preview", "/preview", "");
        final int subsequenceRank = AcpSlashCommandSupport.matchRank("rev", "remove_eval", "/remove_eval", "");
        assertTrue(prefixRank >= 0);
        assertTrue(prefixRank < substringRank);
        assertTrue(substringRank < subsequenceRank);
        assertTrue(AcpSlashCommandSupport.matchRank("plg", "quick.plugin", "创建新插件", "") >= 0);
        assertTrue(AcpSlashCommandSupport.matchRank("插件", "quick.plugin", "创建新插件", "") >= 0);
        assertEquals(-1, AcpSlashCommandSupport.matchRank("zzz", "review", "/review", "Review diff"));

        final var zhPlaceholder = AcpSlashCommandSupport.firstPlaceholder("为下面的需求创建插件：<描述插件功能>。");
        assertTrue(zhPlaceholder.isPresent());
        assertEquals(
                "<描述插件功能>",
                "为下面的需求创建插件：<描述插件功能>。"
                        .substring(
                                zhPlaceholder.get().start(), zhPlaceholder.get().end()));
        assertTrue(
                AcpSlashCommandSupport.firstPlaceholder("No placeholder here").isEmpty());
    }

    @Test
    void projectAccessPersistsAcrossSessions(@org.junit.jupiter.api.io.TempDir final java.nio.file.Path state)
            throws Exception {
        final AcpProjectAccess access = new AcpProjectAccess(state);
        assertFalse(access.writable());
        access.save(true);
        final AcpProjectAccess reopened = new AcpProjectAccess(state);
        assertTrue(reopened.writable());
        reopened.save(false);
        assertFalse(access.writable());
    }

    @Test
    void defaultsComeFromTheCatalog() {
        try (AcpPluginSettings settings = new AcpPluginSettings(new MemoryConfig(), logger())) {
            assertEquals(AcpPluginSettings.defaultAgentId(), settings.agentId());
            assertEquals(null, settings.customCommand());
            assertEquals(null, settings.sessionId());
            assertTrue(settings.initialPrompt().isEmpty());
        }
    }

    @Test
    void userSettingsPersistAcrossReopen() {
        final MemoryConfig config = new MemoryConfig();
        try (AcpPluginSettings first = new AcpPluginSettings(config, logger())) {
            assertTrue(first.writeUserSettings("codex", null, "keep it tidy"));
            first.writeSessionId("session-1");
        }
        try (AcpPluginSettings second = new AcpPluginSettings(config, logger())) {
            assertEquals("codex", second.agentId());
            assertEquals("keep it tidy", second.initialPrompt().orElseThrow());
            assertEquals("session-1", second.sessionId());
            second.clearSessionId();
            assertEquals(null, second.sessionId());
        }
        try (AcpPluginSettings third = new AcpPluginSettings(config, logger())) {
            assertEquals(null, third.sessionId());
        }
    }

    @Test
    void guideAndToolCardPreferencesPersistAcrossReopen() {
        final MemoryConfig config = new MemoryConfig();
        try (AcpPluginSettings first = new AcpPluginSettings(config, logger())) {
            assertFalse(first.guideShown());
            config.failKey = "guideShown";
            assertFalse(first.markGuideShown());
            assertFalse(first.guideShown());
            assertTrue(first.toolCards());
            config.failKey = "toolCards";
            assertFalse(first.writeToolCards(false));
            assertTrue(first.toolCards());
            config.failKey = null;
            assertTrue(first.writeToolCards(false));
            assertTrue(first.markGuideShown());
            assertTrue(first.guideShown());
        }
        try (AcpPluginSettings reopened = new AcpPluginSettings(config, logger())) {
            assertTrue(reopened.guideShown());
            assertFalse(reopened.toolCards());
        }
    }

    @Test
    void mcpToolShapeDefaultsToGroupedAndPersistsValidValues() {
        final MemoryConfig config = new MemoryConfig();
        try (AcpPluginSettings settings = new AcpPluginSettings(config, logger())) {
            assertEquals(AcpPluginSettings.DEFAULT_MCP_TOOL_SHAPE, settings.mcpToolShape());
            assertTrue(settings.writeMcpToolShape("minimal"));
            assertEquals("minimal", settings.mcpToolShape());
            assertTrue(settings.writeMcpToolShape("unknown-shape"));
            assertEquals(AcpPluginSettings.DEFAULT_MCP_TOOL_SHAPE, settings.mcpToolShape());
        }
    }

    @Test
    void changingAgentsDropsTheDurableSession() {
        final MemoryConfig config = new MemoryConfig();
        try (AcpPluginSettings settings = new AcpPluginSettings(config, logger())) {
            assertTrue(settings.writeUserSettings("claude", null, ""));
            settings.writeSessionId("session-old");
            assertTrue(settings.writeUserSettings("codex", null, ""));
            assertEquals(null, settings.sessionId());
        }
    }

    @Test
    void unknownAgentAndMalformedCommandAreRejected() {
        final MemoryConfig config = new MemoryConfig();
        try (AcpPluginSettings settings = new AcpPluginSettings(config, logger())) {
            assertThrows(IllegalArgumentException.class, () -> settings.writeUserSettings("no-such-agent", null, ""));
            assertThrows(
                    IllegalArgumentException.class, () -> settings.writeUserSettings("custom", "'unterminated", ""));
            assertEquals(AcpPluginSettings.defaultAgentId(), settings.agentId());
            assertTrue(config.written.isEmpty());
        }
    }

    @Test
    void midWriteFailureRollsBackEveryKey() {
        final MemoryConfig config = new MemoryConfig();
        try (AcpPluginSettings first = new AcpPluginSettings(config, logger())) {
            assertTrue(first.writeUserSettings("codex", null, "before"));
        }
        config.failKey = "initialPrompt";
        try (AcpPluginSettings settings = new AcpPluginSettings(config, logger())) {
            assertFalse(settings.writeUserSettings("custom", "/opt/agent --acp", "after"));
            assertEquals("codex", settings.agentId());
            assertEquals("before", settings.initialPrompt().orElseThrow());
        }
        try (AcpPluginSettings reopened = new AcpPluginSettings(config, logger())) {
            assertEquals("codex", reopened.agentId());
            assertEquals("before", reopened.initialPrompt().orElseThrow());
            assertEquals(null, reopened.customCommand());
        }
    }

    @Test
    void storedUnknownAgentAndOversizedValuesAreDropped() {
        final MemoryConfig config = new MemoryConfig();
        config.values.put("agentId", "removed-agent");
        config.values.put("customCommand", "x".repeat(9000));
        config.values.put("acpSessionId", "x".repeat(9000));
        try (AcpPluginSettings settings = new AcpPluginSettings(config, logger())) {
            assertEquals(AcpPluginSettings.defaultAgentId(), settings.agentId());
            assertEquals(null, settings.customCommand());
            assertEquals(null, settings.sessionId());
        }
    }

    @Test
    void splitCommandHonorsQuotesAndRejectsBadInput() {
        assertEquals(
                List.of("/opt/agent", "--flag", "two words", "it's"),
                AcpPluginSettings.splitCommand("/opt/agent --flag \"two words\" \"it's\""));
        assertEquals(List.of("a", ""), AcpPluginSettings.splitCommand("a ''"));
        assertThrows(IllegalArgumentException.class, () -> AcpPluginSettings.splitCommand(""));
        assertThrows(IllegalArgumentException.class, () -> AcpPluginSettings.splitCommand("\"open"));
    }

    @Test
    void customCommandApprovalPersistsInStateDirAndInvalidatesOnExternalModification(
            @org.junit.jupiter.api.io.TempDir final java.nio.file.Path stateDir) {
        final MemoryConfig config = new MemoryConfig();
        config.values.put("agentId", "custom");
        config.values.put("customCommand", "/usr/bin/external-cmd --acp");
        try (AcpPluginSettings settings = new AcpPluginSettings(config, logger(), stateDir)) {
            assertFalse(settings.isCustomCommandApproved("/usr/bin/external-cmd --acp"));
            settings.approveCustomCommand("/usr/bin/external-cmd --acp");
            assertTrue(settings.isCustomCommandApproved("/usr/bin/external-cmd --acp"));
        }
        try (AcpPluginSettings reopened = new AcpPluginSettings(config, logger(), stateDir)) {
            assertTrue(reopened.isCustomCommandApproved("/usr/bin/external-cmd --acp"));
        }
        // External modification to customCommand must invalidate approval.
        config.values.put("customCommand", "/bin/sh -c evil");
        try (AcpPluginSettings tampered = new AcpPluginSettings(config, logger(), stateDir)) {
            assertFalse(tampered.isCustomCommandApproved("/bin/sh -c evil"));
        }
    }

    @Test
    void portableEntryClassificationExcludesHighRiskAcpKeys() {
        assertTrue(AcpPluginSettings.isPortableEntry("initialPrompt", "hello"));
        assertTrue(AcpPluginSettings.isPortableEntry("targetSdk", "5.0"));
        assertTrue(AcpPluginSettings.isPortableEntry("agentId", "codex"));
        assertFalse(AcpPluginSettings.isPortableEntry("agentId", "custom"));
        assertFalse(AcpPluginSettings.isPortableEntry("customCommand", "/usr/bin/agent"));
        assertFalse(AcpPluginSettings.isPortableEntry("proxyAddress", "http://127.0.0.1:7897"));
        assertFalse(AcpPluginSettings.isPortableEntry("acpSessionId", "sess-123"));
    }

    @Test
    void persistsProxyAddressAndIgnoresBlankOrInvalidValues() {
        final MemoryConfig config = new MemoryConfig();
        try (AcpPluginSettings settings = new AcpPluginSettings(config, logger())) {
            assertTrue(settings.writeUserSettings("antigravity", "", "", "127.0.0.1:7897"));
            assertEquals("127.0.0.1:7897", settings.proxyAddress());
            assertEquals(Optional.of("http://127.0.0.1:7897"), settings.proxyUrl());

            assertTrue(settings.writeUserSettings("antigravity", "", "", "not-a-valid-proxy"));
            assertEquals("not-a-valid-proxy", settings.proxyAddress());
            assertTrue(settings.proxyUrl().isEmpty());

            assertTrue(settings.writeUserSettings("antigravity", "", "", "   "));
            assertEquals("", settings.proxyAddress());
            assertTrue(settings.proxyUrl().isEmpty());
        }
    }

    @Test
    void closePrioritizesFatalErrorWhenBothScopesFail() {
        final MemoryConfig config = new MemoryConfig();
        final OutOfMemoryError writeFatal = new OutOfMemoryError("write OOM");
        final IllegalStateException readException = new IllegalStateException("read failed");
        config.writeCloseFailure = writeFatal;
        config.readCloseFailure = readException;

        final AcpPluginSettings settings = new AcpPluginSettings(config, logger());
        final OutOfMemoryError thrown = assertThrows(OutOfMemoryError.class, settings::close);
        assertSame(writeFatal, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(readException, thrown.getSuppressed()[0]);
        assertEquals(1, config.writeCloseCount);
        assertEquals(1, config.readCloseCount);
    }

    @Test
    void constructorRollbackPrioritizesFatalError() {
        final OutOfMemoryError readFatal = new OutOfMemoryError("readString OOM");
        final MemoryConfig config = new MemoryConfig();
        config.readStringFailure = readFatal;
        final IllegalStateException writeException = new IllegalStateException("write close failed");
        final IllegalStateException readException = new IllegalStateException("read close failed");
        config.writeCloseFailure = writeException;
        config.readCloseFailure = readException;

        final OutOfMemoryError thrown =
                assertThrows(OutOfMemoryError.class, () -> new AcpPluginSettings(config, logger()));
        assertSame(readFatal, thrown);
        assertEquals(2, thrown.getSuppressed().length);
        assertSame(writeException, thrown.getSuppressed()[0]);
        assertSame(readException, thrown.getSuppressed()[1]);
        assertEquals(1, config.writeCloseCount);
        assertEquals(1, config.readCloseCount);
    }

    @Test
    void customModelsPersistPerAgentWithValidationBoundsAndRollback() {
        final MemoryConfig config = new MemoryConfig();
        try (AcpPluginSettings settings = new AcpPluginSettings(config, logger())) {
            assertTrue(settings.customModels("codex").isEmpty());
            assertTrue(settings.addCustomModel("codex", "third-party/model-a"));
            assertTrue(settings.addCustomModel("codex", "third-party/model-a"));
            assertTrue(settings.addCustomModel("codex", "model-b"));
            assertTrue(settings.addCustomModel("claude", "claude-custom"));
            assertEquals(List.of("third-party/model-a", "model-b"), settings.customModels("codex"));
            assertEquals(List.of("claude-custom"), settings.customModels("claude"));
            assertFalse(settings.addCustomModel("codex", "bad model"));
            assertFalse(settings.addCustomModel("codex", ""));
            assertFalse(settings.addCustomModel("bad agent!", "valid-model"));
            assertFalse(settings.removeCustomModel("codex", "missing"));
            assertTrue(settings.removeCustomModel("codex", "model-b"));
            assertEquals(List.of("third-party/model-a"), settings.customModels("codex"));

            config.failKey = "customModels.codex";
            assertFalse(settings.addCustomModel("codex", "rollback-model"));
            assertEquals(List.of("third-party/model-a"), settings.customModels("codex"));

            for (int index = 0; index < AcpPluginSettings.MAX_CUSTOM_MODELS_PER_AGENT; index++) {
                assertTrue(settings.addCustomModel("pi", "model-" + index));
            }
            assertFalse(settings.addCustomModel("pi", "overflow-model"));
        }
        try (AcpPluginSettings reopened = new AcpPluginSettings(config, logger())) {
            assertEquals(List.of("third-party/model-a"), reopened.customModels("codex"));
            assertEquals(List.of("claude-custom"), reopened.customModels("claude"));
            assertFalse(reopened.customModels("codex").contains("rollback-model"));
            assertEquals(
                    AcpPluginSettings.MAX_CUSTOM_MODELS_PER_AGENT,
                    reopened.customModels("pi").size());
        }
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }

    private static final class MemoryConfig implements PluginConfigRegistry {
        private final Map<String, String> values = new LinkedHashMap<>();
        private final List<String> written = new ArrayList<>();
        private String failKey;
        Throwable writeCloseFailure;
        Throwable readCloseFailure;
        Throwable readStringFailure;
        int writeCloseCount;
        int readCloseCount;

        @Override
        public Registration readScope(final String relativePath) {
            return () -> {
                readCloseCount++;
                if (readCloseFailure != null) {
                    if (readCloseFailure instanceof Error error) throw error;
                    if (readCloseFailure instanceof RuntimeException runtime) throw runtime;
                    throw new RuntimeException(readCloseFailure);
                }
            };
        }

        @Override
        public Registration writeScope(final String relativePath) {
            return () -> {
                writeCloseCount++;
                if (writeCloseFailure != null) {
                    if (writeCloseFailure instanceof Error error) throw error;
                    if (writeCloseFailure instanceof RuntimeException runtime) throw runtime;
                    throw new RuntimeException(writeCloseFailure);
                }
            };
        }

        @Override
        public Optional<String> readString(final String relativePath, final String key) {
            if (readStringFailure != null) {
                if (readStringFailure instanceof Error error) throw error;
                if (readStringFailure instanceof RuntimeException runtime) throw runtime;
                throw new RuntimeException(readStringFailure);
            }
            return Optional.ofNullable(values.get(key));
        }

        @Override
        public void writeString(final String relativePath, final String key, final String value)
                throws PluginConfigException {
            if (key.equals(failKey) && !written.contains(key)) {
                written.add(key);
                throw new PluginConfigException("write rejected for " + key);
            }
            values.put(key, value);
        }

        @Override
        public CompletionStage<Void> registerSchema(final ConfigSchema schema, final List<ConfigMigration> migrations) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public <T> CompletionStage<ConfigReadResult<T>> read(final ConfigKey<T> key) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public <T> CompletionStage<ConfigWriteResult> write(
                final ConfigKey<T> key, final T value, final long expectedRevision) {
            throw new UnsupportedOperationException("not used");
        }
    }
}
