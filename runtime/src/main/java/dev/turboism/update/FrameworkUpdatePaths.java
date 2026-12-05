package dev.turboism.update;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Resolves the self-update cache area and the JVM launcher of the running platform.
 *
 * <p>The cache area must live outside the installation root, and the launcher must restart the
 * same JVM family that staged the update. Both facts are platform specific, so this class states
 * them once instead of inlining {@code .cache} or {@code java} at the call site.</p>
 *
 * <p>The cache area follows the platform convention: a dedicated {@code turboism-cache} directory
 * under {@code %LOCALAPPDATA%} on Windows (kept outside the default {@code %LOCALAPPDATA%\Turboism}
 * installation root), {@code ~/Library/Caches} on macOS, and {@code $XDG_CACHE_HOME} on the
 * remaining platforms when it holds an absolute path. A missing or relative variable falls back to
 * {@code ~/.cache}.</p>
 */
final class FrameworkUpdatePaths {

    /** System property naming the running user's home directory. */
    private static final String HOME_PROPERTY = "user.home";

    /** System property naming the running JVM installation. */
    private static final String JAVA_HOME_PROPERTY = "java.home";

    /** System property naming the running operating system. */
    private static final String OS_NAME_PROPERTY = "os.name";

    /** Environment variable holding the XDG cache directory. */
    private static final String XDG_CACHE_HOME_ENV = "XDG_CACHE_HOME";

    /** Environment variable holding the Windows local application data directory. */
    private static final String LOCAL_APP_DATA_ENV = "LOCALAPPDATA";

    /** Fallback cache directory name below the home directory. */
    private static final String HOME_CACHE_DIRECTORY = ".cache";

    /** macOS cache directory below the home directory. */
    private static final String LIBRARY_DIRECTORY = "Library";

    /** macOS cache root inside the library directory. */
    private static final String CACHES_DIRECTORY = "Caches";

    /** Product directory inside the platform cache root. */
    private static final String PRODUCT_DIRECTORY = "turboism";

    /** Product cache directory under Windows {@code %LOCALAPPDATA%}, distinct from the default install root. */
    private static final String WINDOWS_CACHE_DIRECTORY = "turboism-cache";

    /** Self-update directory inside the product directory. */
    private static final String SELF_UPDATE_DIRECTORY = "self-update";

    /** Directory inside a JVM installation that holds the launcher. */
    private static final String BIN_DIRECTORY = "bin";

    /** Launcher file name on Windows. */
    private static final String WINDOWS_LAUNCHER = "java.exe";

    /** Launcher file name on every other platform. */
    private static final String POSIX_LAUNCHER = "java";

    /** Lower-case OS name fragment that marks Windows. */
    private static final String WINDOWS_MARKER = "win";

    /** Lower-case OS name fragment that marks macOS. */
    private static final String MAC_MARKER = "mac";

    /** Value a missing system property or environment variable reads as. */
    private static final String ABSENT = "";

    /** Prefix of a rooted path. */
    private static final String ROOTED_PREFIX = "/";

    /** Shortest Windows drive path: the drive letter, the colon and one separator. */
    private static final int DRIVE_PATH_MINIMUM = 2;

    /** Index of the colon in a Windows drive path. */
    private static final int DRIVE_SEPARATOR_INDEX = 1;

    /** Colon that follows a Windows drive letter. */
    private static final char DRIVE_SEPARATOR = ':';

    /** Path separator of POSIX systems. */
    private static final char POSIX_SEPARATOR = '/';

    /** Path separator of Windows systems. */
    private static final char WINDOWS_SEPARATOR = '\\';

    private FrameworkUpdatePaths() {}

    /**
     * @return the absolute cache area the self-update download, stage and resource trees live under
     */
    static Path selfUpdateArea() {
        return selfUpdateArea(
                System.getProperty(OS_NAME_PROPERTY, ABSENT),
                System.getProperty(HOME_PROPERTY, ABSENT),
                System.getenv(XDG_CACHE_HOME_ENV),
                System.getenv(LOCAL_APP_DATA_ENV));
    }

    /**
     * @param osName the {@code os.name} value
     * @param userHome the {@code user.home} value
     * @param xdgCacheHome the {@code XDG_CACHE_HOME} value, or {@code null} when unset
     * @param localAppData the {@code LOCALAPPDATA} value, or {@code null} when unset
     * @return the absolute cache area of the self-update trees
     */
    static Path selfUpdateArea(
            final String osName, final String userHome, final String xdgCacheHome, final String localAppData) {
        final String productDirectory =
                isWindows(osName) && declaredAbsolute(localAppData) ? WINDOWS_CACHE_DIRECTORY : PRODUCT_DIRECTORY;
        return cacheRoot(osName, userHome, xdgCacheHome, localAppData)
                .resolve(productDirectory)
                .resolve(SELF_UPDATE_DIRECTORY)
                .toAbsolutePath()
                .normalize();
    }

    /**
     * @param osName the {@code os.name} value
     * @param userHome the {@code user.home} value
     * @param xdgCacheHome the {@code XDG_CACHE_HOME} value, or {@code null} when unset
     * @param localAppData the {@code LOCALAPPDATA} value, or {@code null} when unset
     * @return the platform cache root the product keeps its own directory under
     */
    static Path cacheRoot(
            final String osName, final String userHome, final String xdgCacheHome, final String localAppData) {
        if (isWindows(osName) && declaredAbsolute(localAppData)) {
            return Path.of(localAppData);
        }
        if (isMac(osName)) {
            return Path.of(userHome, LIBRARY_DIRECTORY, CACHES_DIRECTORY);
        }
        if (declaredAbsolute(xdgCacheHome)) {
            return Path.of(xdgCacheHome);
        }
        return Path.of(userHome, HOME_CACHE_DIRECTORY);
    }

    /** @return the launcher of the running JVM installation */
    static Path launcher() {
        return launcher(System.getProperty(OS_NAME_PROPERTY, ABSENT), System.getProperty(JAVA_HOME_PROPERTY, ABSENT));
    }

    /**
     * @param osName the {@code os.name} value
     * @param javaHome the {@code java.home} value
     * @return the launcher path inside the JVM installation
     */
    static Path launcher(final String osName, final String javaHome) {
        return Path.of(javaHome, BIN_DIRECTORY, launcherName(osName));
    }

    /**
     * @param osName the {@code os.name} value
     * @return the launcher file name of the platform
     */
    static String launcherName(final String osName) {
        return isWindows(osName) ? WINDOWS_LAUNCHER : POSIX_LAUNCHER;
    }

    /**
     * Returns whether a directory variable states an absolute path.
     *
     * <p>A rooted value and a Windows drive value both count, so the answer does not depend on the
     * host that resolves it; a blank or relative value falls back to the home cache root.</p>
     */
    private static boolean declaredAbsolute(final String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        if (candidate.startsWith(ROOTED_PREFIX)) {
            return true;
        }
        return candidate.length() > DRIVE_PATH_MINIMUM
                && Character.isLetter(candidate.charAt(0))
                && candidate.charAt(DRIVE_SEPARATOR_INDEX) == DRIVE_SEPARATOR
                && isPathSeparator(candidate.charAt(DRIVE_SEPARATOR_INDEX + 1));
    }

    private static boolean isPathSeparator(final char value) {
        return value == POSIX_SEPARATOR || value == WINDOWS_SEPARATOR;
    }

    private static boolean isWindows(final String osName) {
        return platformOf(osName).contains(WINDOWS_MARKER);
    }

    private static boolean isMac(final String osName) {
        return platformOf(osName).contains(MAC_MARKER);
    }

    private static String platformOf(final String osName) {
        return osName == null ? ABSENT : osName.toLowerCase(Locale.ROOT);
    }
}
