package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;

/**
 * Character encodings supported by Cubism Editor's native model-ID and parameter CSV export/import
 * commands.
 */
@CubismEditor
public enum EditorCsvEncoding {
    /** UTF-8 encoding, supported across all reviewed Cubism Editor versions ({@code 5.0.00+}). */
    UTF_8("UTF-8", StandardCharsets.UTF_8, ReviewedVersions.since("5.0.00")),
    /**
     * Shift_JIS encoding, introduced in Cubism Editor {@code 5.2.00}. Requesting {@code SHIFT_JIS}
     * on older Cubism Editor versions fails with
     * {@link EditorCommandResult.Status#UNSUPPORTED_VERSION}.
     */
    SHIFT_JIS("Shift_JIS", Charset.forName("Shift_JIS"), ReviewedVersions.since("5.2.00"));

    private final String charsetName;
    private final Charset charset;
    private final Set<String> supportedVersions;

    EditorCsvEncoding(
            final String charsetName, final Charset charset, final Set<String> supportedVersions) {
        this.charsetName = charsetName;
        this.charset = charset;
        this.supportedVersions = supportedVersions;
    }

    /**
     * Returns the canonical Cubism CSV charset name ({@code "UTF-8"} or {@code "Shift_JIS"}).
     *
     * @return the charset name
     */
    public String charsetName() {
        return charsetName;
    }

    /**
     * Returns the Java {@link Charset} for reading and writing CSV files.
     *
     * @return the charset
     */
    public Charset charset() {
        return charset;
    }

    /**
     * Returns the reviewed Cubism Editor versions that natively support this CSV encoding.
     *
     * @return the supported Cubism version set
     */
    public Set<String> supportedVersions() {
        return supportedVersions;
    }

    /**
     * Reports whether this CSV encoding is natively supported on {@code cubismVersion}.
     *
     * @param cubismVersion a Cubism Editor version string (for example {@code "5.3.05"})
     * @return {@code true} when supported on {@code cubismVersion}
     */
    public boolean supports(final String cubismVersion) {
        return supportedVersions.contains(Objects.requireNonNull(cubismVersion, "cubismVersion"));
    }
}
