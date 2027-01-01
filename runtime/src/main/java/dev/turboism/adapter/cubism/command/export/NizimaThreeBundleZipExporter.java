package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.DocumentArchiveExportVetoedException;
import dev.turboism.core.io.AtomicMoves;
import dev.turboism.core.io.TempFiles;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Deterministic, atomic ZIP exporter for NIZIMA three-bundle embedded model exports ({@code export.zip},
 * {@code preview.zip}, and {@code original.zip}) and shared embedded model export bundle helpers.
 */
public final class NizimaThreeBundleZipExporter {

    private static final int ZIP_BUFFER_BYTES = 64 * 1024;
    private static final String TEMP_ZIP_PREFIX = ".turboism-nizima-";
    private static final String TEMP_ZIP_SUFFIX = ".zip";
    private static final FileTime DETERMINISTIC_ZIP_TIME = FileTime.fromMillis(0L);
    private static final Set<String> PRECOMPRESSED_ZIP_EXTENSIONS = Set.of(".cmo3", ".png", ".zip");

    /** Result outcome for an embedded model bundle export write attempt. */
    public enum Outcome {
        /** All target outputs were written and committed. */
        EXECUTED,
        /** One or more target paths were rejected by the write admitter or vetoed. */
        REJECTED,
        /** The active document is not in a valid state for export (for example, unsaved {@code .cmo3}). */
        INVALID_STATE,
        /** An I/O or bundle assembly error prevented export completion. */
        FAILED
    }

    /**
     * Resolved layout descriptor for the three NIZIMA ZIP bundles.
     *
     * @param exportZipName filename for the main export ZIP
     * @param previewZipName filename for the preview ZIP
     * @param originalZipName filename for the original {@code .cmo3} ZIP
     * @param mainMocFileName {@code .moc3} entry name inside {@code export.zip}
     * @param mainTexturePaths texture entry paths inside {@code export.zip}
     * @param mainCompanions companion JSON entries inside {@code export.zip}
     * @param previewMocFileName {@code .moc3} entry name inside {@code preview.zip}
     * @param previewTexturePaths texture entry paths inside {@code preview.zip}
     * @param previewCompanions companion JSON entries inside {@code preview.zip}
     * @param originalCmo3EntryName source {@code .cmo3} entry name inside {@code original.zip}
     */
    public record NizimaLayout(
            String exportZipName,
            String previewZipName,
            String originalZipName,
            String mainMocFileName,
            List<String> mainTexturePaths,
            Map<String, String> mainCompanions,
            String previewMocFileName,
            List<String> previewTexturePaths,
            Map<String, String> previewCompanions,
            String originalCmo3EntryName) {}

    /** Strategy for moving a staged temporary ZIP archive to its final target path. */
    @FunctionalInterface
    public interface AtomicFileMover {
        /**
         * Moves {@code source} to {@code target}.
         *
         * @param source staged temporary file path
         * @param target final target file path
         * @throws IOException when the move fails
         */
        void move(Path source, Path target) throws IOException;
    }

    /** Strategy for encoding export textures to PNG byte arrays. */
    @FunctionalInterface
    public interface TexturePngEncoder {
        /**
         * Encodes the supplied textures into PNG byte arrays in index order.
         *
         * @param textures export textures to encode
         * @return PNG byte arrays aligned with {@code textures}
         * @throws IOException when PNG encoding fails
         */
        byte[][] encode(List<CubismExportTexture> textures) throws IOException;
    }

    /** Default mover delegating to {@link AtomicMoves} with non-atomic fallback and overwrite replacement. */
    public static final AtomicFileMover DEFAULT_ATOMIC_MOVER = (source, target) -> AtomicMoves.move(
            source, target, AtomicMoves.Atomicity.FALLBACK_NON_ATOMIC, AtomicMoves.ExistingTarget.REPLACE_EXISTING);

    private NizimaThreeBundleZipExporter() {}

    /**
     * Builds default {@link CubismMocExportSettings} when no explicit command options were supplied.
     *
     * @param extendEdge whether edge extension is supported
     * @param includeDisplayInfo whether {@code .cdi3.json} export is supported
     * @param includeModelJson whether {@code .model3.json} export is supported
     * @param includePhysicsJson whether {@code .physics3.json} export is supported
     * @return default embedded model export settings
     */
    public static CubismMocExportSettings defaultSettings(
            final boolean extendEdge,
            final boolean includeDisplayInfo,
            final boolean includeModelJson,
            final boolean includePhysicsJson) {
        return new CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                extendEdge,
                includeDisplayInfo,
                Optional.empty(),
                includeModelJson,
                includePhysicsJson);
    }

    /**
     * Encodes textures, builds companion outputs, validates admission, and writes an SDK loose-file
     * embedded model bundle via {@link RuntimeModelExportHooks}.
     *
     * @param bundleRoot authorized output directory
     * @param documentId active document identifier
     * @param requestedMocPath requested {@code .moc3} output path
     * @param effectiveMocPath resolved effective {@code .moc3}/{@code .tmoc3} output path
     * @param export exported model payload
     * @param textureRelPaths relative texture paths for each texture in {@code export.textures()}
     * @param companionJsonFiles relative companion JSON paths to UTF-8 contents
     * @param pathResolver resolver converting {@code (bundleRoot, relativePath)} to a target {@link Path}
     * @param writeAdmitter admission predicate for each output path
     * @param textureEncoder PNG encoder for export textures
     * @return export write outcome
     */
    public static Outcome writeSdkLooseBundle(
            final Path bundleRoot,
            final String documentId,
            final Path requestedMocPath,
            final Path effectiveMocPath,
            final CubismMocExport export,
            final List<String> textureRelPaths,
            final Map<String, String> companionJsonFiles,
            final BiFunction<Path, String, Path> pathResolver,
            final Predicate<Path> writeAdmitter,
            final TexturePngEncoder textureEncoder) {
        final Map<Path, byte[]> companionOutputs = new LinkedHashMap<>();
        final List<CubismExportTexture> textures = export.textures();
        try {
            final byte[][] encodedTextures = textureEncoder.encode(textures);
            for (int i = 0; i < textures.size(); i++) {
                companionOutputs.put(pathResolver.apply(bundleRoot, textureRelPaths.get(i)), encodedTextures[i]);
            }
        } catch (IOException failure) {
            return Outcome.FAILED;
        }
        companionJsonFiles.forEach((rel, json) ->
                companionOutputs.put(pathResolver.apply(bundleRoot, rel), json.getBytes(StandardCharsets.UTF_8)));
        if (!RuntimeModelExportHooks.allAdmitted(effectiveMocPath, companionOutputs.keySet(), writeAdmitter)) {
            return Outcome.REJECTED;
        }
        try {
            if (!RuntimeModelExportHooks.writeExportBundle(
                    documentId, requestedMocPath, effectiveMocPath, export.moc3(), companionOutputs, writeAdmitter)) {
                return Outcome.REJECTED;
            }
        } catch (DocumentArchiveExportVetoedException vetoed) {
            return Outcome.REJECTED;
        } catch (IOException failure) {
            return Outcome.FAILED;
        }
        return Outcome.EXECUTED;
    }

    /**
     * Runs the supplied NIZIMA export, resolves layout and target paths, pre-validates targets,
     * encodes main and preview textures, assembles ZIP entries, and atomically writes the three
     * NIZIMA ZIP bundles into {@code bundleRoot}.
     *
     * @param bundleRoot authorized output directory
     * @param exportSupplier supplier invoking the underlying NIZIMA MOC export
     * @param layoutFactory factory building the three-bundle layout from the exported payload
     * @param pathResolver resolver converting {@code (bundleRoot, relativePath)} to a target {@link Path}
     * @param writeAdmitter admission predicate for each target ZIP path
     * @param textureEncoder PNG encoder for export textures
     * @return export write outcome
     */
    public static Outcome writeNizimaExport(
            final Path bundleRoot,
            final Supplier<CubismMocExport> exportSupplier,
            final Function<CubismMocExport, NizimaLayout> layoutFactory,
            final BiFunction<Path, String, Path> pathResolver,
            final Predicate<Path> writeAdmitter,
            final TexturePngEncoder textureEncoder) {
        final CubismMocExport export;
        try {
            export = exportSupplier.get();
        } catch (IllegalStateException invalidState) {
            return Outcome.INVALID_STATE;
        } catch (UncheckedIOException | IllegalArgumentException failure) {
            return Outcome.FAILED;
        }
        final CubismMocExport.NizimaBundle bundle = export.nizimaBundle().orElse(null);
        if (bundle == null) {
            return Outcome.FAILED;
        }
        final NizimaLayout layout;
        try {
            layout = layoutFactory.apply(export);
        } catch (IllegalArgumentException invalidLayout) {
            return Outcome.FAILED;
        }
        final Path exportZipTarget = pathResolver.apply(bundleRoot, layout.exportZipName());
        final Path previewZipTarget = pathResolver.apply(bundleRoot, layout.previewZipName());
        final Path originalZipTarget = pathResolver.apply(bundleRoot, layout.originalZipName());
        if (!allTargetsAdmitted(exportZipTarget, previewZipTarget, originalZipTarget, writeAdmitter)) {
            return Outcome.REJECTED;
        }
        final byte[][] mainEncodedTextures;
        final byte[][] previewEncodedTextures;
        try {
            mainEncodedTextures = textureEncoder.encode(export.textures());
            previewEncodedTextures = bundle.previewTextures() == export.textures()
                    ? mainEncodedTextures
                    : textureEncoder.encode(bundle.previewTextures());
        } catch (IOException failure) {
            return Outcome.FAILED;
        }
        final Map<String, byte[]> exportZipEntries = buildInnerZipEntries(
                layout.mainMocFileName(),
                export.moc3(),
                layout.mainTexturePaths(),
                mainEncodedTextures,
                layout.mainCompanions());
        final Map<String, byte[]> previewZipEntries = buildInnerZipEntries(
                layout.previewMocFileName(),
                export.moc3(),
                layout.previewTexturePaths(),
                previewEncodedTextures,
                layout.previewCompanions());
        final Map<String, byte[]> originalZipEntries =
                Map.of(normalizeZipEntryName(layout.originalCmo3EntryName()), bundle.sourceCmo3Bytes());
        return writeThreeBundleZips(
                bundleRoot,
                exportZipTarget,
                previewZipTarget,
                originalZipTarget,
                exportZipEntries,
                previewZipEntries,
                originalZipEntries,
                writeAdmitter,
                DEFAULT_ATOMIC_MOVER);
    }

    /**
     * Stages deterministic {@code export.zip}, {@code preview.zip}, and {@code original.zip} archives in
     * {@code bundleRoot}, re-verifies admission, and atomically commits them inside
     * {@link DeferredSemanticLifecycleScope#enterIfPresent}.
     *
     * @param bundleRoot authorized output directory
     * @param exportZipTarget resolved {@code export.zip} target path
     * @param previewZipTarget resolved {@code preview.zip} target path
     * @param originalZipTarget resolved {@code original.zip} target path
     * @param exportZipEntries ZIP entry map for {@code export.zip}
     * @param previewZipEntries ZIP entry map for {@code preview.zip}
     * @param originalZipEntries ZIP entry map for {@code original.zip}
     * @param writeAdmitter admission predicate for each target ZIP path
     * @param mover file mover strategy used to commit each staged ZIP
     * @return export write outcome
     */
    public static Outcome writeThreeBundleZips(
            final Path bundleRoot,
            final Path exportZipTarget,
            final Path previewZipTarget,
            final Path originalZipTarget,
            final Map<String, byte[]> exportZipEntries,
            final Map<String, byte[]> previewZipEntries,
            final Map<String, byte[]> originalZipEntries,
            final Predicate<Path> writeAdmitter,
            final AtomicFileMover mover) {
        if (!allTargetsAdmitted(exportZipTarget, previewZipTarget, originalZipTarget, writeAdmitter)) {
            return Outcome.REJECTED;
        }
        try (TempFiles.Handle exportTemp = TempFiles.createIn(bundleRoot, TEMP_ZIP_PREFIX, TEMP_ZIP_SUFFIX);
                TempFiles.Handle previewTemp = TempFiles.createIn(bundleRoot, TEMP_ZIP_PREFIX, TEMP_ZIP_SUFFIX);
                TempFiles.Handle originalTemp = TempFiles.createIn(bundleRoot, TEMP_ZIP_PREFIX, TEMP_ZIP_SUFFIX)) {
            writeDeterministicZip(exportTemp.path(), exportZipEntries);
            writeDeterministicZip(previewTemp.path(), previewZipEntries);
            writeDeterministicZip(originalTemp.path(), originalZipEntries);
            if (!allTargetsAdmitted(exportZipTarget, previewZipTarget, originalZipTarget, writeAdmitter)) {
                return Outcome.REJECTED;
            }
            final AtomicReference<IOException> ioFailure = new AtomicReference<>();
            final boolean moved = DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        try {
                            mover.move(exportTemp.path(), exportZipTarget);
                            exportTemp.retain();
                            mover.move(previewTemp.path(), previewZipTarget);
                            previewTemp.retain();
                            mover.move(originalTemp.path(), originalZipTarget);
                            originalTemp.retain();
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
            if (!moved) {
                return Outcome.REJECTED;
            }
        } catch (DocumentArchiveExportVetoedException vetoed) {
            return Outcome.REJECTED;
        } catch (IOException failure) {
            return Outcome.FAILED;
        }
        return Outcome.EXECUTED;
    }

    private static boolean allTargetsAdmitted(
            final Path exportZipTarget,
            final Path previewZipTarget,
            final Path originalZipTarget,
            final Predicate<Path> writeAdmitter) {
        return writeAdmitter.test(exportZipTarget)
                && writeAdmitter.test(previewZipTarget)
                && writeAdmitter.test(originalZipTarget);
    }

    private static Map<String, byte[]> buildInnerZipEntries(
            final String mocFileName,
            final byte[] moc3Bytes,
            final List<String> texturePaths,
            final byte[][] encodedTextures,
            final Map<String, String> companionJsonFiles) {
        final Map<String, byte[]> entries = new TreeMap<>();
        entries.put(normalizeZipEntryName(mocFileName), moc3Bytes);
        for (int i = 0; i < texturePaths.size(); i++) {
            entries.put(normalizeZipEntryName(texturePaths.get(i)), encodedTextures[i]);
        }
        companionJsonFiles.forEach(
                (rel, json) -> entries.put(normalizeZipEntryName(rel), json.getBytes(StandardCharsets.UTF_8)));
        return entries;
    }

    private static String normalizeZipEntryName(final String entryName) {
        return entryName.replace('\\', '/');
    }

    private static void writeDeterministicZip(final Path targetZip, final Map<String, byte[]> entries)
            throws IOException {
        final Map<String, byte[]> sortedEntries = entries instanceof TreeMap ? entries : new TreeMap<>(entries);
        try (OutputStream fileOut = Files.newOutputStream(targetZip);
                BufferedOutputStream bufferedOut = new BufferedOutputStream(fileOut, ZIP_BUFFER_BYTES);
                ZipOutputStream zipOut = new ZipOutputStream(bufferedOut, StandardCharsets.UTF_8)) {
            zipOut.setLevel(Deflater.BEST_SPEED);
            for (Map.Entry<String, byte[]> item : sortedEntries.entrySet()) {
                final String entryName = normalizeZipEntryName(item.getKey());
                final byte[] payload = item.getValue();
                final ZipEntry entry = new ZipEntry(entryName);
                entry.setLastModifiedTime(DETERMINISTIC_ZIP_TIME);
                if (isPrecompressedExtension(entryName)) {
                    final CRC32 crc = new CRC32();
                    crc.update(payload);
                    entry.setMethod(ZipEntry.STORED);
                    entry.setSize(payload.length);
                    entry.setCompressedSize(payload.length);
                    entry.setCrc(crc.getValue());
                } else {
                    entry.setMethod(ZipEntry.DEFLATED);
                }
                zipOut.putNextEntry(entry);
                zipOut.write(payload);
                zipOut.closeEntry();
            }
        }
    }

    private static boolean isPrecompressedExtension(final String entryName) {
        final int lastDot = entryName.lastIndexOf('.');
        final int lastSlash = entryName.lastIndexOf('/');
        if (lastDot <= lastSlash) {
            return false;
        }
        final String ext = entryName.substring(lastDot).toLowerCase(Locale.ROOT);
        return PRECOMPRESSED_ZIP_EXTENSIONS.contains(ext);
    }
}
