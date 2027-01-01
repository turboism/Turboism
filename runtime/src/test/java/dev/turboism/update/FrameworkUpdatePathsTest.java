package dev.turboism.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.update.state.FrameworkUpdatePaths;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Pins the platform cache root and launcher the self-update path resolves.
 *
 * <p>The update cache must sit outside the installation on every platform, and the relaunch must
 * pick the platform launcher, so the resolution is asserted for each branch. Paths are compared
 * as {@link Path} values so the expectations hold on any host that runs the suite.</p>
 */
class FrameworkUpdatePathsTest {

    private static final String UNIX_HOME = "/home/tester";
    private static final String WINDOWS_HOME = "C:\\Users\\tester";
    private static final String LOCAL_APP_DATA = "C:\\Users\\tester\\AppData\\Local";
    private static final String XDG_CACHE_HOME = "/var/cache/tester";
    private static final String UNIX_JAVA_HOME = "/opt/jdk";
    private static final String WINDOWS_JAVA_HOME = "C:\\jdk";

    @Test
    void linuxUsesTheXdgCacheHomeWhenItIsAbsolute() {
        assertEquals(Path.of(XDG_CACHE_HOME), FrameworkUpdatePaths.cacheRoot("Linux", UNIX_HOME, XDG_CACHE_HOME));
        assertSelfUpdateArea(Path.of(XDG_CACHE_HOME), "Linux", UNIX_HOME, XDG_CACHE_HOME);
    }

    @Test
    void linuxFallsBackToTheHomeCacheWhenXdgIsMissingOrRelative() {
        assertEquals(Path.of(UNIX_HOME, ".cache"), FrameworkUpdatePaths.cacheRoot("Linux", UNIX_HOME, null));
        assertEquals(Path.of(UNIX_HOME, ".cache"), FrameworkUpdatePaths.cacheRoot("Linux", UNIX_HOME, ""));
        assertSelfUpdateArea(Path.of(UNIX_HOME, ".cache"), "Linux", UNIX_HOME, "relative/cache");
    }

    @Test
    void macOSUsesTheLibraryCachesDirectory() {
        assertEquals(
                Path.of(UNIX_HOME, "Library", "Caches"),
                FrameworkUpdatePaths.cacheRoot("Mac OS X", UNIX_HOME, XDG_CACHE_HOME));
        assertSelfUpdateArea(Path.of(UNIX_HOME, "Library", "Caches"), "Mac OS X", UNIX_HOME, XDG_CACHE_HOME);
    }

    @Test
    void windowsUsesTheHomeCacheOutsideTheDefaultInstallRoot() {
        assertEquals(Path.of(WINDOWS_HOME, ".cache"), FrameworkUpdatePaths.cacheRoot("Windows 11", WINDOWS_HOME, null));
        assertSelfUpdateArea(Path.of(WINDOWS_HOME, ".cache"), "Windows 11", WINDOWS_HOME, null);
        final Path area = FrameworkUpdatePaths.selfUpdateArea("Windows 11", WINDOWS_HOME, null);
        final Path defaultInstallRoot =
                Path.of(LOCAL_APP_DATA, "Turboism").toAbsolutePath().normalize();
        assertFalse(
                Path.of(area.toString().toLowerCase(Locale.ROOT))
                        .startsWith(Path.of(defaultInstallRoot.toString().toLowerCase(Locale.ROOT))),
                area.toString());
    }

    @Test
    void theLauncherFollowsThePlatformNaming() {
        assertEquals("java.exe", FrameworkUpdatePaths.launcherName("Windows 11"));
        assertEquals("java", FrameworkUpdatePaths.launcherName("Linux"));
        assertEquals(Path.of(UNIX_JAVA_HOME, "bin", "java"), FrameworkUpdatePaths.launcher("Linux", UNIX_JAVA_HOME));
        assertEquals(
                Path.of(WINDOWS_JAVA_HOME, "bin", "java.exe"),
                FrameworkUpdatePaths.launcher("Windows 11", WINDOWS_JAVA_HOME));
    }

    private static void assertSelfUpdateArea(
            final Path cacheRoot, final String osName, final String userHome, final String xdgCacheHome) {
        final Path area = FrameworkUpdatePaths.selfUpdateArea(osName, userHome, xdgCacheHome);
        assertTrue(area.isAbsolute(), area.toString());
        assertEquals(Path.of("turboism"), area.getParent().getFileName(), area.toString());
        assertEquals(Path.of("self-update"), area.getFileName(), area.toString());
        assertEquals(cacheRoot.toAbsolutePath().normalize(), area.getParent().getParent(), area.toString());
    }
}
