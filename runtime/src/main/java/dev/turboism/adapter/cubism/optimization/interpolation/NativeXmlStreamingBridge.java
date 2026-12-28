package dev.turboism.adapter.cubism.optimization.interpolation;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/** Optional pinned archive callback: emits official JDOM formatting without a giant XML String. */
public final class NativeXmlStreamingBridge {
    private static volatile boolean enabled;
    private static final java.util.concurrent.atomic.AtomicLong ARCHIVES = new java.util.concurrent.atomic.AtomicLong();
    /**
     * @return total archives emitted through the streaming path
     */
    public static long streamedArchives() {
        return ARCHIVES.get();
    }

    private static final ReflectCaches.PerClassCache<Optional<Binding>> BINDINGS = ReflectCaches.perClass(writer -> {
        try {
            return Optional.of(new Binding(writer));
        } catch (Exception | LinkageError refused) {
            return Optional.empty();
        }
    });

    private NativeXmlStreamingBridge() {}
    /**
     * @param value installer lifecycle switch for the streaming bridge
     */
    public static void enabled(boolean value) {
        enabled = value;
    }
    /**
     * @return {@code true} while the streaming bridge is armed
     */
    public static boolean isEnabled() {
        return enabled;
    }
    /**
     * Streams one archive through the official writer without materializing the XML string.
     *
     * @param writer host XmlWriter instance
     * @param document document to serialize
     * @param compression host compression settings
     * @return {@code false} when the call is ineligible and must run the official path
     */
    public static boolean archive(Object writer, Object document, Object compression) {
        if (!enabled
                || writer == null
                || document == null
                || compression == null
                || !DerivedCacheSerializationBridge.mayStream(document)) return false;
        var binding = BINDINGS.get(writer.getClass());
        if (binding.isEmpty()) return false;
        try {
            binding.get().write(writer, document, compression);
            ARCHIVES.incrementAndGet();
            return true;
        } catch (InvocationTargetException failure) {
            throw new IllegalStateException("Native streaming archive failed", failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Native streaming archive failed", failure);
        } finally {
            DerivedCacheSerializationBridge.releaseDocument();
        }
    }

    private static final class Binding {
        final Method fileWriter, addEntry, output, setFormat, pretty, indent;
        final Constructor<?> outputter;
        final Class<?> function, documentType, compressionType;
        final Object unit;
        final String mainTag;

        Binding(Class<?> writer) throws Exception {
            if (!writer.getName().equals("com.live2d.serialize.XmlWriter"))
                throw new IllegalArgumentException("writer");
            Path artifact = Path.of(writer.getProtectionDomain()
                            .getCodeSource()
                            .getLocation()
                            .toURI())
                    .toRealPath();
            NativeMeshInterpolationBridge.requireAdmittedHostArtifact(artifact);
            ClassLoader loader = writer.getClassLoader();
            function = HostClassCache.load(loader, "kotlin.jvm.functions.Function2", false);
            documentType = HostClassCache.load(loader, "org.jdom.Document", false);
            compressionType = HostClassCache.load(loader, "com.live2d.serialize.CompressOption", false);
            Class<?> archive = HostClassCache.load(loader, "com.live2d.serialize.archiver.ArchiveWriter", false);
            if (archive.getClassLoader() != loader
                    || !Path.of(archive.getProtectionDomain()
                                    .getCodeSource()
                                    .getLocation()
                                    .toURI())
                            .toRealPath()
                            .equals(artifact)) throw new IllegalArgumentException("archive identity");
            fileWriter = HostHandleBinder.publicMethod(writer, hostSymbol("xmlWriter.getFileWriter"));
            addEntry = HostHandleBinder.publicMethod(
                    archive,
                    hostSymbol("archiveWriter.addFileEntry"),
                    String.class,
                    String.class,
                    compressionType,
                    function);
            Class<?> format = HostClassCache.load(loader, "org.jdom.output.Format", false);
            Class<?> xml = HostClassCache.load(loader, "org.jdom.output.XMLOutputter", false);
            outputter = HostHandleBinder.publicConstructor(xml);
            pretty = HostHandleBinder.publicMethod(format, "getPrettyFormat");
            indent = HostHandleBinder.publicMethod(format, "setIndent", String.class);
            setFormat = HostHandleBinder.publicMethod(xml, "setFormat", format);
            output = HostHandleBinder.publicMethod(xml, "output", documentType, OutputStream.class);
            Class<?> archiveFormat = HostClassCache.load(loader, "com.live2d.serialize.archiver.ArchiveFormat", false);
            mainTag = (String) HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(archiveFormat, hostSymbol("archiveFormat.getTagMainXml")),
                    HostHandleBinder.publicField(archiveFormat, hostSymbol("archiveFormat.instance"))
                            .get(null));
            unit = HostHandleBinder.publicField(HostClassCache.load(loader, "kotlin.Unit", false), "INSTANCE")
                    .get(null);
        }

        void write(Object writer, Object document, Object compression) throws ReflectiveOperationException {
            if (!documentType.isInstance(document) || !compressionType.isInstance(compression))
                throw new IllegalArgumentException("native payload types");
            Object callback = Proxy.newProxyInstance(
                    function.getClassLoader(), new Class<?>[] {function}, (proxy, method, args) -> {
                        if (method.getName().equals("invoke") && args != null && args.length == 2) {
                            if (!(args[0] instanceof String) || !(args[1] instanceof OutputStream stream))
                                throw new IllegalArgumentException("archive callback");
                            Object xml = HostHandleBinder.newInstance(outputter),
                                    format = HostHandleBinder.invokeMethod(pretty, null);
                            HostHandleBinder.invokeMethod(indent, format, "");
                            HostHandleBinder.invokeMethod(setFormat, xml, format);
                            // ArchiveWriter owns the compression stream. Flush, but never close it here.
                            var buffered = new BufferedOutputStream(stream, 65536);
                            try {
                                HostHandleBinder.invokeMethod(output, xml, document, buffered);
                                buffered.flush();
                            } catch (InvocationTargetException failure) {
                                throw failure.getCause();
                            }
                            return unit;
                        }
                        return switch (method.getName()) {
                            case "toString" -> "NativeXmlStreamingCallback";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    });
            HostHandleBinder.invokeMethod(
                    addEntry,
                    HostHandleBinder.invokeMethod(fileWriter, writer),
                    "main.xml",
                    mainTag,
                    compression,
                    callback);
        }
    }
}
