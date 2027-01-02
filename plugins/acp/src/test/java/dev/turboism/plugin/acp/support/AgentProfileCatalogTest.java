package dev.turboism.plugin.acp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AgentProfileCatalogTest {

    @Test
    void bundledCatalogContainsAll31DomesticAndInternationalProfiles() {
        final List<AgentProfile> profiles = AgentProfileCatalog.defaults();
        assertEquals(profiles, AgentProfileCatalog.profiles());
        assertEquals(31, profiles.size());
        assertEquals("claude", AgentProfileCatalog.defaultAgentId());

        final Set<String> ids = profiles.stream().map(AgentProfile::id).collect(Collectors.toSet());
        assertEquals(31, ids.size());

        // Existing 9 profiles
        for (String id :
                List.of("claude", "codex", "gemini", "opencode", "pi", "devin", "antigravity", "deepseek", "vibe")) {
            assertTrue(ids.contains(id), "Missing existing profile: " + id);
        }
        // Domestic 7 profiles
        for (String id : List.of("codebuddy", "trae", "qwen", "qoder", "kimi", "minimax", "glm")) {
            assertTrue(ids.contains(id), "Missing domestic profile: " + id);
        }
        // International 15 profiles
        for (String id : List.of(
                "copilot", "cursor", "kiro", "cline", "goose", "junie", "kilo", "auggie", "amp", "muse", "droid", "fx",
                "hermes", "cortex", "vtcode")) {
            assertTrue(ids.contains(id), "Missing international profile: " + id);
        }
    }

    @Test
    void geminiProfileUsesAcpPrimaryWithExperimentalAcpFallback() {
        final AgentProfile gemini = AgentProfileCatalog.profile("gemini").orElseThrow();
        assertEquals(List.of("--acp"), gemini.arguments());
        assertEquals(List.of(List.of("--experimental-acp")), gemini.fallbackArguments());
        assertEquals(
                List.of(List.of("--acp"), List.of("--experimental-acp")),
                gemini.argumentCandidatesFor(Path.of("/usr/local/bin/gemini")));
    }

    @Test
    void profilesDeclareExpectedExecutablesArgumentsAndEnvironments() {
        final AgentProfile codebuddy = AgentProfileCatalog.profile("codebuddy").orElseThrow();
        assertEquals(List.of("codebuddy", "cbc"), codebuddy.executableCandidates());
        assertEquals(List.of("--acp"), codebuddy.arguments());

        final AgentProfile trae = AgentProfileCatalog.profile("trae").orElseThrow();
        assertEquals(List.of("traecli"), trae.executableCandidates());
        assertEquals(List.of("acp", "serve"), trae.arguments());

        final AgentProfile cursor = AgentProfileCatalog.profile("cursor").orElseThrow();
        assertEquals(List.of("cursor-agent", "agent"), cursor.executableCandidates());
        assertEquals(List.of("acp"), cursor.arguments());

        final AgentProfile junie = AgentProfileCatalog.profile("junie").orElseThrow();
        assertEquals(List.of("--acp", "true"), junie.arguments());

        final AgentProfile auggie = AgentProfileCatalog.profile("auggie").orElseThrow();
        assertEquals(Map.of("AUGMENT_DISABLE_AUTO_UPDATE", "1"), auggie.environment());

        final AgentProfile muse = AgentProfileCatalog.profile("muse").orElseThrow();
        assertEquals(Map.of("MUSE_EXPERIMENTAL_ACP", "on"), muse.environment());

        final AgentProfile droid = AgentProfileCatalog.profile("droid").orElseThrow();
        assertEquals(List.of("exec", "--output-format", "acp-daemon"), droid.arguments());
        assertEquals(Map.of("DROID_DISABLE_AUTO_UPDATE", "true"), droid.environment());

        final AgentProfile vtcode = AgentProfileCatalog.profile("vtcode").orElseThrow();
        assertEquals(Map.of("VT_ACP_ENABLED", "1", "VT_ACP_ZED_ENABLED", "1"), vtcode.environment());
    }

    @Test
    void backwardCompatibleConstructorsDefaultEnvironmentAndFallbackArguments() {
        final AgentProfile legacy7 = new AgentProfile(
                "demo", "Demo", List.of("demo"), List.of("--acp"), List.of(), "install", "https://example.com");
        assertTrue(legacy7.environment().isEmpty());
        assertTrue(legacy7.fallbackArguments().isEmpty());

        final AgentProfile legacy9 = new AgentProfile(
                "demo2",
                "Demo 2",
                List.of("demo2"),
                List.of("--acp"),
                List.of(),
                Map.of(),
                Map.of(),
                "install",
                "https://example.com");
        assertTrue(legacy9.environment().isEmpty());
        assertTrue(legacy9.fallbackArguments().isEmpty());
    }

    @Test
    void resolveEnvironmentPreservesInheritedHostValuesAndAppliesOverrides() {
        final AgentProfile vtcode = AgentProfileCatalog.profile("vtcode").orElseThrow();

        // Neither inherited: both profile defaults applied
        assertEquals(
                Map.of("VT_ACP_ENABLED", "1", "VT_ACP_ZED_ENABLED", "1", "HTTP_PROXY", "http://127.0.0.1:7890"),
                vtcode.resolveEnvironment(Map.of(), Map.of("HTTP_PROXY", "http://127.0.0.1:7890"), false));

        // User already set VT_ACP_ENABLED=0 in host env -> do not overwrite it
        assertEquals(
                Map.of("VT_ACP_ZED_ENABLED", "1"),
                vtcode.resolveEnvironment(Map.of("VT_ACP_ENABLED", "0"), Map.of(), false));

        // Case-insensitive match on Windows preserves lowercase inherited var
        assertEquals(
                Map.of("VT_ACP_ZED_ENABLED", "1"),
                vtcode.resolveEnvironment(Map.of("vt_acp_enabled", "0"), Map.of(), true));
    }

    @Test
    void parseProfilesRejectsInvalidCatalogs() {
        assertThrows(IllegalArgumentException.class, () -> AgentProfileCatalog.parseProfiles("{}"));
        assertThrows(IllegalArgumentException.class, () -> AgentProfileCatalog.parseProfiles("{\"profiles\":[]}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> AgentProfileCatalog.parseProfiles(
                        "{\"profiles\":[{\"id\":\"custom\",\"displayName\":\"Custom\",\"executableCandidates\":[\"c\"]}]}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> AgentProfileCatalog.parseProfiles("{\"profiles\":["
                        + "{\"id\":\"dup\",\"displayName\":\"A\",\"executableCandidates\":[\"a\"]},"
                        + "{\"id\":\"dup\",\"displayName\":\"B\",\"executableCandidates\":[\"b\"]}"
                        + "]}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> AgentProfileCatalog.parseProfiles(
                        "{\"profiles\":[{\"id\":\"bad\",\"displayName\":\"Bad\",\"executableCandidates\":[\"b\"],"
                                + "\"environment\":{\"INVALID-KEY\":\"1\"}}]}"));
    }

    @Test
    void agentLocatorProbePropagatesProfileEnvironment(@TempDir final Path tempDir) throws Exception {
        Assumptions.assumeFalse(AgentLocator.isWindows());
        final Path script = tempDir.resolve("env-check.sh");
        Files.writeString(
                script,
                "#!/bin/sh\n"
                        + "if [ \"$MUSE_EXPERIMENTAL_ACP\" = \"on\" ]; then\n"
                        + "  echo '1.0.0'\n"
                        + "  exit 0\n"
                        + "fi\n"
                        + "exit 1\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));

        assertFalse(AgentLocator.probe(script, Duration.ofSeconds(5)));
        assertTrue(AgentLocator.probe(script, Duration.ofSeconds(5), Map.of("MUSE_EXPERIMENTAL_ACP", "on")));
    }
}
