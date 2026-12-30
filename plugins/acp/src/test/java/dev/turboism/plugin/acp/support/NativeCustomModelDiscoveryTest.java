package dev.turboism.plugin.acp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.json.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeCustomModelDiscoveryTest {

    @TempDir
    Path home;

    @Test
    void validatesBoundedCustomModelIds() {
        assertTrue(NativeCustomModelDiscovery.isValidModelId("provider/model-id"));
        assertTrue(NativeCustomModelDiscovery.isValidModelId("x".repeat(256)));
        assertFalse(NativeCustomModelDiscovery.isValidModelId(null));
        assertFalse(NativeCustomModelDiscovery.isValidModelId(" "));
        assertFalse(NativeCustomModelDiscovery.isValidModelId("bad model"));
        assertFalse(NativeCustomModelDiscovery.isValidModelId("line\nbreak"));
        assertFalse(NativeCustomModelDiscovery.isValidModelId("x".repeat(257)));
    }

    @Test
    void discoversClaudeModelsFromEnvironmentAndSettings() throws Exception {
        final Path claudeDir = Files.createDirectories(home.resolve(".claude"));
        Files.writeString(
                claudeDir.resolve("settings.json"),
                Json.stringify(Map.of(
                        "model",
                        "settings-model",
                        "env",
                        Map.of(
                                "ANTHROPIC_DEFAULT_OPUS_MODEL",
                                "settings-opus",
                                "ANTHROPIC_DEFAULT_SONNET_MODEL",
                                "env-sonnet"))));
        final NativeCustomModelDiscovery.ClaudeModels discovered = NativeCustomModelDiscovery.discoverClaudeModels(
                Map.of(
                        "ANTHROPIC_MODEL", "env-active",
                        "ANTHROPIC_DEFAULT_SONNET_MODEL", "env-sonnet",
                        "ANTHROPIC_DEFAULT_HAIKU_MODEL", "env-haiku",
                        "ANTHROPIC_SMALL_FAST_MODEL", "env-fast"),
                home);
        assertEquals("env-active", discovered.activeModel());
        assertEquals(
                List.of("env-active", "env-sonnet", "settings-opus", "env-haiku", "env-fast", "settings-model"),
                discovered.models().stream()
                        .map(NativeCustomModelDiscovery.DiscoveredModel::id)
                        .toList());

        final NativeCustomModelDiscovery.ClaudeModels settingsActive =
                NativeCustomModelDiscovery.discoverClaudeModels(Map.of(), home);
        assertEquals("settings-model", settingsActive.activeModel());

        Files.writeString(claudeDir.resolve("settings.json"), "{malformed");
        final NativeCustomModelDiscovery.ClaudeModels failSoft =
                NativeCustomModelDiscovery.discoverClaudeModels(Map.of("ANTHROPIC_MODEL", "env-only"), home);
        assertEquals("env-only", failSoft.activeModel());
        assertEquals(
                List.of("env-only"),
                failSoft.models().stream()
                        .map(NativeCustomModelDiscovery.DiscoveredModel::id)
                        .toList());
        assertTrue(NativeCustomModelDiscovery.discoverClaudeModels(Map.of(), home.resolve("missing"))
                .models()
                .isEmpty());
    }

    @Test
    void discoversCodexModelsAndProviderChannelsFromToml() throws Exception {
        final Path codexDir = Files.createDirectories(home.resolve(".codex"));
        Files.writeString(codexDir.resolve("config.toml"), """
                # local third-party setup
                model = "top-model"
                model_provider = "third"
                [model_providers.third]
                name = "Third Party"
                base_url = "https://example.invalid"
                [profiles.fast]
                model = "profile-model"
                model_provider = "other"
                [profiles.duplicate]
                model = "top-model"
                model_provider = "third"
                [model_providers.other]
                name = "Other Provider"
                """);
        final NativeCustomModelDiscovery.CodexModels discovered =
                NativeCustomModelDiscovery.discoverCodexModels(Map.of(), home);
        assertEquals("top-model", discovered.activeModel());
        assertEquals(
                List.of("top-model", "profile-model"),
                discovered.models().stream()
                        .map(NativeCustomModelDiscovery.DiscoveredModel::id)
                        .toList());
        assertEquals("Third Party/top-model", discovered.models().get(0).description());
        assertEquals("Other Provider/profile-model", discovered.models().get(1).description());

        Files.writeString(codexDir.resolve("config.toml"), "model = \"bad model\"\n[bad\n");
        assertTrue(NativeCustomModelDiscovery.discoverCodexModels(Map.of(), home)
                .models()
                .isEmpty());
        assertTrue(NativeCustomModelDiscovery.discoverCodexModels(Map.of(), home.resolve("missing"))
                .models()
                .isEmpty());
    }

    @Test
    void discoversDeepSeekModelsFromSettingsYamlAndEnvironment() throws Exception {
        final Path dshHome = Files.createDirectories(home.resolve(".dsh"));
        Files.writeString(dshHome.resolve("settings.yaml"), """
                # Local DeepSeek Harness settings
                llm-pi-ai:
                  providers:
                    my-gateway:
                      displayName: My Gateway
                      apiKeyEnv: GATEWAY_API_KEY
                      api: openai-completions
                      baseURL: https://gateway.example/v1
                      headers:
                        Authorization: Bearer secret-value
                      models:
                        - id: custom-a
                          name: Custom A
                        - id: custom-b
                    empty-provider:
                      models: []
                agent-default-model:
                  provider: my-gateway
                  model: custom-b
                  reasoningEffort: high
                """);
        Files.writeString(
                dshHome.resolve(".credentials.yaml"),
                "llm-pi-ai:\n  providers:\n    secret:\n      models:\n        - id: leaked-model\n");
        final NativeCustomModelDiscovery.DeepSeekModels discovered = NativeCustomModelDiscovery.discoverDeepSeekModels(
                Map.of("DEEPSEEK_MODEL", "deepseek-env", "DSH_MODEL", "dsh-env"), home);
        assertEquals("dsh-env", discovered.activeModel());
        assertEquals(
                List.of("my-gateway/custom-a", "my-gateway/custom-b", "dsh-env", "deepseek-env"),
                discovered.models().stream()
                        .map(NativeCustomModelDiscovery.DiscoveredModel::id)
                        .toList());
        assertEquals("My Gateway/custom-a", discovered.models().get(0).description());
        assertEquals("Custom A", discovered.models().get(0).name());
        assertEquals("custom-b", discovered.models().get(1).name());
        assertFalse(discovered.models().stream()
                .anyMatch(model -> model.id().contains("secret") || model.id().contains("leaked")));

        final NativeCustomModelDiscovery.DeepSeekModels settingsDefault =
                NativeCustomModelDiscovery.discoverDeepSeekModels(Map.of(), home);
        assertEquals("my-gateway/custom-b", settingsDefault.activeModel());

        Files.writeString(dshHome.resolve("settings.yaml"), "llm-pi-ai: [malformed\n  providers: {\n");
        assertTrue(NativeCustomModelDiscovery.discoverDeepSeekModels(Map.of(), home)
                .models()
                .isEmpty());
        assertTrue(NativeCustomModelDiscovery.discoverDeepSeekModels(Map.of(), home.resolve("missing"))
                .models()
                .isEmpty());
    }

    @Test
    void discoversDeepSeekModelsFromProfilePatchFiles() throws Exception {
        final Path dshHome = Files.createDirectories(home.resolve(".dsh"));
        final Path acpProfile = Files.createDirectories(dshHome.resolve("profiles/acp"));
        Files.writeString(acpProfile.resolve("cordis.patch.yml"), """
                # User patch layer
                - id: llm-pi-ai
                  name: "@deepseek-ai/dsh-llm-pi-ai"
                  config:
                    providers:
                      acme:
                        displayName: Acme Gateway
                        apiKeyEnv: ACME_KEY
                        models:
                          - id: acme-a
                            name: Acme A
                          - id: acme-b
                - id: agent-default-model
                  name: "@deepseek-ai/dsh-agent-default-model"
                  config:
                    provider: acme
                    model: acme-a
                """);
        final Path desktopProfile = Files.createDirectories(dshHome.resolve("profiles/desktop"));
        Files.writeString(desktopProfile.resolve("cordis.patch.yml"), """
                - insert:
                    - name: "@deepseek-ai/dsh-llm-pi-ai/provider"
                      config:
                        provider: desktop-provider
                        displayName: Desktop Provider
                        models:
                          - id: desk-model
                            name: Desktop Model
                - id: defaultModel
                  config:
                    provider: desktop-provider
                    model: desk-model
                """);
        final NativeCustomModelDiscovery.DeepSeekModels discovered =
                NativeCustomModelDiscovery.discoverDeepSeekModels(Map.of(), home);
        assertEquals("acme/acme-a", discovered.activeModel());
        assertEquals(
                List.of("acme/acme-a", "acme/acme-b", "desktop-provider/desk-model"),
                discovered.models().stream()
                        .map(NativeCustomModelDiscovery.DiscoveredModel::id)
                        .toList());
        assertEquals("Acme Gateway/acme-a", discovered.models().get(0).description());
        assertEquals("Desktop Provider/desk-model", discovered.models().get(2).description());

        Files.writeString(acpProfile.resolve("cordis.patch.yml"), "- id: [unterminated\n  config:\n");
        Files.writeString(desktopProfile.resolve("cordis.patch.yml"), "[]\n");
        final NativeCustomModelDiscovery.DeepSeekModels fallback =
                NativeCustomModelDiscovery.discoverDeepSeekModels(Map.of(), home);
        assertTrue(fallback.models().isEmpty());
        assertNull(fallback.activeModel());
    }

    @Test
    void discoversPiModelsFromModelsJson() throws Exception {
        final Path piDir = Files.createDirectories(home.resolve(".pi").resolve("agent"));
        final Map<String, Object> providers = new java.util.LinkedHashMap<>();
        providers.put(
                "local",
                Map.of("models", List.of(Map.of("id", "model-a", "name", "Local Model A"), Map.of("id", "bad id"))));
        providers.put("remote", Map.of("models", List.of(Map.of("id", "org/model-b"))));
        Files.writeString(piDir.resolve("models.json"), Json.stringify(Map.of("providers", providers)));
        final List<NativeCustomModelDiscovery.PiModel> models = NativeCustomModelDiscovery.discoverPiModels(home);
        assertEquals(
                List.of("local/model-a", "remote/org/model-b"),
                models.stream().map(NativeCustomModelDiscovery.PiModel::value).toList());
        assertEquals("Local Model A", models.get(0).name());
        assertEquals("org/model-b", models.get(1).name());

        final Path override = Files.createDirectories(home.resolve("pi-override"));
        Files.writeString(
                override.resolve("models.json"),
                Json.stringify(Map.of(
                        "providers", Map.of("override", Map.of("models", List.of(Map.of("id", "model-c")))))));
        assertEquals(
                List.of("override/model-c"),
                NativeCustomModelDiscovery.discoverPiModels(
                                Map.of("PI_CODING_AGENT_DIR", override.toString()), home.resolve("missing"))
                        .stream()
                        .map(NativeCustomModelDiscovery.PiModel::value)
                        .toList());

        Files.writeString(piDir.resolve("models.json"), "not json");
        assertTrue(NativeCustomModelDiscovery.discoverPiModels(home).isEmpty());
        assertNull(
                NativeCustomModelDiscovery.discoverClaudeModels(Map.of(), null).activeModel());
    }

    @Test
    void deepSeekPatchOverlayExtractsLlmPatchesAndExcludesUiEntries(@TempDir final Path tempDir) throws Exception {
        final Path desktopDir = Files.createDirectories(tempDir.resolve(".dsh/profiles/desktop"));
        final Path acpDir = Files.createDirectories(tempDir.resolve(".dsh/profiles/acp"));
        final Path stateDir = Files.createDirectories(tempDir.resolve("state"));
        Files.writeString(desktopDir.resolve("cordis.patch.yml"), """
                - id: ui-chat
                  name: "@deepseek-ai/dsh-client-ui-chat"
                  config:
                    transcriptView: standard
                - id: llm-pi-ai
                  name: "@deepseek-ai/dsh-llm-pi-ai"
                  config:
                    providers:
                      opencode-go:
                        models:
                          - id: cat-jam-free
                """);
        Files.writeString(acpDir.resolve("cordis.patch.yml"), "[]\n");

        final Path overlay =
                DeepSeekPatchOverlay.prepareOverlay(Map.of(), tempDir, stateDir).orElseThrow();
        final String text = Files.readString(overlay);
        assertTrue(text.contains("id: llm-pi-ai"));
        assertTrue(text.contains("cat-jam-free"));
        assertFalse(text.contains("ui-chat"));

        // Explicit ACP override takes precedence and suppresses duplicate desktop entry.
        Files.writeString(acpDir.resolve("cordis.patch.yml"), """
                - id: llm-pi-ai
                  name: "@deepseek-ai/dsh-llm-pi-ai"
                """);
        assertTrue(
                DeepSeekPatchOverlay.prepareOverlay(Map.of(), tempDir, stateDir).isEmpty());
    }
}
