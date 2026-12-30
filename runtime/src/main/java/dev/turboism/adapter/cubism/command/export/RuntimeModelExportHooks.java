package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.DocumentArchiveExportVetoedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/**
 * Runtime-owned callback registry decoupling embedded runtime model export ({@code .moc3} /
 * Form A {@code .tmoc3}) from the document archive subsystem.
 */
public final class RuntimeModelExportHooks {

    private static final AtomicReference<Hook> ACTIVE = new AtomicReference<>();

    private RuntimeModelExportHooks() {}

    /**
     * Registers the active runtime model export hook.
     *
     * @param hook export hook, or {@code null} to fall back to raw {@code .moc3} writes
     */
    public static void set(final Hook hook) {
        ACTIVE.set(hook);
    }

    /**
     * Clears the active runtime model export hook only if {@code expectedHook} is still installed,
     * preventing a stale session close from clearing a newer session's hook.
     *
     * @param expectedHook hook instance expected to be currently installed
     * @return {@code true} if the hook matched and was cleared
     */
    public static boolean clear(final Hook expectedHook) {
        return ACTIVE.compareAndSet(Objects.requireNonNull(expectedHook, "expectedHook"), null);
    }

    /**
     * Returns the currently active runtime model export hook, or {@code null} if none is set.
     *
     * @return active export hook, or {@code null}
     */
    public static Hook active() {
        return ACTIVE.get();
    }

    /**
     * Resolves the effective output path for a requested runtime model export path using the
     * active hook, or returns {@code requestedPath} unchanged when no hook is registered.
     *
     * @param requestedPath requested {@code .moc3} output path
     * @return effective output path
     */
    public static Path resolveEffectivePath(final Path requestedPath) {
        final Hook hook = ACTIVE.get();
        return hook == null ? requestedPath : hook.resolveTargetSavePath(requestedPath);
    }

    /**
     * Returns the file name component of {@code effectivePath}, falling back to {@code fallback}.
     *
     * @param effectivePath effective output path
     * @param fallback fallback file name when {@code effectivePath} has no file name component
     * @return effective file name
     */
    public static String effectiveFileName(final Path effectivePath, final String fallback) {
        final Path fileName = effectivePath == null ? null : effectivePath.getFileName();
        return fileName == null ? fallback : fileName.toString();
    }

    /**
     * Returns {@code true} when {@code primaryPath} and every path in {@code companionPaths} pass
     * {@code writeAdmitter}.
     *
     * @param primaryPath primary {@code .moc3}/{@code .tmoc3} output path
     * @param companionPaths companion texture/JSON output paths
     * @param writeAdmitter admission predicate for each output path
     * @return {@code true} if all output paths are admitted
     */
    public static boolean allAdmitted(
            final Path primaryPath, final Collection<Path> companionPaths, final Predicate<Path> writeAdmitter) {
        if (!writeAdmitter.test(primaryPath)) {
            return false;
        }
        for (Path outputPath : companionPaths) {
            if (!writeAdmitter.test(outputPath)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes the exported {@code .moc3} (or Form A {@code .tmoc3}) payload via the active hook, or
     * writes raw bytes directly to {@code effectiveMocPath} when no hook is set, followed by all
     * companion bundle files.
     *
     * @param documentId active document identifier
     * @param requestedMoc3Path requested {@code .moc3} output path
     * @param effectiveMocPath resolved effective output path
     * @param moc3Payload raw {@code .moc3} bytes
     * @param companionOutputs companion output files to write
     * @param writeAdmitter admission predicate re-checked before each companion write
     * @return {@code true} if all files were written, or {@code false} if a companion write was
     *     rejected
     * @throws IOException when writing fails
     */
    public static boolean writeExportBundle(
            final String documentId,
            final Path requestedMoc3Path,
            final Path effectiveMocPath,
            final byte[] moc3Payload,
            final Map<Path, byte[]> companionOutputs,
            final Predicate<Path> writeAdmitter)
            throws IOException {
        final Hook hook = ACTIVE.get();
        if (hook != null) {
            try {
                if (hook.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload) == null) {
                    return false;
                }
            } catch (DocumentArchiveExportVetoedException vetoed) {
                return false;
            }
        } else {
            final AtomicReference<IOException> ioFailure = new AtomicReference<>();
            DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        try {
                            final Path parent = effectiveMocPath.getParent();
                            if (parent != null && !Files.exists(parent)) {
                                Files.createDirectories(parent);
                            }
                            Files.write(effectiveMocPath, moc3Payload);
                            return Boolean.TRUE;
                        } catch (IOException error) {
                            ioFailure.set(error);
                            return Boolean.FALSE;
                        }
                    },
                    Boolean::booleanValue);
            if (ioFailure.get() != null) {
                throw ioFailure.get();
            }
        }
        for (Map.Entry<Path, byte[]> entry : companionOutputs.entrySet()) {
            final Path outputPath = entry.getKey();
            final Path parent = outputPath.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            if (!writeAdmitter.test(outputPath)) {
                return false;
            }
            Files.write(outputPath, entry.getValue());
        }
        return true;
    }

    /** Callback contract for resolving and writing exported runtime model payloads. */
    public interface Hook {

        /**
         * Resolves the effective output path for a requested runtime model export path.
         *
         * @param requestedPath requested {@code .moc3} output path
         * @return effective output path
         */
        Path resolveTargetSavePath(Path requestedPath);

        /**
         * Writes the exported runtime model payload (raw {@code .moc3} or Form A {@code .tmoc3}).
         *
         * @param documentId active document identifier
         * @param requestedMoc3Path requested {@code .moc3} output path
         * @param moc3Payload raw {@code .moc3} bytes
         * @return actual output path written, or {@code null} when cancelled
         * @throws DocumentArchiveExportVetoedException when export is vetoed by a {@code BeforeVeto} subscriber
         * @throws IOException when writing fails
         */
        Path exportRuntimeModel(String documentId, Path requestedMoc3Path, byte[] moc3Payload) throws IOException;
    }
}
