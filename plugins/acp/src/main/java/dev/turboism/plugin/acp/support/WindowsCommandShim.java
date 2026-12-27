package dev.turboism.plugin.acp.support;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Wraps Windows batch shims ({@code .cmd}/{@code .bat}) in {@code cmd.exe} so {@code CreateProcess}
 * can execute them safely without allowing shell metacharacter injection.
 */
public final class WindowsCommandShim {

    private WindowsCommandShim() {}

    /**
     * Wraps {@code argv} in a Windows {@code cmd.exe} shim when running on Windows.
     *
     * @param argv command line arguments
     * @return wrapped command line on Windows, or {@code argv} unchanged otherwise
     */
    public static List<String> wrap(final List<String> argv) {
        return wrap(argv, System.getProperty("os.name", ""));
    }

    /**
     * Wraps {@code argv} in a Windows {@code cmd.exe} shim when {@code operatingSystem} is Windows.
     *
     * @param argv command line arguments
     * @param operatingSystem operating system name
     * @return wrapped command line on Windows, or {@code argv} unchanged otherwise
     */
    public static List<String> wrap(final List<String> argv, final String operatingSystem) {
        if (!tracksWindowsShim(operatingSystem) || argv.isEmpty()) {
            return argv;
        }
        final String executable = argv.get(0).toLowerCase(Locale.ROOT);
        if (!executable.endsWith(".cmd") && !executable.endsWith(".bat")) return argv;
        final StringBuilder inner = new StringBuilder();
        for (String argument : argv) {
            inner.append(cmdQuoted(argument)).append(' ');
        }
        return List.of("cmd.exe", "/d", "/s", "/c", "\"" + inner.toString().strip() + "\"");
    }

    private static boolean tracksWindowsShim(final String operatingSystem) {
        return Objects.requireNonNullElse(operatingSystem, "")
                .toLowerCase(Locale.ROOT)
                .startsWith("windows");
    }

    private static String cmdQuoted(final String argument) {
        if (argument.chars()
                .anyMatch(value -> value < 0x20
                        || value == '"'
                        || value == '%'
                        || value == '!'
                        || value == '|'
                        || value == '<'
                        || value == '>'
                        || value == '&'
                        || value == '^')) {
            throw new IllegalArgumentException("agent command element cannot be passed through a Windows shell shim");
        }
        return "\"" + argument + "\"";
    }
}
