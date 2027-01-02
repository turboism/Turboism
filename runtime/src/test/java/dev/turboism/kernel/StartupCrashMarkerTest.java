package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.kernel.wiring.StartupCrashMarker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StartupCrashMarkerTest {

    @TempDir
    Path home;

    @Test
    void clearsExistingMarkerFile() throws Exception {
        final Path marker = StartupCrashMarker.markerPath(home);
        Files.createDirectories(marker.getParent());
        Files.writeString(marker, "{\"schemaVersion\":1}");
        final List<String> diagnostics = new ArrayList<>();

        StartupCrashMarker.clear(home, diagnostics::add);

        assertFalse(Files.exists(marker));
        assertTrue(diagnostics.isEmpty());
    }

    @Test
    void ignoresMissingMarkerFile() {
        final List<String> diagnostics = new ArrayList<>();

        StartupCrashMarker.clear(home, diagnostics::add);

        assertTrue(diagnostics.isEmpty());
    }

    @Test
    void refusesToDeleteSymlinkMarker() throws Exception {
        final Path target = Files.writeString(home.resolve("outside.json"), "keep");
        final Path marker = StartupCrashMarker.markerPath(home);
        Files.createDirectories(marker.getParent());
        Files.createSymbolicLink(marker, target);
        final List<String> diagnostics = new ArrayList<>();

        StartupCrashMarker.clear(home, diagnostics::add);

        assertTrue(Files.exists(target));
        assertTrue(Files.isSymbolicLink(marker));
        assertFalse(diagnostics.isEmpty());
    }
}
