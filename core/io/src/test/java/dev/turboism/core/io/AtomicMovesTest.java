package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessMode;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.StandardCopyOption;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AtomicMovesTest {

    @Test
    void requireAtomicMovesDirectoryAndFileWithoutOverwriting(@TempDir final Path tempDir) throws IOException {
        final Path sourceDir = Files.createDirectory(tempDir.resolve("src-dir"));
        Files.writeString(sourceDir.resolve("item.txt"), "hello");
        final Path targetDir = tempDir.resolve("dst-dir");

        AtomicMoves.move(
                sourceDir, targetDir, AtomicMoves.Atomicity.REQUIRE_ATOMIC, AtomicMoves.ExistingTarget.FAIL_IF_EXISTS);

        assertFalse(Files.exists(sourceDir));
        assertEquals("hello", Files.readString(targetDir.resolve("item.txt")));
    }

    @Test
    void requireAtomicReplaceExistingOverwritesExistingFile(@TempDir final Path tempDir) throws IOException {
        final Path source = Files.writeString(tempDir.resolve("new.txt"), "updated");
        final Path target = Files.writeString(tempDir.resolve("old.txt"), "previous");

        AtomicMoves.move(
                source, target, AtomicMoves.Atomicity.REQUIRE_ATOMIC, AtomicMoves.ExistingTarget.REPLACE_EXISTING);

        assertFalse(Files.exists(source));
        assertEquals("updated", Files.readString(target));
    }

    @Test
    void requireAtomicPropagatesAtomicMoveNotSupported(@TempDir final Path tempDir) throws IOException {
        final Path source = Files.writeString(tempDir.resolve("src.txt"), "data");
        final Path target = tempDir.resolve("dst.txt");
        final RefusingAtomicMoveFs fs = new RefusingAtomicMoveFs(tempDir.getFileSystem());

        assertThrows(
                AtomicMoveNotSupportedException.class,
                () -> AtomicMoves.move(
                        fs.wrap(source),
                        fs.wrap(target),
                        AtomicMoves.Atomicity.REQUIRE_ATOMIC,
                        AtomicMoves.ExistingTarget.FAIL_IF_EXISTS));

        assertTrue(Files.exists(source));
        assertFalse(Files.exists(target));
        assertEquals(1, fs.moveCalls.get());
    }

    @Test
    void fallbackNonAtomicRetriesPlainMoveOnRefusal(@TempDir final Path tempDir) throws IOException {
        final Path source = Files.writeString(tempDir.resolve("src.txt"), "fallback-data");
        final Path target = tempDir.resolve("dst.txt");
        final RefusingAtomicMoveFs fs = new RefusingAtomicMoveFs(tempDir.getFileSystem());

        AtomicMoves.move(
                fs.wrap(source),
                fs.wrap(target),
                AtomicMoves.Atomicity.FALLBACK_NON_ATOMIC,
                AtomicMoves.ExistingTarget.FAIL_IF_EXISTS);

        assertFalse(Files.exists(source));
        assertEquals("fallback-data", Files.readString(target));
        assertEquals(2, fs.moveCalls.get());
    }

    @Test
    void fallbackNonAtomicRespectsReplaceExistingAndFailIfExists(@TempDir final Path tempDir) throws IOException {
        final Path source1 = Files.writeString(tempDir.resolve("s1.txt"), "one");
        final Path existing1 = Files.writeString(tempDir.resolve("e1.txt"), "keep");
        final RefusingAtomicMoveFs fs = new RefusingAtomicMoveFs(tempDir.getFileSystem());

        assertThrows(
                FileAlreadyExistsException.class,
                () -> AtomicMoves.move(
                        fs.wrap(source1),
                        fs.wrap(existing1),
                        AtomicMoves.Atomicity.FALLBACK_NON_ATOMIC,
                        AtomicMoves.ExistingTarget.FAIL_IF_EXISTS));
        assertEquals("keep", Files.readString(existing1));

        AtomicMoves.move(
                fs.wrap(source1),
                fs.wrap(existing1),
                AtomicMoves.Atomicity.FALLBACK_NON_ATOMIC,
                AtomicMoves.ExistingTarget.REPLACE_EXISTING);
        assertEquals("one", Files.readString(existing1));
    }

    /** Minimal delegating FileSystem that refuses {@link StandardCopyOption#ATOMIC_MOVE}. */
    private static final class RefusingAtomicMoveFs extends FileSystem {

        private final FileSystem delegate;
        private final RefusingProvider provider;
        private final AtomicInteger moveCalls = new AtomicInteger();

        private RefusingAtomicMoveFs(final FileSystem delegate) {
            this.delegate = delegate;
            this.provider = new RefusingProvider(this, delegate.provider(), moveCalls);
        }

        private Path wrap(final Path path) {
            return new WrappedPath(this, path);
        }

        @Override
        public FileSystemProvider provider() {
            return provider;
        }

        @Override
        public void close() {}

        @Override
        public boolean isOpen() {
            return delegate.isOpen();
        }

        @Override
        public boolean isReadOnly() {
            return delegate.isReadOnly();
        }

        @Override
        public String getSeparator() {
            return delegate.getSeparator();
        }

        @Override
        public Iterable<Path> getRootDirectories() {
            return delegate.getRootDirectories();
        }

        @Override
        public Iterable<FileStore> getFileStores() {
            return delegate.getFileStores();
        }

        @Override
        public Set<String> supportedFileAttributeViews() {
            return delegate.supportedFileAttributeViews();
        }

        @Override
        public Path getPath(final String first, final String... more) {
            return wrap(delegate.getPath(first, more));
        }

        @Override
        public PathMatcher getPathMatcher(final String syntaxAndPattern) {
            return delegate.getPathMatcher(syntaxAndPattern);
        }

        @Override
        public UserPrincipalLookupService getUserPrincipalLookupService() {
            return delegate.getUserPrincipalLookupService();
        }

        @Override
        public WatchService newWatchService() throws IOException {
            return delegate.newWatchService();
        }
    }

    private static final class RefusingProvider extends FileSystemProvider {

        private final RefusingAtomicMoveFs fs;
        private final FileSystemProvider delegate;
        private final AtomicInteger moveCalls;

        private RefusingProvider(
                final RefusingAtomicMoveFs fs, final FileSystemProvider delegate, final AtomicInteger moveCalls) {
            this.fs = fs;
            this.delegate = delegate;
            this.moveCalls = moveCalls;
        }

        private static Path unwrap(final Path path) {
            return path instanceof WrappedPath wrapped ? wrapped.delegate : path;
        }

        @Override
        public String getScheme() {
            return "refusing-atomic";
        }

        @Override
        public FileSystem newFileSystem(final URI uri, final Map<String, ?> env) {
            return fs;
        }

        @Override
        public FileSystem getFileSystem(final URI uri) {
            return fs;
        }

        @Override
        public Path getPath(final URI uri) {
            return fs.wrap(delegate.getPath(uri));
        }

        @Override
        public SeekableByteChannel newByteChannel(
                final Path path, final Set<? extends OpenOption> options, final FileAttribute<?>... attrs)
                throws IOException {
            return delegate.newByteChannel(unwrap(path), options, attrs);
        }

        @Override
        public DirectoryStream<Path> newDirectoryStream(
                final Path dir, final DirectoryStream.Filter<? super Path> filter) throws IOException {
            return delegate.newDirectoryStream(unwrap(dir), filter);
        }

        @Override
        public void createDirectory(final Path dir, final FileAttribute<?>... attrs) throws IOException {
            delegate.createDirectory(unwrap(dir), attrs);
        }

        @Override
        public void delete(final Path path) throws IOException {
            delegate.delete(unwrap(path));
        }

        @Override
        public void copy(final Path source, final Path target, final CopyOption... options) throws IOException {
            delegate.copy(unwrap(source), unwrap(target), options);
        }

        @Override
        public void move(final Path source, final Path target, final CopyOption... options) throws IOException {
            moveCalls.incrementAndGet();
            for (CopyOption option : options) {
                if (option == StandardCopyOption.ATOMIC_MOVE) {
                    throw new AtomicMoveNotSupportedException(
                            source.toString(), target.toString(), "simulated refusal");
                }
            }
            delegate.move(unwrap(source), unwrap(target), options);
        }

        @Override
        public boolean isSameFile(final Path path, final Path path2) throws IOException {
            return delegate.isSameFile(unwrap(path), unwrap(path2));
        }

        @Override
        public boolean isHidden(final Path path) throws IOException {
            return delegate.isHidden(unwrap(path));
        }

        @Override
        public FileStore getFileStore(final Path path) throws IOException {
            return delegate.getFileStore(unwrap(path));
        }

        @Override
        public void checkAccess(final Path path, final AccessMode... modes) throws IOException {
            delegate.checkAccess(unwrap(path), modes);
        }

        @Override
        public <V extends FileAttributeView> V getFileAttributeView(
                final Path path, final Class<V> type, final LinkOption... options) {
            return delegate.getFileAttributeView(unwrap(path), type, options);
        }

        @Override
        public <A extends BasicFileAttributes> A readAttributes(
                final Path path, final Class<A> type, final LinkOption... options) throws IOException {
            return delegate.readAttributes(unwrap(path), type, options);
        }

        @Override
        public Map<String, Object> readAttributes(final Path path, final String attributes, final LinkOption... options)
                throws IOException {
            return delegate.readAttributes(unwrap(path), attributes, options);
        }

        @Override
        public void setAttribute(
                final Path path, final String attribute, final Object value, final LinkOption... options)
                throws IOException {
            delegate.setAttribute(unwrap(path), attribute, value, options);
        }
    }

    private static final class WrappedPath implements Path {

        private final RefusingAtomicMoveFs fs;
        private final Path delegate;

        private WrappedPath(final RefusingAtomicMoveFs fs, final Path delegate) {
            this.fs = fs;
            this.delegate = delegate;
        }

        @Override
        public FileSystem getFileSystem() {
            return fs;
        }

        @Override
        public boolean isAbsolute() {
            return delegate.isAbsolute();
        }

        @Override
        public Path getRoot() {
            final Path r = delegate.getRoot();
            return r == null ? null : fs.wrap(r);
        }

        @Override
        public Path getFileName() {
            final Path f = delegate.getFileName();
            return f == null ? null : fs.wrap(f);
        }

        @Override
        public Path getParent() {
            final Path p = delegate.getParent();
            return p == null ? null : fs.wrap(p);
        }

        @Override
        public int getNameCount() {
            return delegate.getNameCount();
        }

        @Override
        public Path getName(final int index) {
            return fs.wrap(delegate.getName(index));
        }

        @Override
        public Path subpath(final int beginIndex, final int endIndex) {
            return fs.wrap(delegate.subpath(beginIndex, endIndex));
        }

        @Override
        public boolean startsWith(final Path other) {
            return delegate.startsWith(RefusingProvider.unwrap(other));
        }

        @Override
        public boolean endsWith(final Path other) {
            return delegate.endsWith(RefusingProvider.unwrap(other));
        }

        @Override
        public Path normalize() {
            return fs.wrap(delegate.normalize());
        }

        @Override
        public Path resolve(final Path other) {
            return fs.wrap(delegate.resolve(RefusingProvider.unwrap(other)));
        }

        @Override
        public Path relativize(final Path other) {
            return fs.wrap(delegate.relativize(RefusingProvider.unwrap(other)));
        }

        @Override
        public URI toUri() {
            return delegate.toUri();
        }

        @Override
        public Path toAbsolutePath() {
            return fs.wrap(delegate.toAbsolutePath());
        }

        @Override
        public Path toRealPath(final LinkOption... options) throws IOException {
            return fs.wrap(delegate.toRealPath(options));
        }

        @Override
        public WatchKey register(
                final WatchService watcher, final WatchEvent.Kind<?>[] events, final WatchEvent.Modifier... modifiers)
                throws IOException {
            return delegate.register(watcher, events, modifiers);
        }

        @Override
        public int compareTo(final Path other) {
            return delegate.compareTo(RefusingProvider.unwrap(other));
        }

        @Override
        public Iterator<Path> iterator() {
            final Iterator<Path> it = delegate.iterator();
            return new Iterator<>() {
                @Override
                public boolean hasNext() {
                    return it.hasNext();
                }

                @Override
                public Path next() {
                    return fs.wrap(it.next());
                }
            };
        }

        @Override
        public String toString() {
            return delegate.toString();
        }
    }
}
