package dev.turboism.adapter.cubism.command.export;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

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
     * Returns the currently active runtime model export hook, or {@code null} if none is set.
     *
     * @return active export hook, or {@code null}
     */
    public static Hook active() {
        return ACTIVE.get();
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
         * @return actual output path written
         * @throws IOException when writing fails
         */
        Path exportRuntimeModel(String documentId, Path requestedMoc3Path, byte[] moc3Payload) throws IOException;
    }
}
