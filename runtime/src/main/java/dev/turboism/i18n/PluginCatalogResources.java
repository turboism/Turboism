package dev.turboism.i18n;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

final class PluginCatalogResources {

    private PluginCatalogResources() {}

    static List<byte[]> readLocal(final ClassLoader pluginClassLoader, final String resourcePath) throws IOException {
        if (!(pluginClassLoader instanceof URLClassLoader urlClassLoader)) {
            throw new IOException("Plugin classloader does not expose isolated local URLs.");
        }
        final List<byte[]> resources = new ArrayList<>();
        for (URL url : urlClassLoader.getURLs()) {
            final Path root = filePath(url);
            if (Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                final Path resource = root.resolve(resourcePath).normalize();
                if (!resource.startsWith(root)) {
                    throw new IOException("Catalog resource escaped the plugin root.");
                }
                if (!pathHasNoSymlinks(root, resource)) {
                    throw new IOException("Catalog resource traversed a symbolic link.");
                }
                if (Files.isRegularFile(resource, LinkOption.NOFOLLOW_LINKS)) {
                    resources.add(Files.readAllBytes(resource));
                }
            } else if (Files.isRegularFile(root)) {
                try (JarFile jar = new JarFile(root.toFile(), false)) {
                    final JarEntry entry = jar.getJarEntry(resourcePath);
                    if (entry != null && !entry.isDirectory()) {
                        try (var stream = jar.getInputStream(entry)) {
                            resources.add(stream.readAllBytes());
                        }
                    }
                }
            }
        }
        return List.copyOf(resources);
    }

    private static boolean pathHasNoSymlinks(final Path root, final Path target) {
        for (Path current = target; current != null; current = current.getParent()) {
            if (Files.isSymbolicLink(current)) {
                return false;
            }
            if (current.equals(root)) {
                return true;
            }
        }
        return false;
    }

    private static Path filePath(final URL url) throws IOException {
        if (!"file".equalsIgnoreCase(url.getProtocol())) {
            throw new IOException("Unsupported plugin classloader URL protocol.");
        }
        try {
            final URI uri = url.toURI();
            return Path.of(uri).toAbsolutePath().normalize();
        } catch (URISyntaxException | IllegalArgumentException exception) {
            throw new IOException("Invalid plugin classloader URL.", exception);
        }
    }
}
