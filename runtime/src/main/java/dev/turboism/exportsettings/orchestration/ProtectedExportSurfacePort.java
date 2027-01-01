package dev.turboism.exportsettings.orchestration;

import dev.turboism.exportsettings.watermark.ProtectedExportTexturePage;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Narrow host port for native export dialog/driver invocation, destination resolution,
 * programmatic MOC3 export, and native file-handle release during protected export.
 */
public interface ProtectedExportSurfacePort {

    // ------------------------------------------------------------------
    // Export dialog identity + native re-drive
    // ------------------------------------------------------------------

    /**
     * Whether the object is the export settings dialog owner.
     *
     * @param owner the owner
     * @return {@code true} if is export dialog
     */
    boolean isExportDialog(Object owner);

    /**
     * The model source bound into the export settings dialog instance.
     *
     * @param dialogOwner the dialog owner
     * @return the dialog model source
     */
    Object dialogModelSource(Object dialogOwner);

    /**
     * The {@code appCtrlImpl/al} export driver singleton.
     *
     * @return the export driver
     */
    Object exportDriver();

    /**
     * Re-drives the native export entry {@code al.a(CModelSource, CFrame, Function2)}.
     *
     * @param driver the driver from {@link #exportDriver()}
     * @param modelSource bound copy's model source
     * @param frame parent frame or {@code null} for the native fallback
     * @param completionCallback proxy from {@link #newExportCompletionProxy(BiConsumer)}
     */
    void invokeNativeExport(Object driver, Object modelSource, Object frame, Object completionCallback);

    /**
     * Builds a host-classloader {@code kotlin.jvm.functions.Function2} proxy receiving the
     * staged output file and the generated absolute-path list.
     *
     * @param callback the callback
     * @return the new export completion proxy
     */
    Object newExportCompletionProxy(BiConsumer<File, List<String>> callback);

    /**
     * Resolves the destination {@code .moc3} file for a protected export session without
     * opening a native modal export dialog or file chooser redirection.
     *
     * @param sourceFile the source file
     * @return the resolved export destination
     */
    default File resolveExportDestination(final File sourceFile) {
        final String name = sourceFile.getName();
        final String stem = name.endsWith(".cmo3") ? name.substring(0, name.length() - 5) : name;
        return new File(sourceFile.getParentFile(), stem + ".moc3");
    }

    /**
     * Extracts the bound copy's model source programmatically through {@code EditorMocExportAccess}
     * into an in-memory {@link CubismMocExport} payload without writing any files or encoding PNGs.
     *
     * <p>The default implementation returns {@code null} so legacy test doubles that only implement
     * {@link #exportMocBundleProgrammatically} continue to work without modification.</p>
     *
     * @param modelSource the bound copy's model source object
     * @param modelInstance the bound copy's live model instance object
     * @param modelStem the base model file stem used for sidecar naming
     * @return the in-memory export payload, or {@code null} if this host implementation only
     *     supports {@link #exportMocBundleProgrammatically}
     * @throws IOException if in-memory extraction fails
     */
    default CubismMocExport exportMocInMemoryProgrammatically(
            final Object modelSource, final Object modelInstance, final String modelStem) throws IOException {
        return null;
    }

    /**
     * Extracts the bound copy's model source programmatically while binding {@code FileReferences.Moc}
     * to {@code mocFileName}.
     *
     * @param modelSource the bound copy's model source object
     * @param modelInstance the bound copy's live model instance object
     * @param modelStem the base model file stem used for sidecar naming
     * @param mocFileName the target {@code .moc3} leaf filename to bind in {@code FileReferences.Moc}
     * @return the in-memory export payload, or {@code null} if this host implementation only
     *     supports {@link #exportMocBundleProgrammatically}
     * @throws IOException if in-memory extraction fails
     */
    default CubismMocExport exportMocInMemoryProgrammatically(
            final Object modelSource, final Object modelInstance, final String modelStem, final String mocFileName)
            throws IOException {
        return exportMocInMemoryProgrammatically(modelSource, modelInstance, modelStem);
    }

    /**
     * Exports the bound copy's model source programmatically through {@code EditorMocExportAccess}
     * into {@code stagedMocFile}'s parent directory, writing {@code .moc3}, texture PNGs,
     * {@code .model3.json}, and optional {@code .physics3.json}/{@code .pose3.json}/{@code .cdi3.json}
     * without opening any EDT modal dialog or file chooser redirection.
     *
     * @return immutable list of absolute paths of all written staged files
     * @param modelSource the model source
     * @param modelInstance the model instance
     * @param stagedMocFile the staged moc file
     * @throws java.io.IOException if an error occurs
     */
    List<String> exportMocBundleProgrammatically(Object modelSource, Object modelInstance, File stagedMocFile)
            throws IOException;

    // ------------------------------------------------------------------
    // Native file-cache force release (disposable copy cleanup)
    // ------------------------------------------------------------------

    /**
     * Force-releases the native file-cache handle for the given file so the disposable
     * copy can be deleted even if the host still pins its loader.
     *
     * @return {@code true} when no handle remains for the file afterwards
     * @param file the file
     */
    boolean releaseFileHandleFor(File file);

    /**
     * Diagnostic snapshot of the file-cache entries pinned to {@code file}:
     * {@code loader=<loader-class>|listeners=<n>} per matching handle.
     *
     * @param file the file
     * @return the file handle diagnostics
     */
    List<String> fileHandleDiagnostics(File file);

    /**
     * Staged non-PNG artifact paths paired with deferred in-memory ARGB texture pages.
     *
     * @param stagedPaths normalized paths of all staged files (including deferred PNG paths)
     * @param texturePages in-memory ARGB texture pages deferred for hardening and parallel encoding
     */
    record StagedMocBundle(List<String> stagedPaths, List<ProtectedExportTexturePage> texturePages) {}

    /**
     * Derives the canonical model stem from a staged {@code .moc3} file name.
     *
     * @param stagedMocFile staged {@code .moc3} file path
     * @return model base stem without {@code .moc3} extension
     */
    default String modelStemFromMocFile(final File stagedMocFile) {
        final String name = stagedMocFile.getName();
        return name.endsWith(".moc3") && name.length() > ".moc3".length()
                ? name.substring(0, name.length() - ".moc3".length())
                : name;
    }

    /**
     * Materializes {@code .moc3} and companion JSON sidecars from an in-memory export into
     * {@code stagedMocFile}'s directory while keeping texture pages in memory as dirty
     * {@link ProtectedExportTexturePage} buffers.
     *
     * @param export in-memory MOC3 export payload
     * @param stagedMocFile target staged {@code .moc3} file
     * @return staged file paths and deferred texture pages
     * @throws IOException if writing the staged files fails
     */
    default StagedMocBundle stageInMemoryExport(final CubismMocExport export, final File stagedMocFile)
            throws IOException {
        throw new UnsupportedOperationException("In-memory MOC3 export staging is not supported by this host port.");
    }
}
