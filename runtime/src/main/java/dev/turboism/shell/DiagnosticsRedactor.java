package dev.turboism.shell;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Redacts local user paths, OS usernames, and common credential patterns from diagnostic metadata
 * and log lines before clipboard copy, GitHub issue URL generation, or ZIP archive export.
 */
final class DiagnosticsRedactor {

    static final String USER_HOME_PLACEHOLDER = "<user-home>";
    static final String USER_NAME_PLACEHOLDER = "<user>";
    static final String REDACTED_PLACEHOLDER = "<redacted>";

    private static final int MIN_EXPLICIT_USERNAME_LENGTH = 2;

    private static final Pattern WINDOWS_USER_HOME =
            Pattern.compile("(?i)[A-Za-z]:(?:\\\\\\\\|[/\\\\])Users(?:\\\\\\\\|[/\\\\])[^/\\\\\\s\"':,;)}\\]<>]+");
    private static final Pattern POSIX_USER_HOME = Pattern.compile("/(?:Users|home)/[^/\\s\"':,;)}\\]<>]+");
    private static final Pattern AUTH_HEADER = Pattern.compile(
            "(?im)((?:Proxy-)?Authorization\\s*[:=]\\s*)(?:(?:Bearer|Basic|Token|Digest)\\s+)?[^\\r\\n,;]+");
    private static final Pattern BEARER_TOKEN = Pattern.compile("(?i)\\b(Bearer\\s+)[A-Za-z0-9._~+/=-]{6,}");
    private static final Pattern URL_CREDENTIALS = Pattern.compile("(?i)(https?://)[^/\\s:@]+:[^/\\s@]+@");
    private static final Pattern KNOWN_SECRET_TOKENS =
            Pattern.compile("\\b(?:ghp_[A-Za-z0-9_]{10,}|github_pat_[A-Za-z0-9_]{10,}|gho_[A-Za-z0-9_]{10,}"
                    + "|ghu_[A-Za-z0-9_]{10,}|ghs_[A-Za-z0-9_]{10,}|sk-[A-Za-z0-9_-]{16,}"
                    + "|AIza[0-9A-Za-z_-]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}"
                    + "|eyJ[A-Za-z0-9_-]{10,}\\.eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,})\\b");
    private static final Pattern KEY_VALUE_SECRETS = Pattern.compile(
            "(?i)\\b(api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|secret[_-]?key"
                    + "|client[_-]?secret|private[_-]?key|password|passwd|secret|token)(\\s*[:=]\\s*)([\"']?)[^\\s\"',;)}\\]<>]+\\3");

    private final List<Pattern> explicitHomePatterns;
    private final Pattern explicitUserPattern;

    DiagnosticsRedactor(final String userHome, final String userName) {
        this.explicitHomePatterns = buildHomePatterns(userHome);
        this.explicitUserPattern = buildUserPattern(userName);
    }

    /** Creates a redactor bound to the current JVM process's {@code user.home} and {@code user.name}. */
    static DiagnosticsRedactor forCurrentEnvironment() {
        return new DiagnosticsRedactor(System.getProperty("user.home", ""), System.getProperty("user.name", ""));
    }

    /** Redacts sensitive paths, usernames, and credentials from {@code input}. */
    String redact(final String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String result = input;
        for (final Pattern homePattern : explicitHomePatterns) {
            result = homePattern.matcher(result).replaceAll(USER_HOME_PLACEHOLDER);
        }
        result = WINDOWS_USER_HOME.matcher(result).replaceAll(USER_HOME_PLACEHOLDER);
        result = POSIX_USER_HOME.matcher(result).replaceAll(USER_HOME_PLACEHOLDER);
        result = URL_CREDENTIALS.matcher(result).replaceAll("$1" + REDACTED_PLACEHOLDER + "@");
        result = AUTH_HEADER.matcher(result).replaceAll("$1" + REDACTED_PLACEHOLDER);
        result = BEARER_TOKEN.matcher(result).replaceAll("$1" + REDACTED_PLACEHOLDER);
        result = KNOWN_SECRET_TOKENS.matcher(result).replaceAll(REDACTED_PLACEHOLDER);
        result = KEY_VALUE_SECRETS.matcher(result).replaceAll("$1$2$3" + REDACTED_PLACEHOLDER + "$3");
        if (explicitUserPattern != null) {
            result = explicitUserPattern.matcher(result).replaceAll(USER_NAME_PLACEHOLDER);
        }
        return result;
    }

    /** Redacts every line in {@code lines}, preserving order. */
    List<String> redactLines(final List<String> lines) {
        Objects.requireNonNull(lines, "lines");
        final List<String> redacted = new ArrayList<>(lines.size());
        for (final String line : lines) {
            redacted.add(redact(line));
        }
        return List.copyOf(redacted);
    }

    private static List<Pattern> buildHomePatterns(final String userHome) {
        if (userHome == null) {
            return List.of();
        }
        final String trimmed = stripTrailingSeparators(userHome.trim());
        if (trimmed.length() < 2) {
            return List.of();
        }
        final boolean windowsStyle = trimmed.length() >= 2 && trimmed.charAt(1) == ':';
        final int flags = windowsStyle ? Pattern.CASE_INSENSITIVE : 0;
        final List<String> variants = new ArrayList<>(3);
        addUnique(variants, trimmed);
        addUnique(variants, trimmed.replace('\\', '/'));
        addUnique(variants, trimmed.replace('/', '\\'));
        addUnique(variants, trimmed.replace('/', '\\').replace("\\", "\\\\"));
        final List<Pattern> patterns = new ArrayList<>(variants.size());
        for (final String variant : variants) {
            patterns.add(Pattern.compile(Pattern.quote(variant), flags));
        }
        return List.copyOf(patterns);
    }

    private static Pattern buildUserPattern(final String userName) {
        if (userName == null) {
            return null;
        }
        final String trimmed = userName.trim();
        if (trimmed.length() < MIN_EXPLICIT_USERNAME_LENGTH) {
            return null;
        }
        return Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(trimmed) + "(?![A-Za-z0-9_])");
    }

    private static String stripTrailingSeparators(final String value) {
        int end = value.length();
        while (end > 1 && (value.charAt(end - 1) == '/' || value.charAt(end - 1) == '\\')) {
            end--;
        }
        return value.substring(0, end);
    }

    private static void addUnique(final List<String> values, final String candidate) {
        if (!candidate.isEmpty() && !values.contains(candidate)) {
            values.add(candidate);
        }
    }
}
