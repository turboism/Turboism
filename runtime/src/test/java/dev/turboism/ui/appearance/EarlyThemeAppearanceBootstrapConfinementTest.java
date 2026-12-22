package dev.turboism.ui.appearance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.persistence.config.StoredDocument;
import dev.turboism.persistence.config.TypedConfigDocumentCodec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EarlyThemeAppearanceBootstrapConfinementTest {

    @TempDir
    Path tempDir;

    @Test
    void readsSelectionAcrossVerifiedWineMountBoundaryAndRejectsRedirectionOrSymlink() throws Exception {
        final Path canonicalBase = tempDir.toRealPath();
        final Path home = Files.createDirectory(canonicalBase.resolve("home"));
        final Path elsewhere = Files.createDirectory(canonicalBase.resolve("elsewhere"));
        final Path selection = home.resolve("config/dev.turboism.plugin.uitheme")
                .resolve(EarlyThemeAppearanceBootstrap.SELECTION_PATH);
        Files.createDirectories(selection.getParent());
        final String encoded = TypedConfigDocumentCodec.encode(new StoredDocument(
                EarlyThemeAppearanceBootstrap.SUPPORTED_SCHEMA_VERSION,
                1L,
                Map.of(EarlyThemeAppearanceBootstrap.SELECTED_THEME_KEY, "[\"turboism.dark\"]")));
        Files.writeString(selection, encoded, StandardCharsets.UTF_8);

        final ConfinedPaths.AncestorProbe verifiedMount = new ConfinedPaths.AncestorProbe() {
            @Override
            public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                if (path.equals(home)) {
                    throw new FileSystemException(path.toString(), null, ConfinedPaths.WINE_MOUNT_POINT_REASON);
                }
                return ConfinedPaths.SYSTEM_PROBE.readNoFollow(path);
            }

            @Override
            public BasicFileAttributes readFollowing(final Path path) throws IOException {
                return ConfinedPaths.SYSTEM_PROBE.readFollowing(path);
            }

            @Override
            public Path toRealPath(final Path path) throws IOException {
                return ConfinedPaths.SYSTEM_PROBE.toRealPath(path);
            }
        };
        final EarlyThemeAppearanceBootstrap verified =
                new EarlyThemeAppearanceBootstrap(home, getClass().getClassLoader(), () -> {}, verifiedMount);
        assertEquals(Optional.of("turboism.dark"), verified.readSelectionThemeId());

        final ConfinedPaths.AncestorProbe redirectedMount = new ConfinedPaths.AncestorProbe() {
            @Override
            public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                if (path.equals(home)) {
                    throw new FileSystemException(path.toString(), null, ConfinedPaths.WINE_MOUNT_POINT_REASON);
                }
                return ConfinedPaths.SYSTEM_PROBE.readNoFollow(path);
            }

            @Override
            public BasicFileAttributes readFollowing(final Path path) throws IOException {
                return ConfinedPaths.SYSTEM_PROBE.readFollowing(path);
            }

            @Override
            public Path toRealPath(final Path path) {
                return elsewhere;
            }
        };
        final EarlyThemeAppearanceBootstrap redirected =
                new EarlyThemeAppearanceBootstrap(home, getClass().getClassLoader(), () -> {}, redirectedMount);
        assertTrue(redirected.readSelectionThemeId().isEmpty());

        final Path linkedHome = Files.createSymbolicLink(canonicalBase.resolve("linked-home"), home);
        final EarlyThemeAppearanceBootstrap symlinked =
                new EarlyThemeAppearanceBootstrap(linkedHome, getClass().getClassLoader(), () -> {});
        assertTrue(symlinked.readSelectionThemeId().isEmpty());
    }
}
