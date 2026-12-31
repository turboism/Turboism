package dev.turboism.runtime.env;

import java.util.Locale;

/**
 * Canonical stateless, read-only operating system classification for {@code :runtime}.
 *
 * <p>All runtime packages read {@code os.name} through this leaf helper so platform checks stay
 * consistent across process guards, path resolvers, file openers, and worker sandboxes.
 */
public final class HostOperatingSystem {

    private static final String OS_NAME_PROPERTY = "os.name";

    private HostOperatingSystem() {}

    /**
     * Returns the raw JVM {@code os.name} system property, or an empty string when absent.
     *
     * @return the current {@code os.name} value, never {@code null}
     */
    public static String osName() {
        return System.getProperty(OS_NAME_PROPERTY, "");
    }

    /**
     * Returns whether the current JVM is running on Windows.
     *
     * @return {@code true} when {@link #osName()} identifies Windows
     */
    public static boolean isWindows() {
        return isWindows(osName());
    }

    /**
     * Returns whether the supplied {@code os.name} value identifies Windows.
     *
     * @param osName raw {@code os.name} string, may be {@code null}
     * @return {@code true} when {@code osName} contains {@code "win"} (case-insensitive, root locale)
     */
    public static boolean isWindows(final String osName) {
        return normalize(osName).contains("win");
    }

    /**
     * Returns whether the current JVM is running on macOS / Darwin.
     *
     * @return {@code true} when {@link #osName()} identifies macOS or Darwin
     */
    public static boolean isMac() {
        return isMac(osName());
    }

    /**
     * Returns whether the supplied {@code os.name} value identifies macOS / Darwin.
     *
     * @param osName raw {@code os.name} string, may be {@code null}
     * @return {@code true} when {@code osName} contains {@code "mac"} or {@code "darwin"}
     */
    public static boolean isMac(final String osName) {
        final String lower = normalize(osName);
        return lower.contains("mac") || lower.contains("darwin");
    }

    /**
     * Returns whether the current JVM is running on Linux.
     *
     * @return {@code true} when {@link #osName()} identifies Linux
     */
    public static boolean isLinux() {
        return isLinux(osName());
    }

    /**
     * Returns whether the supplied {@code os.name} value identifies Linux.
     *
     * @param osName raw {@code os.name} string, may be {@code null}
     * @return {@code true} when {@code osName} contains {@code "linux"}
     */
    public static boolean isLinux(final String osName) {
        return normalize(osName).contains("linux");
    }

    private static String normalize(final String osName) {
        return osName == null ? "" : osName.toLowerCase(Locale.ROOT);
    }
}
