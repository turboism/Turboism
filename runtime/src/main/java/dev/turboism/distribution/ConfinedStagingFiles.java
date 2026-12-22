package dev.turboism.distribution;

import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.core.io.DurableFile;
import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** Confines package extraction to an existing, stable, non-link staging directory. */
final class ConfinedStagingFiles {
    private ConfinedStagingFiles() {}

    private static final String DEFERRED_TEMP_PREFIX = ".plugin-stage-";
    private static final String TEMP_SUFFIX = ".tmp";

    static Target create(final Path requestedDirectory, final String targetName) throws IOException {
        return create(requestedDirectory, targetName, ConfinedPaths.SYSTEM_PROBE);
    }

    static DeferredTarget createDeferred(final Path requestedDirectory) throws IOException {
        return createDeferred(requestedDirectory, ConfinedPaths.SYSTEM_PROBE);
    }

    static DeferredTarget createDeferred(final Path requestedDirectory, final ConfinedPaths.AncestorProbe probe)
            throws IOException {
        final Path directory = ConfinedPaths.normalize(requestedDirectory);
        Files.createDirectories(directory);
        final ConfinedPaths.ParentIdentity identity = ConfinedPaths.captureDirectory(directory, probe);
        return openDeferred(directory, identity);
    }

    static DeferredTarget createDeferred(final Path requestedDirectory, final AttributeReader reader)
            throws IOException {
        final Path directory = ConfinedPaths.normalize(requestedDirectory);
        Files.createDirectories(directory);
        final ConfinedPaths.ParentIdentity identity = ConfinedPaths.captureDirectory(directory, reader);
        return openDeferred(directory, identity);
    }

    static Target create(
            final Path requestedDirectory, final String targetName, final ConfinedPaths.AncestorProbe probe)
            throws IOException {
        final Path directory = ConfinedPaths.normalize(requestedDirectory);
        Files.createDirectories(directory);
        final ConfinedPaths.ParentIdentity identity = ConfinedPaths.captureDirectory(directory, probe);
        return openTarget(directory, targetName, identity);
    }

    static Target create(final Path requestedDirectory, final String targetName, final AttributeReader reader)
            throws IOException {
        final Path directory = ConfinedPaths.normalize(requestedDirectory);
        Files.createDirectories(directory);
        final ConfinedPaths.ParentIdentity identity = ConfinedPaths.captureDirectory(directory, reader);
        return openTarget(directory, targetName, identity);
    }

    private static DeferredTarget openDeferred(final Path directory, final ConfinedPaths.ParentIdentity identity)
            throws IOException {
        final Path temporary = directory.resolve(DEFERRED_TEMP_PREFIX + UUID.randomUUID() + TEMP_SUFFIX);
        // Windows rejects NOFOLLOW_LINKS on the stream factory; FileChannel preserves the guard.
        final var output = Channels.newOutputStream(FileChannel.open(
                temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS));
        return new DeferredTarget(directory, identity, temporary, output);
    }

    private static Target openTarget(
            final Path directory, final String targetName, final ConfinedPaths.ParentIdentity identity)
            throws IOException {
        final Path target = directory.resolve(targetName).normalize();
        if (!target.getParent().equals(directory)) throw new IOException("staging target escaped");
        final Path temporary = directory.resolve("." + targetName + "-" + UUID.randomUUID() + ".tmp");
        // Windows rejects NOFOLLOW_LINKS on the stream factory; FileChannel preserves the guard.
        final var output = Channels.newOutputStream(FileChannel.open(
                temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS));
        return new Target(directory, identity, temporary, target, output);
    }

    @FunctionalInterface
    interface AttributeReader extends ConfinedPaths.AttributeReader {}

    record Target(
            Path directory,
            ConfinedPaths.ParentIdentity identity,
            Path temporary,
            Path target,
            java.io.OutputStream output) {
        void publish() throws IOException {
            output.close();
            identity.verify();
            // The staged name is content-addressed, so re-staging the same package publishes the
            // same bytes over the previous one instead of failing on an existing name.
            DurableFile.at(target)
                    .guardedBy(ConfinedPaths.publishGuard(identity))
                    .adoptKeepingSource(temporary);
        }

        void cleanup() {
            try {
                output.close();
            } catch (IOException ignored) {
            }
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
            }
        }
    }

    record DeferredTarget(
            Path directory, ConfinedPaths.ParentIdentity identity, Path temporary, java.io.OutputStream output) {
        Path publishAs(final String targetName) throws IOException {
            output.close();
            identity.verify();
            final Path target = directory.resolve(targetName).normalize();
            if (!target.getParent().equals(directory)) {
                throw new IOException("staging target escaped");
            }
            DurableFile.at(target)
                    .guardedBy(ConfinedPaths.publishGuard(identity))
                    .adoptKeepingSource(temporary);
            return target;
        }

        void cleanup() {
            try {
                output.close();
            } catch (IOException ignored) {
            }
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
            }
        }
    }
}
