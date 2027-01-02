package dev.turboism.psd;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;

/**
 * Cross-platform safe basename normalization for staged PSD files.
 *
 * <p>Rejects empty values, control characters, path separators and wildcards, trailing dots or
 * spaces, Windows reserved device names, and names exceeding 255 UTF-8 bytes so staged copies in
 * private temporary directories preserve meaningful basenames without risking path traversal or
 * platform-specific file creation failures.
 */
public final class PsdFileNames {

    /** Default fallback basename for external PSD edit allocations. */
    public static final String DEFAULT_EXTERNAL_EDIT_NAME = "external-edit.psd";

    /** Default fallback basename for REIMPORT_PSD staged files. */
    public static final String DEFAULT_REIMPORT_NAME = "reimport.psd";

    private static final int MAX_UTF8_BYTES = 255;

    private PsdFileNames() {}

    /**
     * Normalizes {@code sourceName} into a cross-platform safe {@code .psd} basename, falling back
     * to {@link #DEFAULT_EXTERNAL_EDIT_NAME} when unsafe.
     *
     * @param sourceName candidate source basename, or {@code null}
     * @return safe single-segment {@code .psd} file name
     */
    public static String safePsdName(final String sourceName) {
        return safePsdName(sourceName, DEFAULT_EXTERNAL_EDIT_NAME);
    }

    /**
     * Normalizes {@code sourceName} into a cross-platform safe {@code .psd} basename, falling back
     * to {@code fallback} when unsafe.
     *
     * @param sourceName candidate source basename, or {@code null}
     * @param fallback fallback safe {@code .psd} basename
     * @return safe single-segment {@code .psd} file name
     */
    public static String safePsdName(final String sourceName, final String fallback) {
        Objects.requireNonNull(fallback, "fallback");
        if (sourceName == null
                || sourceName.isBlank()
                || sourceName.equalsIgnoreCase(".psd")
                || sourceName.endsWith(".")
                || sourceName.endsWith(" ")
                || sourceName.codePoints().anyMatch(c -> c < 32 || c == 127 || "<>:\"/\\|?*".indexOf(c) >= 0)) {
            return fallback;
        }
        final String stem = sourceName.split("\\.", 2)[0].stripTrailing();
        if (stem.matches("(?iu)(CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|COM[1-9¹²³]|LPT[1-9¹²³])")) {
            return fallback;
        }
        final String name = sourceName.toLowerCase(Locale.ROOT).endsWith(".psd") ? sourceName : sourceName + ".psd";
        return name.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES ? fallback : name;
    }
}
