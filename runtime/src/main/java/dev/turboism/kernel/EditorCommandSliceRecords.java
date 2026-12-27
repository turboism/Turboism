package dev.turboism.kernel;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable bundle of optional verification record paths for the four domain-scoped
 * parameterized editor-command slices: modeling, animation, export, and extended.
 *
 * <p>Bundling these four optional paths into one typed value avoids appending more
 * positional arguments to {@link KernelRuntime#start} and {@link KernelStartupSequence#start}.</p>
 *
 * @param modeling optional verification record for {@code editor-command-modeling}
 * @param animation optional verification record for {@code editor-command-animation}
 * @param export optional verification record for {@code editor-command-export}
 * @param extended optional verification record for {@code editor-command-extended}
 */
public record EditorCommandSliceRecords(
        Optional<Path> modeling, Optional<Path> animation, Optional<Path> export, Optional<Path> extended) {

    private static final EditorCommandSliceRecords EMPTY =
            new EditorCommandSliceRecords(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

    /**
     * Validates that none of the optional record-path holders are {@code null}.
     *
     * @param modeling optional verification record for {@code editor-command-modeling}
     * @param animation optional verification record for {@code editor-command-animation}
     * @param export optional verification record for {@code editor-command-export}
     * @param extended optional verification record for {@code editor-command-extended}
     */
    public EditorCommandSliceRecords {
        modeling = Objects.requireNonNull(modeling, "modeling");
        animation = Objects.requireNonNull(animation, "animation");
        export = Objects.requireNonNull(export, "export");
        extended = Objects.requireNonNull(extended, "extended");
    }

    /**
     * Returns an empty bundle with all four domain command slices absent.
     *
     * @return empty command-slice record bundle
     */
    public static EditorCommandSliceRecords empty() {
        return EMPTY;
    }

    /**
     * Creates a bundle from four nullable verification record paths.
     *
     * @param modeling nullable verification record path for {@code editor-command-modeling}
     * @param animation nullable verification record path for {@code editor-command-animation}
     * @param export nullable verification record path for {@code editor-command-export}
     * @param extended nullable verification record path for {@code editor-command-extended}
     * @return immutable command-slice record bundle
     */
    public static EditorCommandSliceRecords ofNullable(
            final Path modeling, final Path animation, final Path export, final Path extended) {
        return new EditorCommandSliceRecords(
                Optional.ofNullable(modeling),
                Optional.ofNullable(animation),
                Optional.ofNullable(export),
                Optional.ofNullable(extended));
    }
}
