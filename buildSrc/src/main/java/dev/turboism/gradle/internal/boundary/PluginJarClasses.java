package dev.turboism.gradle.internal.boundary;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Includes shared classes in permission checks and identifies their source archive in diagnostics.
 */
public final class PluginJarClasses {

    private static final String CLASS_SUFFIX = ".class";

    private static final String ENTRY_PATH_SEPARATOR = "!/";
    private static final String EMPTY_ARCHIVE = "The plugin JAR contains no class entries.";

    private PluginJarClasses() {}

    /**
     * Reads all class entries of one packaged JAR in entry-name order.
     *
     * @param jarPath filesystem path of the packaged JAR to inspect
     * @param relativeJarPath repository-relative path of the JAR used in class paths
     * @return every class entry in the archive
     * @throws IOException if the archive contains no classes or the reader cannot access its contents
     */
    public static List<PluginPermissionAudit.ClassFile> read(Path jarPath, String relativeJarPath) throws IOException {
        List<PluginPermissionAudit.ClassFile> classes = new ArrayList<>();
        try (ZipFile archive = new ZipFile(jarPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(CLASS_SUFFIX)) {
                    continue;
                }
                try (InputStream stream = archive.getInputStream(entry)) {
                    classes.add(new PluginPermissionAudit.ClassFile(
                            relativeJarPath + ENTRY_PATH_SEPARATOR + entry.getName(), stream.readAllBytes()));
                }
            }
        }
        if (classes.isEmpty()) {
            throw new IOException(EMPTY_ARCHIVE);
        }
        classes.sort(Comparator.comparing(PluginPermissionAudit.ClassFile::relativePath));
        return List.copyOf(classes);
    }
}
