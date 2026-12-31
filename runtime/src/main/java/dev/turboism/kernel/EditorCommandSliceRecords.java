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
 * @param shapeCopyPaste optional verification record for {@code shape-copy-paste}
 * @param canvasOverlay optional verification record for {@code ui-canvas-overlay}
 * @param deformBrush optional verification record for {@code deform-brush}
 * @param tempSnapshot optional verification record for {@code temp-snapshot}
 */
public record EditorCommandSliceRecords(
        Optional<Path> modeling,
        Optional<Path> animation,
        Optional<Path> export,
        Optional<Path> extended,
        Optional<Path> shapeCopyPaste,
        Optional<Path> canvasOverlay,
        Optional<Path> deformBrush,
        Optional<Path> tempSnapshot) {

    private static final EditorCommandSliceRecords EMPTY = new EditorCommandSliceRecords(
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());

    /**
     * Compatibility constructor for callers supplying only the four domain command slices.
     *
     * @param modeling optional verification record for {@code editor-command-modeling}
     * @param animation optional verification record for {@code editor-command-animation}
     * @param export optional verification record for {@code editor-command-export}
     * @param extended optional verification record for {@code editor-command-extended}
     */
    public EditorCommandSliceRecords(
            final Optional<Path> modeling,
            final Optional<Path> animation,
            final Optional<Path> export,
            final Optional<Path> extended) {
        this(
                modeling,
                animation,
                export,
                extended,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Compatibility constructor for callers supplying the command slices and shape copy/paste.
     *
     * @param modeling optional verification record for {@code editor-command-modeling}
     * @param animation optional verification record for {@code editor-command-animation}
     * @param export optional verification record for {@code editor-command-export}
     * @param extended optional verification record for {@code editor-command-extended}
     * @param shapeCopyPaste optional verification record for {@code shape-copy-paste}
     */
    public EditorCommandSliceRecords(
            final Optional<Path> modeling,
            final Optional<Path> animation,
            final Optional<Path> export,
            final Optional<Path> extended,
            final Optional<Path> shapeCopyPaste) {
        this(
                modeling,
                animation,
                export,
                extended,
                shapeCopyPaste,
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Compatibility constructor for callers supplying the command slices, shape copy/paste, and canvas overlay.
     *
     * @param modeling optional verification record for {@code editor-command-modeling}
     * @param animation optional verification record for {@code editor-command-animation}
     * @param export optional verification record for {@code editor-command-export}
     * @param extended optional verification record for {@code editor-command-extended}
     * @param shapeCopyPaste optional verification record for {@code shape-copy-paste}
     * @param canvasOverlay optional verification record for {@code ui-canvas-overlay}
     */
    public EditorCommandSliceRecords(
            final Optional<Path> modeling,
            final Optional<Path> animation,
            final Optional<Path> export,
            final Optional<Path> extended,
            final Optional<Path> shapeCopyPaste,
            final Optional<Path> canvasOverlay) {
        this(modeling, animation, export, extended, shapeCopyPaste, canvasOverlay, Optional.empty(), Optional.empty());
    }

    /**
     * Compatibility constructor for callers supplying the command slices, shape copy/paste, canvas overlay, and deform brush.
     *
     * @param modeling optional verification record for {@code editor-command-modeling}
     * @param animation optional verification record for {@code editor-command-animation}
     * @param export optional verification record for {@code editor-command-export}
     * @param extended optional verification record for {@code editor-command-extended}
     * @param shapeCopyPaste optional verification record for {@code shape-copy-paste}
     * @param canvasOverlay optional verification record for {@code ui-canvas-overlay}
     * @param deformBrush optional verification record for {@code deform-brush}
     */
    public EditorCommandSliceRecords(
            final Optional<Path> modeling,
            final Optional<Path> animation,
            final Optional<Path> export,
            final Optional<Path> extended,
            final Optional<Path> shapeCopyPaste,
            final Optional<Path> canvasOverlay,
            final Optional<Path> deformBrush) {
        this(modeling, animation, export, extended, shapeCopyPaste, canvasOverlay, deformBrush, Optional.empty());
    }

    /**
     * Validates that none of the optional record-path holders are {@code null}.
     *
     * @param modeling optional verification record for {@code editor-command-modeling}
     * @param animation optional verification record for {@code editor-command-animation}
     * @param export optional verification record for {@code editor-command-export}
     * @param extended optional verification record for {@code editor-command-extended}
     * @param shapeCopyPaste optional verification record for {@code shape-copy-paste}
     * @param canvasOverlay optional verification record for {@code ui-canvas-overlay}
     * @param deformBrush optional verification record for {@code deform-brush}
     * @param tempSnapshot optional verification record for {@code temp-snapshot}
     */
    public EditorCommandSliceRecords {
        modeling = Objects.requireNonNull(modeling, "modeling");
        animation = Objects.requireNonNull(animation, "animation");
        export = Objects.requireNonNull(export, "export");
        extended = Objects.requireNonNull(extended, "extended");
        shapeCopyPaste = Objects.requireNonNull(shapeCopyPaste, "shapeCopyPaste");
        canvasOverlay = Objects.requireNonNull(canvasOverlay, "canvasOverlay");
        deformBrush = Objects.requireNonNull(deformBrush, "deformBrush");
        tempSnapshot = Objects.requireNonNull(tempSnapshot, "tempSnapshot");
    }

    /**
     * Returns an empty bundle with all optional slices absent.
     *
     * @return empty command-slice record bundle
     */
    public static EditorCommandSliceRecords empty() {
        return EMPTY;
    }

    /**
     * Creates a bundle from four nullable verification record paths.
     *
     * @param modeling nullable verification record for {@code editor-command-modeling}
     * @param animation nullable verification record for {@code editor-command-animation}
     * @param export nullable verification record for {@code editor-command-export}
     * @param extended nullable verification record for {@code editor-command-extended}
     * @return command-slice record bundle
     */
    public static EditorCommandSliceRecords ofNullable(
            final Path modeling, final Path animation, final Path export, final Path extended) {
        return ofNullable(modeling, animation, export, extended, null);
    }

    /**
     * Creates a bundle from five nullable verification record paths.
     *
     * @param modeling nullable verification record for {@code editor-command-modeling}
     * @param animation nullable verification record for {@code editor-command-animation}
     * @param export nullable verification record for {@code editor-command-export}
     * @param extended nullable verification record for {@code editor-command-extended}
     * @param shapeCopyPaste nullable verification record for {@code shape-copy-paste}
     * @return command-slice record bundle
     */
    public static EditorCommandSliceRecords ofNullable(
            final Path modeling,
            final Path animation,
            final Path export,
            final Path extended,
            final Path shapeCopyPaste) {
        return ofNullable(modeling, animation, export, extended, shapeCopyPaste, null);
    }

    /**
     * Creates a bundle from six nullable verification record paths.
     *
     * @param modeling nullable verification record for {@code editor-command-modeling}
     * @param animation nullable verification record for {@code editor-command-animation}
     * @param export nullable verification record for {@code editor-command-export}
     * @param extended nullable verification record for {@code editor-command-extended}
     * @param shapeCopyPaste nullable verification record for {@code shape-copy-paste}
     * @param canvasOverlay nullable verification record for {@code ui-canvas-overlay}
     * @return command-slice record bundle
     */
    public static EditorCommandSliceRecords ofNullable(
            final Path modeling,
            final Path animation,
            final Path export,
            final Path extended,
            final Path shapeCopyPaste,
            final Path canvasOverlay) {
        return ofNullable(modeling, animation, export, extended, shapeCopyPaste, canvasOverlay, null);
    }

    /**
     * Creates a bundle from seven nullable verification record paths.
     *
     * @param modeling nullable verification record for {@code editor-command-modeling}
     * @param animation nullable verification record for {@code editor-command-animation}
     * @param export nullable verification record for {@code editor-command-export}
     * @param extended nullable verification record for {@code editor-command-extended}
     * @param shapeCopyPaste nullable verification record for {@code shape-copy-paste}
     * @param canvasOverlay nullable verification record for {@code ui-canvas-overlay}
     * @param deformBrush nullable verification record for {@code deform-brush}
     * @return command-slice record bundle
     */
    public static EditorCommandSliceRecords ofNullable(
            final Path modeling,
            final Path animation,
            final Path export,
            final Path extended,
            final Path shapeCopyPaste,
            final Path canvasOverlay,
            final Path deformBrush) {
        return ofNullable(modeling, animation, export, extended, shapeCopyPaste, canvasOverlay, deformBrush, null);
    }

    /**
     * Creates a bundle from eight nullable verification record paths.
     *
     * @param modeling nullable verification record for {@code editor-command-modeling}
     * @param animation nullable verification record for {@code editor-command-animation}
     * @param export nullable verification record for {@code editor-command-export}
     * @param extended nullable verification record for {@code editor-command-extended}
     * @param shapeCopyPaste nullable verification record for {@code shape-copy-paste}
     * @param canvasOverlay nullable verification record for {@code ui-canvas-overlay}
     * @param deformBrush nullable verification record for {@code deform-brush}
     * @param tempSnapshot nullable verification record for {@code temp-snapshot}
     * @return command-slice record bundle
     */
    public static EditorCommandSliceRecords ofNullable(
            final Path modeling,
            final Path animation,
            final Path export,
            final Path extended,
            final Path shapeCopyPaste,
            final Path canvasOverlay,
            final Path deformBrush,
            final Path tempSnapshot) {
        return new EditorCommandSliceRecords(
                Optional.ofNullable(modeling),
                Optional.ofNullable(animation),
                Optional.ofNullable(export),
                Optional.ofNullable(extended),
                Optional.ofNullable(shapeCopyPaste),
                Optional.ofNullable(canvasOverlay),
                Optional.ofNullable(deformBrush),
                Optional.ofNullable(tempSnapshot));
    }
}
