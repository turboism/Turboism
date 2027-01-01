package dev.turboism.ui.resource;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.ui.resource.UiIconAvailability;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.swing.Icon;
import javax.swing.SwingUtilities;

/**
 * Runtime-owned, bounded native PNG cache. No Cubism resource bytes escape to plugins.
 *
 * <p>Preloading is an explicit off-EDT composition step, not a render-time fallback. The owner
 * must close this provider on host replacement/disposal. This class does not install itself in
 * plugin contexts or claim visual/native-operation readiness.</p>
 */
public final class CubismNativeIconResolver implements AutoCloseable {
    private static final int MAX_ARTIFACT_BYTES = 48 * 1024 * 1024;
    private static final int MAX_PNG_BYTES = 4096;
    private static final int MIN_PNG_DIM = 16;
    private static final int MAX_PNG_DIM = 64;
    private final Map<NativeIconVariant, BufferedImage> images;
    private final Map<NativeIconVariant, Icon> handles = new HashMap<>();
    private final UiIconAvailability unavailable;
    private boolean closed;

    // Prepared-cache seam stays package-private; production callers must use the attested factory.
    CubismNativeIconResolver(
            final Map<NativeIconVariant, BufferedImage> prepared, final UiIconAvailability unavailable) {
        this.unavailable = Objects.requireNonNull(unavailable, "unavailable");
        if (unavailable == UiIconAvailability.AVAILABLE
                || prepared.size() > CubismNativeIconCatalog.resources().size()) {
            throw new IllegalArgumentException("invalid native icon cache");
        }
        images = new HashMap<>();
        prepared.forEach((key, image) -> {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(image, "image");
            if (image.getWidth() != key.physicalSize() || image.getHeight() != key.physicalSize()) {
                throw new IllegalArgumentException("native icon dimensions do not match the variant");
            }
            images.put(key, image);
            handles.put(key, new CachedIcon(key));
        });
    }

    /**
     * Preloads from an already attested selector owner's code source, without initializing the
     * class or invoking its methods. The alias must belong to the supplied verified access plan.
     * Never accepts a plugin path, context classloader or claimed version as the public trust root.
     *
     * @param resolver the resolver
     * @param anchorAlias the anchor alias
     * @return the preload
     */
    public static CubismNativeIconResolver preload(final VerifiedMemberResolver resolver, final String anchorAlias) {
        requireOffEdt();
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(anchorAlias, "anchorAlias");
        if (CubismNativeIconCatalog.artifact(resolver.cubismVersion()).isEmpty()) return unverified();
        try {
            final String ownerName =
                    resolver.verifiedSelector(anchorAlias).ownerInternalName().replace('/', '.');
            final ClassLoader loader = resolver.hostClassLoader();
            final Class<?> owner = HostClassCache.load(loader, ownerName, false);
            if (owner.getClassLoader() != loader) return unverified();
            final var source = owner.getProtectionDomain().getCodeSource();
            if (source == null
                    || source.getLocation() == null
                    || !"file".equals(source.getLocation().getProtocol())) return unverified();
            return preloadArtifact(
                    resolver.cubismVersion(), Path.of(source.getLocation().toURI()));
        } catch (ClassNotFoundException | java.net.URISyntaxException | RuntimeException | LinkageError failure) {
            return unverified();
        }
    }

    // Offline validation seam: still enforces the production version/size/digest pins. Not an SDK API.
    static CubismNativeIconResolver preloadArtifact(final String version, final Path artifact) {
        requireOffEdt();
        Objects.requireNonNull(artifact, "artifact");
        final var expected = CubismNativeIconCatalog.artifact(Objects.requireNonNull(version, "version"));
        if (expected.isEmpty()) return unverified();
        try {
            final long expectedSize = expected.get().size();
            if (expectedSize > MAX_ARTIFACT_BYTES
                    || !Files.isRegularFile(artifact, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(artifact) != expectedSize
                    || !expected.get().equals(HostArtifactDigestCache.cached(artifact))) {
                return unverified();
            }
            final CubismNativeIconResolver decoded;
            try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(artifact)) {
                decoded = decodeArchive(handle.jar());
            }
            // Reject an artifact swapped on disk between cached attestation and archive read.
            if (!Files.isRegularFile(artifact, LinkOption.NOFOLLOW_LINKS)
                    || !expected.get().equals(HostArtifactDigestCache.cached(artifact))) {
                decoded.close();
                return unverified();
            }
            return decoded;
        } catch (IOException | RuntimeException failure) {
            return unverified();
        }
    }

    /**
     * Reads only reviewed icon entries from the open JAR central directory to avoid decompressing
     * unrelated host classes during startup, while still rejecting duplicate resource names.
     */
    static CubismNativeIconResolver decodeArchive(final JarFile jar) throws IOException {
        final Map<String, List<NativeIconVariant>> allowed = new HashMap<>();
        CubismNativeIconCatalog.resources()
                .keySet()
                .forEach(key -> allowed.computeIfAbsent(key.resourcePath(), ignored -> new ArrayList<>())
                        .add(key));
        final Map<String, JarEntry> matched = new HashMap<>(allowed.size());
        final Set<String> duplicates = new HashSet<>();
        final Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            final JarEntry entry = entries.nextElement();
            final String name = entry.getName();
            if (!allowed.containsKey(name)) continue;
            if (matched.putIfAbsent(name, entry) != null) {
                duplicates.add(name);
            }
        }
        final Map<NativeIconVariant, BufferedImage> prepared = new HashMap<>();
        try {
            for (final Map.Entry<String, JarEntry> item : matched.entrySet()) {
                final String name = item.getKey();
                if (duplicates.contains(name)) continue;
                final JarEntry entry = item.getValue();
                if (entry.isDirectory() || entry.getSize() > MAX_PNG_BYTES) continue;
                final List<NativeIconVariant> keys = allowed.get(name);
                try (InputStream entryStream = jar.getInputStream(entry)) {
                    final byte[] bytes = dev.turboism.sdk.io.BoundedInput.readNBytes(entryStream, MAX_PNG_BYTES);
                    final BufferedImage decoded = decodePng(bytes, keys.get(0).physicalSize());
                    for (final NativeIconVariant key : keys) {
                        if (key.physicalSize() == decoded.getWidth()) {
                            prepared.put(key, decoded);
                        }
                    }
                } catch (IOException | RuntimeException invalidResource) {
                    // One bad/missing variant cannot disable the other admitted variants.
                }
            }
            return new CubismNativeIconResolver(prepared, UiIconAvailability.RESOURCE_UNAVAILABLE);
        } catch (RuntimeException failure) {
            prepared.values().forEach(BufferedImage::flush);
            throw failure;
        }
    }

    /**
     * Decodes one extracted PNG after proving its signature, budget and square bounds.
     *
     * <p>The archive identity already admitted the bytes, so this gate proves only that the
     * extracted resource is a well-formed square PNG at the variant's physical size.</p>
     */
    static BufferedImage decodePng(final byte[] bytes, final int physicalSize) throws IOException {
        if (bytes.length < 33
                || bytes.length > MAX_PNG_BYTES
                || physicalSize < MIN_PNG_DIM
                || physicalSize > MAX_PNG_DIM
                || physicalSize % 2 != 0) throw new IOException("invalid native PNG budget");
        final ByteBuffer header = ByteBuffer.wrap(bytes);
        if (header.getLong(0) != 0x89504e470d0a1a0aL
                || header.getInt(8) != 13
                || header.getInt(12) != 0x49484452
                || header.getInt(16) != physicalSize
                || header.getInt(20) != physicalSize) throw new IOException("invalid native PNG header");
        // Explicit memory stream avoids ImageIO's optional process-global disk cache.
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            final var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("no native PNG decoder available");
            final var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                if (reader.getWidth(0) != physicalSize || reader.getHeight(0) != physicalSize) {
                    throw new IOException("native PNG dimensions changed during decoding");
                }
                final BufferedImage image = reader.read(0);
                if (image == null) throw new IOException("unreadable native PNG");
                if (image.getWidth() != physicalSize || image.getHeight() != physicalSize) {
                    image.flush();
                    throw new IOException("decoded native PNG dimensions do not match");
                }
                return image;
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * Constant-space cached query; no filesystem, host access or decoding.
     *
     * @param variant the variant
     * @return the availability
     */
    public synchronized UiIconAvailability availability(final NativeIconVariant variant) {
        Objects.requireNonNull(variant, "variant");
        if (closed) return UiIconAvailability.SERVICE_UNAVAILABLE;
        return images.containsKey(variant) ? UiIconAvailability.AVAILABLE : unavailable;
    }

    /**
     * Runtime-only display handle, not exposed by UiResourceService.
     *
     * @param variant the variant
     * @return the resolve
     */
    public synchronized Optional<Icon> resolve(final NativeIconVariant variant) {
        Objects.requireNonNull(variant, "variant");
        return closed ? Optional.empty() : Optional.ofNullable(handles.get(variant));
    }

    @Override
    public synchronized void close() {
        closed = true;
        images.values().forEach(BufferedImage::flush);
        images.clear();
        handles.clear();
    }

    private static CubismNativeIconResolver unverified() {
        return new CubismNativeIconResolver(Map.of(), UiIconAvailability.HOST_UNVERIFIED);
    }

    private static void requireOffEdt() {
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("native icon preload must run off the EDT");
        }
    }

    private final class CachedIcon implements Icon {
        private final NativeIconVariant key;

        private CachedIcon(final NativeIconVariant key) {
            this.key = key;
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 16;
        }

        @Override
        public void paintIcon(final Component component, final Graphics graphics, final int x, final int y) {
            synchronized (CubismNativeIconResolver.this) {
                final BufferedImage image = images.get(key);
                if (!closed && image != null) {
                    if (graphics instanceof java.awt.Graphics2D g2) {
                        final java.awt.Graphics2D copy = (java.awt.Graphics2D) g2.create();
                        try {
                            copy.setRenderingHint(
                                    java.awt.RenderingHints.KEY_INTERPOLATION,
                                    java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                            copy.setRenderingHint(
                                    java.awt.RenderingHints.KEY_RENDERING,
                                    java.awt.RenderingHints.VALUE_RENDER_QUALITY);
                            copy.drawImage(image, x, y, 16, 16, null);
                        } finally {
                            copy.dispose();
                        }
                    } else {
                        graphics.drawImage(image, x, y, 16, 16, null);
                    }
                }
            }
        }
    }
}
