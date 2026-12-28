package dev.turboism.exportsettings.orchestration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;

/**
 * Snapshot of source document filesystem identity used to verify the authoring file was never modified.
 *
 * @param fileKey platform file key
 * @param size file byte size
 * @param lastModifiedTime file last-modified timestamp
 */
public record SourceFileMetadata(Object fileKey, long size, FileTime lastModifiedTime) {

    /**
     * Reads filesystem metadata attributes for {@code path}.
     *
     * @param path source file path
     * @return captured metadata snapshot
     * @throws IOException if attributes cannot be read
     */
    public static SourceFileMetadata read(final Path path) throws IOException {
        final BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
        return new SourceFileMetadata(attributes.fileKey(), attributes.size(), attributes.lastModifiedTime());
    }

    /**
     * Formats a bounded one-line description of an unexpected failure without a stack trace.
     *
     * @param failure throwable to summarize
     * @return bounded one-line summary (max 200 chars)
     */
    public static String describe(final Throwable failure) {
        final String message = failure.getMessage();
        final String text = failure.getClass().getName()
                + (message == null ? "" : ": " + message.replaceAll("\\s+", " ").strip());
        return text.length() > 200 ? text.substring(0, 200) : text;
    }
}
