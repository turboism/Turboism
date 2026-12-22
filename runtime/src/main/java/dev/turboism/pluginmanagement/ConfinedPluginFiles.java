package dev.turboism.pluginmanagement;

import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.core.io.DurableFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Minimal confined filesystem guard for Runtime-owned plugin state. */
final class ConfinedPluginFiles {
    private final Path home;
    private final ConfinedPaths.AncestorProbe probe;
    private final ConfinedPaths.AttributeReader reader;

    ConfinedPluginFiles(final Path requestedHome) {
        this(requestedHome, ConfinedPaths.SYSTEM_PROBE);
    }

    ConfinedPluginFiles(final Path requestedHome, final ConfinedPaths.AncestorProbe probe) {
        home = ConfinedPaths.normalize(requestedHome);
        this.probe = Objects.requireNonNull(probe, "probe");
        this.reader = null;
    }

    ConfinedPluginFiles(final Path requestedHome, final AttributeReader reader) {
        home = ConfinedPaths.normalize(requestedHome);
        this.probe = ConfinedPaths.SYSTEM_PROBE;
        this.reader = Objects.requireNonNull(reader, "reader");
    }

    ParentIdentity parent(final Path requested) throws IOException {
        final Path path = confined(requested);
        rejectLinks(path);
        final Path parent = path.getParent();
        if (parent == null) throw new IOException("path has no parent");
        Files.createDirectories(parent);
        final ConfinedPaths.ParentIdentity identity = reader == null
                ? ConfinedPaths.captureParent(home, parent, probe)
                : ConfinedPaths.captureParent(home, parent, reader);
        return new ParentIdentity(identity);
    }

    /** Publishes {@code bytes} at {@code target} through the durable-write module. */
    void writeBytes(final Path target, final byte[] bytes, final ParentIdentity parent, final boolean replace)
            throws IOException {
        final Path path = confined(target);
        parent.verify();
        if (!path.getParent().equals(parent.path())) throw new IOException("parent changed");
        publication(path, parent, replace).replace(bytes);
    }

    /**
     * Publishes an already written sibling temporary file. The temporary is left in place when
     * publication fails, so the caller keeps owning its cleanup.
     */
    void publish(final Path temporary, final Path target, final ParentIdentity parent, final boolean replace)
            throws IOException {
        final Path path = confined(target);
        rejectLinks(temporary);
        parent.verify();
        if (!path.getParent().equals(parent.path())) throw new IOException("parent changed");
        publication(path, parent, replace).adoptKeepingSource(temporary);
    }

    void delete(final Path path, final ParentIdentity parent) throws IOException {
        parent.verify();
        rejectLinks(path);
        Files.deleteIfExists(path);
        parent.verify();
    }

    Path confined(final Path requested) throws IOException {
        return ConfinedPaths.confine(home, requested);
    }

    void rejectLinks(final Path requested) throws IOException {
        ConfinedPaths.rejectSymlinkChain(home, requested, probe);
    }

    /** A replace-or-create-once handle that rechecks the parent identity across the rename. */
    private DurableFile publication(final Path target, final ParentIdentity parent, final boolean replace) {
        return (replace ? DurableFile.at(target) : DurableFile.createOnce(target))
                .guardedBy(ConfinedPaths.publishGuard(parent.delegate()));
    }

    @FunctionalInterface
    interface AttributeReader extends ConfinedPaths.AttributeReader {}

    record ParentIdentity(ConfinedPaths.ParentIdentity delegate) {
        Path path() {
            return delegate.path();
        }

        void verify() throws IOException {
            delegate.verify();
        }
    }
}
