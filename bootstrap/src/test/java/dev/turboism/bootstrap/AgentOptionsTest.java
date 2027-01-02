package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.bootstrap.weave.AgentOptions;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentOptionsTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void usesPreviewDefaults() {
        final AgentOptions options = AgentOptions.parse(null, temporaryDirectory);

        assertEquals(temporaryDirectory.toAbsolutePath().normalize(), options.home());
        assertEquals("com.live2d.cubism.CEAppCtrl", options.hostClassName());
        assertEquals(90L, options.detectionTimeout().toSeconds());
    }

    @Test
    void parsesExplicitOptionsIncludingSpaces() {
        final Path home = temporaryDirectory.resolve("preview home");
        final AgentOptions options =
                AgentOptions.parse("home=" + home + ";hostClass=example.Host;timeoutSeconds=120", temporaryDirectory);

        assertEquals(home.toAbsolutePath().normalize(), options.home());
        assertEquals("example.Host", options.hostClassName());
        assertEquals(120L, options.detectionTimeout().toSeconds());
    }

    @Test
    void rejectsUnknownAndDuplicateOptions() {
        assertThrows(IllegalArgumentException.class, () -> AgentOptions.parse("unsafe=true", temporaryDirectory));
        assertThrows(
                IllegalArgumentException.class,
                () -> AgentOptions.parse("timeoutSeconds=1;timeoutSeconds=2", temporaryDirectory));
    }

    @Test
    void parsesOptionalLaunchTokenAndLeavesItNullWhenAbsent() {
        final String token = "ab".repeat(32);
        final AgentOptions withToken = AgentOptions.parse("launchToken=" + token, temporaryDirectory);
        assertEquals(token, withToken.launchToken());
        assertEquals(null, AgentOptions.parse(null, temporaryDirectory).launchToken());
    }

    @Test
    void rejectsMalformedLaunchToken() {
        assertThrows(
                IllegalArgumentException.class, () -> AgentOptions.parse("launchToken=not-hex", temporaryDirectory));
        assertThrows(
                IllegalArgumentException.class,
                () -> AgentOptions.parse("launchToken=" + "ab".repeat(31), temporaryDirectory));
    }

    @Test
    void parsesSafeModeOptionAndDefaultsToFalse() {
        assertEquals(false, AgentOptions.parse(null, temporaryDirectory).safeMode());
        assertEquals(
                true, AgentOptions.parse("safeMode=true", temporaryDirectory).safeMode());
        assertEquals(
                false, AgentOptions.parse("safeMode=false", temporaryDirectory).safeMode());
        final String token = "cd".repeat(32);
        final AgentOptions combined =
                AgentOptions.parse("timeoutSeconds=120;launchToken=" + token + ";safeMode=true", temporaryDirectory);
        assertEquals(120L, combined.detectionTimeout().toSeconds());
        assertEquals(token, combined.launchToken());
        assertEquals(true, combined.safeMode());
    }
}
