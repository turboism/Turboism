package dev.turboism.adapter.cubism.command.export;

import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import dev.turboism.ui.host.EdtDispatch;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Coordinates embedded model export (SDK loose bundles and NIZIMA 3-ZIP archives) with a single
 * short EDT host snapshot followed by off-EDT MOC export orchestration, PNG encoding, and I/O.
 */
public final class EmbeddedModelExportOrchestrator {

    /** Diagnostic label for the EDT host snapshot dispatch. */
    public static final String HOST_SNAPSHOT_LABEL = "Cubism embedded model export host snapshot";

    /**
     * Immutable host-thread snapshot captured before releasing the Swing EDT for off-EDT export.
     *
     * @param source active native model source
     * @param currentModel active native model instance
     * @param documentId resolved document identifier for SDK loose bundle exports, or {@code null} for NIZIMA
     */
    public record HostSnapshot(Object source, Object currentModel, String documentId) {}

    /**
     * Resolved SDK loose bundle layout descriptors derived from a {@link CubismMocExport}.
     *
     * @param texturePaths relative texture output paths
     * @param companionJsonFiles companion JSON relative paths mapped to JSON contents
     */
    public record SdkLayout(List<String> texturePaths, Map<String, String> companionJsonFiles) {}

    private EmbeddedModelExportOrchestrator() {}

    /**
     * Captures the host snapshot on the Swing EDT via {@link EdtDispatch#call} and then runs MOC
     * export, PNG encoding, and bundle/ZIP writing on the calling thread.
     *
     * @param bundleRoot target export directory
     * @param requestedFile requested {@code .moc3} target path
     * @param mocFileName requested {@code .moc3} file name
     * @param settings resolved MOC export settings
     * @param snapshotCapture host-thread snapshot supplier
     * @param mocExporter MOC exporter taking the captured snapshot and optional effective MOC file name
     * @param nizimaLayoutFactory layout factory for NIZIMA 3-ZIP exports
     * @param sdkLayoutFactory layout factory for SDK loose bundle exports
     * @param pathResolver relative bundle path resolver
     * @param writeAdmitter output path admission predicate
     * @param textureEncoder PNG texture encoder
     * @return export write outcome
     */
    public static NizimaThreeBundleZipExporter.Outcome execute(
            final Path bundleRoot,
            final Path requestedFile,
            final String mocFileName,
            final CubismMocExportSettings settings,
            final Supplier<HostSnapshot> snapshotCapture,
            final BiFunction<HostSnapshot, String, CubismMocExport> mocExporter,
            final Function<CubismMocExport, NizimaThreeBundleZipExporter.NizimaLayout> nizimaLayoutFactory,
            final BiFunction<String, CubismMocExport, SdkLayout> sdkLayoutFactory,
            final BiFunction<Path, String, Path> pathResolver,
            final Predicate<Path> writeAdmitter,
            final NizimaThreeBundleZipExporter.TexturePngEncoder textureEncoder) {
        final boolean isNizima = settings.exportType().orElse(CubismMocExportType.SDK) == CubismMocExportType.NIZIMA;
        final HostSnapshot hostSnapshot = EdtDispatch.call(HOST_SNAPSHOT_LABEL, snapshotCapture::get);
        if (hostSnapshot == null) {
            return NizimaThreeBundleZipExporter.Outcome.INVALID_STATE;
        }
        if (isNizima) {
            return NizimaThreeBundleZipExporter.writeNizimaExport(
                    bundleRoot,
                    () -> mocExporter.apply(hostSnapshot, null),
                    nizimaLayoutFactory,
                    pathResolver,
                    writeAdmitter,
                    textureEncoder);
        }
        final Path effectiveMocPath = RuntimeModelExportHooks.resolveEffectivePath(requestedFile);
        final String effectiveMocFileName = RuntimeModelExportHooks.effectiveFileName(effectiveMocPath, mocFileName);
        final CubismMocExport export = mocExporter.apply(hostSnapshot, effectiveMocFileName);
        final SdkLayout layout = sdkLayoutFactory.apply(effectiveMocFileName, export);
        return NizimaThreeBundleZipExporter.writeSdkLooseBundle(
                bundleRoot,
                hostSnapshot.documentId(),
                requestedFile,
                effectiveMocPath,
                export,
                layout.texturePaths(),
                layout.companionJsonFiles(),
                pathResolver,
                writeAdmitter,
                textureEncoder);
    }
}
