package dev.turboism.adapter.cubism.optimization.modelupdate;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.json.RuntimeJson;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Stateless helper shared by model-update bridges for form-digest assembly, erased virtual
 * {@link MethodHandle} resolution, and offline probe JSONL diagnostics.
 */
public final class ModelUpdateBridgeSupport {

    /** Host class name for {@code CArtMeshForm}. */
    public static final String ART_MESH_FORM = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm";
    /** Host class name for {@code CArtPathForm}. */
    public static final String ART_PATH_FORM = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm";

    private static final String PP = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint";
    private static final String SP = "com.live2d.graphics.splineCurve.CSplineCurvePoint";
    private static final String GV = "com.live2d.graphics3d.type.GVector2";
    private static final int MAX_FAILURE_FRAMES = 4;
    private static final int FAILURE_DESCRIPTION_CAPACITY = 256;

    private ModelUpdateBridgeSupport() {}

    /**
     * Assembles a {@link DrawableFormDigest} by looking up the 10 reviewed form-geometry getters
     * in canonical order.
     *
     * @param meshFormType loaded {@code CArtMeshForm} class
     * @param pathFormType loaded {@code CArtPathForm} class
     * @param handleLookup lookup resolving {@code (owner, methodName)} to a bound handle
     * @return assembled {@link DrawableFormDigest}
     */
    public static DrawableFormDigest createFormDigest(
            final Class<?> meshFormType,
            final Class<?> pathFormType,
            final BiFunction<String, String, MethodHandle> handleLookup) {
        Objects.requireNonNull(handleLookup, "handleLookup");
        return new DrawableFormDigest(
                meshFormType,
                pathFormType,
                handleLookup.apply(ART_MESH_FORM, "getPositions"),
                handleLookup.apply(ART_PATH_FORM, "getPositions"),
                handleLookup.apply(PP, "getCurvePointPosition"),
                handleLookup.apply(PP, "getWidth"),
                handleLookup.apply(PP, "getOpacity"),
                handleLookup.apply(SP, "getPoint"),
                handleLookup.apply(SP, "getStartVelocity"),
                handleLookup.apply(SP, "getEndVelocity"),
                handleLookup.apply(GV, "getX"),
                handleLookup.apply(GV, "getY"));
    }

    /**
     * Finds a reviewed dependency entry by {@code owner} and {@code name}.
     *
     * @param dependencies declared dependency list
     * @param ownerOf extractor for dependency owner class name
     * @param nameOf extractor for dependency method name
     * @param owner expected owner class name
     * @param name expected method name
     * @param rejectAmbiguous when {@code true}, throws if more than one entry matches
     * @param <D> dependency record type
     * @return matching dependency entry
     * @throws IllegalArgumentException when no entry matches or multiple entries match under
     *     {@code rejectAmbiguous}
     */
    public static <D> D findDep(
            final List<D> dependencies,
            final Function<D, String> ownerOf,
            final Function<D, String> nameOf,
            final String owner,
            final String name,
            final boolean rejectAmbiguous) {
        Objects.requireNonNull(dependencies, "dependencies");
        Objects.requireNonNull(ownerOf, "ownerOf");
        Objects.requireNonNull(nameOf, "nameOf");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        D found = null;
        for (final D dep : dependencies) {
            if (owner.equals(ownerOf.apply(dep)) && name.equals(nameOf.apply(dep))) {
                if (!rejectAmbiguous) {
                    return dep;
                }
                if (found != null) {
                    throw new IllegalArgumentException("ambiguous dependency " + owner + "." + name);
                }
                found = dep;
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("undeclared dependency " + owner + "." + name);
        }
        return found;
    }

    /**
     * Finds a reviewed dependency entry by exact {@code owner}, {@code name}, and JVM method
     * {@code descriptor}.
     *
     * @param dependencies declared dependency list
     * @param ownerOf extractor for dependency owner class name
     * @param nameOf extractor for dependency method name
     * @param descriptorOf extractor for dependency JVM method descriptor
     * @param owner expected owner class name
     * @param name expected method name
     * @param descriptor expected JVM method descriptor
     * @param <D> dependency record type
     * @return matching dependency entry
     * @throws IllegalArgumentException when no entry matches
     */
    public static <D> D findDep(
            final List<D> dependencies,
            final Function<D, String> ownerOf,
            final Function<D, String> nameOf,
            final Function<D, String> descriptorOf,
            final String owner,
            final String name,
            final String descriptor) {
        Objects.requireNonNull(dependencies, "dependencies");
        Objects.requireNonNull(ownerOf, "ownerOf");
        Objects.requireNonNull(nameOf, "nameOf");
        Objects.requireNonNull(descriptorOf, "descriptorOf");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        for (final D dep : dependencies) {
            if (owner.equals(ownerOf.apply(dep))
                    && name.equals(nameOf.apply(dep))
                    && descriptor.equals(descriptorOf.apply(dep))) {
                return dep;
            }
        }
        throw new IllegalArgumentException("undeclared dependency " + owner + "." + name + descriptor);
    }

    /**
     * Resolves every declared virtual dependency method against {@code loader} with its erased
     * invocation shape.
     *
     * @param dependencies declared dependency list
     * @param ownerOf extractor for dependency owner class name
     * @param nameOf extractor for dependency method name
     * @param descriptorOf extractor for dependency JVM method descriptor
     * @param loader host class loader
     * @param <D> dependency record type
     * @return immutable map from dependency entry to resolved {@link MethodHandle}
     * @throws ReflectiveOperationException when any host type or method cannot be resolved
     */
    public static <D> Map<D, MethodHandle> resolveVirtualHandles(
            final List<D> dependencies,
            final Function<D, String> ownerOf,
            final Function<D, String> nameOf,
            final Function<D, String> descriptorOf,
            final ClassLoader loader)
            throws ReflectiveOperationException {
        Objects.requireNonNull(dependencies, "dependencies");
        Objects.requireNonNull(ownerOf, "ownerOf");
        Objects.requireNonNull(nameOf, "nameOf");
        Objects.requireNonNull(descriptorOf, "descriptorOf");
        Objects.requireNonNull(loader, "loader");
        final Map<D, MethodHandle> handles = new HashMap<>();
        for (final D dep : dependencies) {
            final String descriptor = descriptorOf.apply(dep);
            final Class<?> owner = HostClassCache.load(loader, HostHandles.toBinaryName(ownerOf.apply(dep)), false);
            final Method method = findVerifiedMethod(owner, nameOf.apply(dep), descriptor, loader);
            handles.put(dep, HostHandles.virtual(method, invokedType(descriptor, loader)));
        }
        return Map.copyOf(handles);
    }

    private static Method findVerifiedMethod(
            final Class<?> owner, final String name, final String descriptor, final ClassLoader loader)
            throws NoSuchMethodException {
        final int arity =
                MethodType.fromMethodDescriptorString(descriptor, loader).parameterCount();
        for (final Method candidate : MethodHandleCache.declaredOverloads(owner, name, arity)) {
            if (MethodType.methodType(candidate.getReturnType(), candidate.getParameterTypes())
                    .descriptorString()
                    .equals(descriptor)) {
                return candidate;
            }
        }
        for (final Method candidate : MethodHandleCache.overloads(owner, name, arity)) {
            if (MethodType.methodType(candidate.getReturnType(), candidate.getParameterTypes())
                    .descriptorString()
                    .equals(descriptor)) {
                return candidate;
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + name + descriptor);
    }

    /**
     * Erased {@code (Object receiver, Object...)} call shape of one reviewed dependency descriptor.
     *
     * <p>The reviewed table pins every host parameter type exactly, so the descriptor is the only
     * acceptance rule; the bridge then calls each getter on one erased shape and keeps a primitive
     * return primitive.</p>
     *
     * @param descriptor JVM method descriptor
     * @param loader class loader used to parse descriptor types
     * @return erased {@link MethodType} preserving primitive return types
     */
    public static MethodType invokedType(final String descriptor, final ClassLoader loader) {
        final MethodType declared = MethodType.fromMethodDescriptorString(descriptor, loader);
        final Class<?>[] erased = new Class<?>[declared.parameterCount() + 1];
        Arrays.fill(erased, Object.class);
        final Class<?> type = declared.returnType();
        return MethodType.methodType(type.isPrimitive() ? type : Object.class, erased);
    }

    /**
     * Appends optional {@code postDigest} and {@code error} JSON fields to a probe line builder.
     *
     * @param json target JSON object builder
     * @param post optional post-frame digest bytes
     * @param failure optional failure to format and escape
     */
    public static void appendPostAndError(final StringBuilder json, final byte[] post, final Throwable failure) {
        Objects.requireNonNull(json, "json");
        if (post != null) {
            json.append(",\"postDigest\":\"")
                    .append(HexFormat.of().formatHex(post))
                    .append('\"');
        }
        if (failure != null) {
            json.append(",\"error\":\"")
                    .append(escapeJson(describeFailure(failure)))
                    .append('\"');
        }
    }

    /**
     * Appends one probe diagnostic JSON line to the file named by {@code propertyName}.
     *
     * <p>Missing or blank property values are skipped silently without invoking
     * {@code jsonLineSupplier}. Non-fatal failures invoke {@code onFailure} without propagating;
     * fatal {@link Error}s are rethrown immediately.</p>
     *
     * @param propertyName system property holding the destination file path
     * @param jsonLineSupplier lazy supplier producing the serialized JSON line (including trailing
     *     newline)
     * @param onFailure optional callback invoked when a non-fatal write failure occurs
     */
    public static void appendProbeLine(
            final String propertyName,
            final Supplier<? extends CharSequence> jsonLineSupplier,
            final Runnable onFailure) {
        Objects.requireNonNull(propertyName, "propertyName");
        Objects.requireNonNull(jsonLineSupplier, "jsonLineSupplier");
        try {
            final String path = System.getProperty(propertyName);
            if (path == null || path.isBlank()) {
                return;
            }
            Files.writeString(
                    Path.of(path),
                    jsonLineSupplier.get(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            if (onFailure != null) {
                onFailure.run();
            }
        }
    }

    /**
     * Formats an exception class/message plus up to the top 4 stack frames for offline diagnosis.
     *
     * @param failure throwable to describe
     * @return formatted diagnostic string
     */
    public static String describeFailure(final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        final StringBuilder text = new StringBuilder(FAILURE_DESCRIPTION_CAPACITY).append(failure);
        final StackTraceElement[] trace = failure.getStackTrace();
        for (int i = 0; i < Math.min(trace.length, MAX_FAILURE_FRAMES); i++) {
            text.append(" @ ").append(trace[i]);
        }
        return text.toString();
    }

    /**
     * Escapes quotes, backslashes, and control characters for inline JSON string fields via
     * {@link RuntimeJson#escapeString(String)}.
     *
     * @param text raw string
     * @return escaped string
     */
    public static String escapeJson(final String text) {
        if (text == null) {
            return "";
        }
        return RuntimeJson.escapeString(text);
    }
}
