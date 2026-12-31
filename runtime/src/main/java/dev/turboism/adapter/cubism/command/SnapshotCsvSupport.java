package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.DEFAULT_TEMPLATE_BASE_NAME;
import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.executed;
import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.failed;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Package-private CSV filter and file-naming helpers for {@link VerifiedSnapshotCommandExecutor}. */
final class SnapshotCsvSupport {

    private SnapshotCsvSupport() {}

    static Object createCsvFilter(
            final GeneratedCsvEngineCallSites handles,
            final boolean includeParts,
            final boolean includeArtMeshes,
            final boolean includeArtPaths,
            final boolean includeWarpDeformers,
            final boolean includeRotationDeformers,
            final boolean includeGlues,
            final boolean includeAliases) {
        if (handles.hasCsvFilterCreateV53()) {
            return handles.csvFilterCreateV53()
                    .construct(
                            includeParts,
                            includeArtMeshes,
                            includeArtPaths,
                            includeWarpDeformers,
                            includeRotationDeformers,
                            includeGlues,
                            includeAliases);
        }
        if (handles.hasCsvFilterCreateV50()) {
            return handles.csvFilterCreateV50()
                    .construct(
                            includeParts,
                            includeArtMeshes,
                            includeArtPaths,
                            includeWarpDeformers,
                            includeRotationDeformers,
                            includeGlues);
        }
        throw new IllegalStateException("Neither 5.0-5.2 nor 5.3+ CSV filter constructor is bound");
    }

    static EditorCommandResult writeBytes(final ResolvedEditorFileCommand command, final byte[] bytes) {
        try {
            Files.write(command.file(), bytes);
            return executed(command);
        } catch (IOException failure) {
            return failed(command);
        }
    }

    static String deriveTemplateBaseName(final Path targetFile) {
        final Path fileName = targetFile.getFileName();
        if (fileName == null) {
            return DEFAULT_TEMPLATE_BASE_NAME;
        }
        String name = fileName.toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".cmo3")) {
            name = name.substring(0, name.length() - ".cmo3".length());
        }
        final String cleaned = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return DEFAULT_TEMPLATE_BASE_NAME;
        }
        return cleaned;
    }

    static EditorCommandResult writeUtf8(final ResolvedEditorFileCommand command, final String text) {
        try {
            Files.writeString(command.file(), text, java.nio.charset.StandardCharsets.UTF_8);
            return executed(command);
        } catch (IOException failure) {
            return failed(command);
        }
    }

    static String stringOrEmpty(final Object value) {
        return value == null ? "" : value.toString();
    }
}
