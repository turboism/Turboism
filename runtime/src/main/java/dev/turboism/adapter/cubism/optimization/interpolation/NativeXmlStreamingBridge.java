package dev.turboism.adapter.cubism.optimization.interpolation;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.io.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/** Optional pinned archive callback: emits official JDOM formatting without a giant XML String. */
public final class NativeXmlStreamingBridge {
    private static final String TABLE = "interpolation-optimization";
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
        } catch (Throwable refused) {
            FatalErrors.rethrowIfFatal(refused);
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
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException("Native streaming archive failed", failure);
        } finally {
            DerivedCacheSerializationBridge.releaseDocument();
        }
    }

    private static final class Binding {
        final MethodHandle fileWriter, addEntry, output, setFormat, pretty, indent, outputter;
        final Class<?> function, documentType, compressionType;
        final Object unit;
        final String mainTag;

        Binding(Class<?> writer) throws Throwable {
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
            HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, loader);
            fileWriter = binder.virtual(
                    writer, "xmlWriter.getFileWriter", MethodType.methodType(Object.class, Object.class));
            addEntry = binder.virtual(
                    archive,
                    "archiveWriter.addFileEntry",
                    MethodType.methodType(
                            String.class, Object.class, String.class, String.class, Object.class, Object.class));
            outputter = binder.construct("jdomXmlOutputter.ctor", MethodType.methodType(Object.class));
            pretty = binder.staticCall("jdomFormat.getPrettyFormat", MethodType.methodType(Object.class));
            indent = binder.virtual(
                    "jdomFormat.setIndent", MethodType.methodType(Object.class, Object.class, String.class));
            setFormat = binder.virtual(
                    "jdomXmlOutputter.setFormat", MethodType.methodType(void.class, Object.class, Object.class));
            output = binder.virtual(
                    "jdomXmlOutputter.output",
                    MethodType.methodType(void.class, Object.class, Object.class, OutputStream.class));
            Object archiveFormatInstance = binder.getter("archiveFormat.instance", MethodType.methodType(Object.class))
                    .invokeExact();
            mainTag = (String)
                    binder.virtual("archiveFormat.getTagMainXml", MethodType.methodType(String.class, Object.class))
                            .invokeExact(archiveFormatInstance);
            unit = binder.getter("kotlinUnit.instance", MethodType.methodType(Object.class))
                    .invokeExact();
        }

        void write(Object writer, Object document, Object compression) throws Throwable {
            if (!documentType.isInstance(document) || !compressionType.isInstance(compression))
                throw new IllegalArgumentException("native payload types");
            Object callback = Proxy.newProxyInstance(
                    function.getClassLoader(), new Class<?>[] {function}, (proxy, method, args) -> {
                        if (method.getName().equals("invoke") && args != null && args.length == 2) {
                            if (!(args[0] instanceof String) || !(args[1] instanceof OutputStream stream))
                                throw new IllegalArgumentException("archive callback");
                            Object xml = outputter.invokeExact();
                            Object format = pretty.invokeExact();
                            Object ignoredFormat = indent.invokeExact(format, "");
                            setFormat.invokeExact(xml, format);
                            // ArchiveWriter owns the compression stream. Flush, but never close it here.
                            var buffered = new BufferedOutputStream(stream, 65536);
                            output.invokeExact(xml, document, (OutputStream) buffered);
                            buffered.flush();
                            return unit;
                        }
                        return switch (method.getName()) {
                            case "toString" -> "NativeXmlStreamingCallback";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    });
            String ignoredEntry = (String)
                    addEntry.invokeExact(fileWriter.invokeExact(writer), "main.xml", mainTag, compression, callback);
        }
    }
}
