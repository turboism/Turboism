package dev.turboism.adapter.cubism.optimization.camera;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.core.reflect.HostAccessorFactory;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Caches {@code GCamera.getWorldToCameraMatrix()} results across bounded ancestor hierarchies whose
 * position, Euler angles, and scale bits remain identical.
 */
public final class CameraMatrixCacheBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.cameraMatrixCache";

    /** Property key for the {@code Function<Object, Object>} cache lookup callback. */
    public static final String GET_PROPERTY = "turboism.camera-matrix.get";

    /** Property key for the {@code BiFunction<Object, Object, Object>} cache store callback. */
    public static final String PUT_PROPERTY = "turboism.camera-matrix.put";

    /** Property key exposing diagnostic counters. */
    public static final String STATS_PROPERTY = "turboism.camera-matrix.stats";

    private static final int CACHE_CAPACITY = 8;
    private static final int MAX_ANCESTOR_DEPTH = 4;
    private static final int LEVEL_STRIDE = 10;
    private static final int STATE_LENGTH = MAX_ANCESTOR_DEPTH * LEVEL_STRIDE;
    private static final AtomicInteger COMPILED_CLASS_SEQUENCE = new AtomicInteger();
    private static final String JAVA_OBJECT_OWNER = "java/lang/Object";
    private static final String BI_PREDICATE_OWNER = "java/util/function/BiPredicate";
    private static final String VAR_HANDLE_OWNER = "java/lang/invoke/VarHandle";
    private static final String VAR_HANDLE_DESCRIPTOR = "Ljava/lang/invoke/VarHandle;";
    private static final String STATIC_MATRIX_FIELD_NAME = "staticMatrix";
    private static final String CONSTRUCTOR_NAME = "<init>";
    private static final String VOID_OBJECT_CTOR = "()V";
    private static final String ACCESSOR_CTOR_DESCRIPTOR = "(Ljava/lang/invoke/VarHandle;)V";
    private static final String TEST_METHOD = "test";
    private static final String TEST_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String ARRAYS_OWNER = "java/util/Arrays";
    private static final String SYSTEM_OWNER = "java/lang/System";
    private static final String FLOAT_OWNER = "java/lang/Float";
    private static final int VAR_SELF = 0;
    private static final int VAR_CAMERA = 1;
    private static final int VAR_OUT_BITS = 2;
    private static final int VAR_TRANSFORM = 3;
    private static final int VAR_ENTITY = 4;
    private static final int VAR_DEPTH = 5;
    private static final int VAR_BASE = 6;
    private static final int VAR_POS = 7;
    private static final int VAR_EULER = 8;
    private static final int VAR_SCALE = 9;
    private static final int POS_X_OFFSET = 1;
    private static final int POS_Y_OFFSET = 2;
    private static final int POS_Z_OFFSET = 3;
    private static final int EULER_X_OFFSET = 4;
    private static final int EULER_Y_OFFSET = 5;
    private static final int EULER_Z_OFFSET = 6;
    private static final int SCALE_X_OFFSET = 7;
    private static final int SCALE_Y_OFFSET = 8;
    private static final int SCALE_Z_OFFSET = 9;

    private final MethodHandle cameraTransformHandle;
    private final MethodHandle transformEntityHandle;
    private final MethodHandle entityParentHandle;
    private final MethodHandle entityTransformHandle;
    private final MethodHandle staticMatrixHandle;
    private final MethodHandle positionHandle;
    private final MethodHandle eulerAnglesHandle;
    private final MethodHandle scaleHandle;
    private final MethodHandle vecXHandle;
    private final MethodHandle vecYHandle;
    private final MethodHandle vecZHandle;
    private final BiPredicate<Object, int[]> compiledHierarchyReader;

    private final AtomicBoolean active = new AtomicBoolean();
    private final AtomicReference<CacheEntry> lastHit = new AtomicReference<>();
    private final AtomicReference<CacheEntry[]> table = new AtomicReference<>(new CacheEntry[CACHE_CAPACITY]);
    private final ThreadLocal<LookupScratch> lookupScratch = ThreadLocal.withInitial(LookupScratch::new);

    private final Function<Object, Object> getCallback = this::lookup;
    private final BiFunction<Object, Object, Object> putCallback = this::store;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;

    private Properties installedProperties;
    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();
    private final LongAdder observerFailures = new LongAdder();

    /**
     * Resolves exact-typed method handles on the admitted host class loader.
     *
     * @param loader admitted host class loader
     * @throws ReflectiveOperationException when any reviewed member is unavailable
     */
    public CameraMatrixCacheBridge(final ClassLoader loader) throws ReflectiveOperationException {
        final HostHandleBinder binder = HostHandleBinder.forLoader("camera-matrix-cache", loader);
        final Class<?> cameraType = binder.loadClass("camera");
        final Class<?> transformType = binder.loadClass("transform");
        final Class<?> entityType = binder.loadClass("entity");
        final Class<?> vectorType = binder.loadClass("vector3");
        final MethodType objectUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType floatUnary = MethodType.methodType(float.class, Object.class);

        cameraTransformHandle = binder.virtual(cameraType, "cameraGetTransform", objectUnary);
        transformEntityHandle = binder.virtual(transformType, "transformGetEntity", objectUnary);
        entityParentHandle = binder.virtual(entityType, "entityGetParentEntity", objectUnary);
        entityTransformHandle = binder.virtual(entityType, "entityGetTransform", objectUnary);
        staticMatrixHandle = binder.getter(transformType, "transformStaticMatrix", objectUnary);
        positionHandle = binder.virtual(transformType, "transformGetPosition", objectUnary);
        eulerAnglesHandle = binder.virtual(transformType, "transformGetEulerAngles", objectUnary);
        scaleHandle = binder.virtual(transformType, "transformGetScale", objectUnary);
        vecXHandle = binder.virtual(vectorType, "vector3GetX", floatUnary);
        vecYHandle = binder.virtual(vectorType, "vector3GetY", floatUnary);
        vecZHandle = binder.virtual(vectorType, "vector3GetZ", floatUnary);
        compiledHierarchyReader = compileHierarchyReader(loader, cameraType, transformType, entityType, vectorType);
    }

    boolean usesCompiledReader() {
        return compiledHierarchyReader != null;
    }

    /** Publishes the camera-matrix lookup and store callbacks into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException("camera matrix cache already installed");
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(GET_PROPERTY)
                    || properties.containsKey(PUT_PROPERTY)
                    || properties.containsKey(STATS_PROPERTY)) {
                throw new IllegalStateException("camera matrix cache slots occupied");
            }
            HostSlotRegistry.put(properties, GET_PROPERTY, getCallback);
            HostSlotRegistry.put(properties, PUT_PROPERTY, putCallback);
            HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
            installedProperties = properties;
            clearEntries();
            OptimizationRuntimeSignals.setCameraMatrixCacheGetter(getCallback);
            active.set(true);
        }
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) {
            return;
        }
        OptimizationRuntimeSignals.clearCameraMatrixCacheGetter(getCallback);
        clearEntries();
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, GET_PROPERTY, getCallback);
                HostSlotRegistry.remove(properties, PUT_PROPERTY, putCallback);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
            }
        }
    }

    /** Returns an immutable snapshot of cache counters. */
    public Map<String, Long> snapshot() {
        final long hitCount = hits.sum();
        final long missCount = misses.sum();
        return Map.of(
                "lookups",
                hitCount + missCount,
                "hits",
                hitCount,
                "misses",
                missCount,
                "observerFailures",
                observerFailures.sum());
    }

    private void clearEntries() {
        table.set(new CacheEntry[CACHE_CAPACITY]);
        lastHit.set(null);
    }

    private Object lookup(final Object camera) {
        final LookupScratch scratch = lookupScratch.get();
        if (!active.get() || camera == null) {
            scratch.clearPending();
            misses.increment();
            return null;
        }
        try {
            final int[] bits = scratch.bits;
            if (!readCameraHierarchyState(camera, bits)) {
                scratch.clearPending();
                misses.increment();
                return null;
            }
            final CacheEntry mru = lastHit.getAcquire();
            if (mru != null && mru.matches(camera, bits)) {
                scratch.clearPending();
                hits.increment();
                return mru.matrix;
            }
            final CacheEntry[] entries = table.getAcquire();
            for (int slot = 0; slot < entries.length; slot++) {
                final CacheEntry entry = entries[slot];
                if (entry != null && entry != mru && entry.matches(camera, bits)) {
                    lastHit.setRelease(entry);
                    scratch.clearPending();
                    hits.increment();
                    return entry.matrix;
                }
            }
            scratch.markPending(camera);
            misses.increment();
            return null;
        } catch (final Throwable failure) {
            scratch.clearPending();
            FatalErrors.rethrowIfFatal(failure);
            observerFailures.increment();
            misses.increment();
            return null;
        }
    }

    private Object store(final Object camera, final Object matrix) {
        final LookupScratch scratch = lookupScratch.get();
        final boolean reusePending = scratch.consumePending(camera);
        if (!active.get() || camera == null || matrix == null) {
            return matrix;
        }
        try {
            final int[] bits = scratch.bits;
            if (!reusePending && !readCameraHierarchyState(camera, bits)) {
                return matrix;
            }
            final int[] snapshotBits = Arrays.copyOf(bits, STATE_LENGTH);
            synchronized (this) {
                if (!active.get()) {
                    return matrix;
                }
                final CacheEntry[] current = table.getPlain();
                int targetSlot = -1;
                int firstAvailableSlot = -1;
                for (int slot = 0; slot < CACHE_CAPACITY; slot++) {
                    final CacheEntry existing = current[slot];
                    if (existing != null) {
                        final Object refCamera = existing.cameraRef.get();
                        if (refCamera == camera) {
                            targetSlot = slot;
                            break;
                        }
                        if (firstAvailableSlot < 0 && refCamera == null) {
                            firstAvailableSlot = slot;
                        }
                    } else if (firstAvailableSlot < 0) {
                        firstAvailableSlot = slot;
                    }
                }
                final WeakReference<Object> cameraRef;
                if (targetSlot >= 0) {
                    cameraRef = current[targetSlot].cameraRef;
                } else {
                    targetSlot = firstAvailableSlot >= 0 ? firstAvailableSlot : 0;
                    cameraRef = new WeakReference<>(camera);
                }
                final CacheEntry entry = new CacheEntry(cameraRef, snapshotBits, matrix);
                final CacheEntry[] updated = Arrays.copyOf(current, CACHE_CAPACITY);
                updated[targetSlot] = entry;
                table.setRelease(updated);
                lastHit.setRelease(entry);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observerFailures.increment();
        }
        return matrix;
    }

    WeakReference<?> cameraRefAt(final int slot) {
        final CacheEntry entry = table.getAcquire()[slot];
        return entry == null ? null : entry.cameraRef;
    }

    private static final class CacheEntry {
        private final WeakReference<Object> cameraRef;
        private final int[] stateBits;
        private final Object matrix;

        private CacheEntry(final WeakReference<Object> cameraRef, final int[] stateBits, final Object matrix) {
            this.cameraRef = cameraRef;
            this.stateBits = stateBits;
            this.matrix = matrix;
        }

        private boolean matches(final Object camera, final int[] bits) {
            return cameraRef.get() == camera && Arrays.equals(stateBits, bits);
        }
    }

    private static final class LookupScratch {
        private final int[] bits = new int[STATE_LENGTH];
        private Object pendingCamera;
        private boolean pendingValid;

        private void markPending(final Object camera) {
            pendingCamera = camera;
            pendingValid = true;
        }

        private boolean consumePending(final Object camera) {
            final boolean matched = pendingValid && pendingCamera == camera && camera != null;
            pendingCamera = null;
            pendingValid = false;
            return matched;
        }

        private void clearPending() {
            pendingCamera = null;
            pendingValid = false;
        }
    }

    private boolean readCameraHierarchyState(final Object camera, final int[] outBits) throws Throwable {
        if (compiledHierarchyReader != null) {
            return compiledHierarchyReader.test(camera, outBits);
        }
        return readCameraHierarchyStateHandles(camera, outBits);
    }

    private boolean readCameraHierarchyStateHandles(final Object camera, final int[] outBits) throws Throwable {
        Object transform = (Object) cameraTransformHandle.invokeExact(camera);
        if (transform == null) {
            return false;
        }
        Object entity = (Object) transformEntityHandle.invokeExact(transform);
        if (entity == null) {
            return false;
        }
        Arrays.fill(outBits, 0);
        for (int depth = 0; depth < MAX_ANCESTOR_DEPTH; depth++) {
            if ((Object) staticMatrixHandle.invokeExact(transform) != null) {
                return false;
            }
            if (!writeTransformState(entity, transform, outBits, depth * LEVEL_STRIDE)) {
                return false;
            }
            entity = (Object) entityParentHandle.invokeExact(entity);
            if (entity == null) {
                return true;
            }
            transform = (Object) entityTransformHandle.invokeExact(entity);
            if (transform == null) {
                return false;
            }
        }
        return false;
    }

    private static BiPredicate<Object, int[]> compileHierarchyReader(
            final ClassLoader loader,
            final Class<?> cameraType,
            final Class<?> transformType,
            final Class<?> entityType,
            final Class<?> vectorType) {
        if (loader == null
                || !isPublicHierarchy(cameraType, transformType, entityType, vectorType)
                || !hasPublicAccessors(cameraType, transformType, entityType, vectorType)) {
            return null;
        }
        try {
            final Field staticField = findDeclaredField(transformType, CameraMatrixCacheTarget.STATIC_MATRIX_FIELD);
            if (staticField == null) {
                return null;
            }
            final Class<?> fieldOwner = staticField.getDeclaringClass();
            final VarHandle staticMatrixVarHandle = MethodHandles.privateLookupIn(fieldOwner, MethodHandles.lookup())
                    .findVarHandle(fieldOwner, staticField.getName(), staticField.getType());
            final String internalName = HostAccessorFactory.hiddenClassName(
                    cameraType, "CameraTransformStateReader$" + COMPILED_CLASS_SEQUENCE.incrementAndGet());
            final ClassWriter writer = HostClassWriters.newFrameWriter(loader);
            writer.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                    internalName,
                    null,
                    JAVA_OBJECT_OWNER,
                    new String[] {BI_PREDICATE_OWNER});
            writer.visitField(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                            STATIC_MATRIX_FIELD_NAME,
                            VAR_HANDLE_DESCRIPTOR,
                            null,
                            null)
                    .visitEnd();
            emitAccessorConstructor(writer, internalName);
            emitTestBridge(writer, internalName);
            emitTypedTest(writer, internalName, cameraType, transformType, entityType, vectorType, fieldOwner);
            writer.visitEnd();
            // Generated bytecode accessor class explicitly implements BiPredicate<Object, int[]>.
            @SuppressWarnings("unchecked")
            final BiPredicate<Object, int[]> instance = HostAccessorFactory.defineHiddenInstance(
                    cameraType,
                    writer.toByteArray(),
                    BiPredicate.class,
                    MethodType.methodType(void.class, VarHandle.class),
                    staticMatrixVarHandle);
            return instance;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static boolean isPublicHierarchy(
            final Class<?> cameraType,
            final Class<?> transformType,
            final Class<?> entityType,
            final Class<?> vectorType) {
        return isAccessiblePublic(cameraType)
                && isAccessiblePublic(transformType)
                && isAccessiblePublic(entityType)
                && isAccessiblePublic(vectorType);
    }

    private static boolean isAccessiblePublic(final Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getEnclosingClass()) {
            if (!Modifier.isPublic(current.getModifiers())) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasPublicAccessors(
            final Class<?> cameraType,
            final Class<?> transformType,
            final Class<?> entityType,
            final Class<?> vectorType) {
        return hasPublicMethod(
                        cameraType,
                        CameraMatrixCacheTarget.GET_TRANSFORM_METHOD,
                        CameraMatrixCacheTarget.GET_TRANSFORM_DESCRIPTOR)
                && hasPublicMethod(
                        transformType,
                        CameraMatrixCacheTarget.GET_ENTITY_METHOD,
                        CameraMatrixCacheTarget.GET_ENTITY_DESCRIPTOR)
                && hasPublicMethod(
                        entityType,
                        CameraMatrixCacheTarget.GET_PARENT_ENTITY_METHOD,
                        CameraMatrixCacheTarget.GET_PARENT_ENTITY_DESCRIPTOR)
                && hasPublicMethod(
                        entityType,
                        CameraMatrixCacheTarget.GET_TRANSFORM_METHOD,
                        CameraMatrixCacheTarget.GET_TRANSFORM_DESCRIPTOR)
                && hasPublicMethod(
                        transformType,
                        CameraMatrixCacheTarget.GET_POSITION_METHOD,
                        CameraMatrixCacheTarget.VECTOR3_GETTER_DESCRIPTOR)
                && hasPublicMethod(
                        transformType,
                        CameraMatrixCacheTarget.GET_EULER_ANGLES_METHOD,
                        CameraMatrixCacheTarget.VECTOR3_GETTER_DESCRIPTOR)
                && hasPublicMethod(
                        transformType,
                        CameraMatrixCacheTarget.GET_SCALE_METHOD,
                        CameraMatrixCacheTarget.VECTOR3_GETTER_DESCRIPTOR)
                && hasPublicMethod(
                        vectorType,
                        CameraMatrixCacheTarget.GET_X_METHOD,
                        CameraMatrixCacheTarget.FLOAT_GETTER_DESCRIPTOR)
                && hasPublicMethod(
                        vectorType,
                        CameraMatrixCacheTarget.GET_Y_METHOD,
                        CameraMatrixCacheTarget.FLOAT_GETTER_DESCRIPTOR)
                && hasPublicMethod(
                        vectorType,
                        CameraMatrixCacheTarget.GET_Z_METHOD,
                        CameraMatrixCacheTarget.FLOAT_GETTER_DESCRIPTOR);
    }

    private static boolean hasPublicMethod(final Class<?> owner, final String name, final String descriptor) {
        for (final Method candidate : owner.getMethods()) {
            if (candidate.getName().equals(name)
                    && Modifier.isPublic(candidate.getModifiers())
                    && isAccessiblePublic(candidate.getDeclaringClass())
                    && Type.getMethodDescriptor(candidate).equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    private static Field findDeclaredField(final Class<?> owner, final String name) {
        try {
            return MethodHandleCache.declaredFieldUp(owner, name);
        } catch (final NoSuchFieldException ignored) {
            return null;
        }
    }

    private static void emitAccessorConstructor(final ClassWriter writer, final String owner) {
        final MethodVisitor mv =
                writer.visitMethod(Opcodes.ACC_PUBLIC, CONSTRUCTOR_NAME, ACCESSOR_CTOR_DESCRIPTOR, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, VAR_SELF);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, JAVA_OBJECT_OWNER, CONSTRUCTOR_NAME, VOID_OBJECT_CTOR, false);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_SELF);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, owner, STATIC_MATRIX_FIELD_NAME, VAR_HANDLE_DESCRIPTOR);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitTestBridge(final ClassWriter writer, final String owner) {
        final MethodVisitor mv = writer.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC,
                TEST_METHOD,
                TEST_DESCRIPTOR,
                null,
                null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, VAR_SELF);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_CAMERA);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_OUT_BITS);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "[I");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, TEST_METHOD, "(Ljava/lang/Object;[I)Z", false);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitTypedTest(
            final ClassWriter writer,
            final String internalName,
            final Class<?> cameraType,
            final Class<?> transformType,
            final Class<?> entityType,
            final Class<?> vectorType,
            final Class<?> staticFieldOwner) {
        final String cameraOwner = Type.getInternalName(cameraType);
        final String transformOwner = Type.getInternalName(transformType);
        final String entityOwner = Type.getInternalName(entityType);
        final String vectorOwner = Type.getInternalName(vectorType);
        final String fieldOwner = Type.getInternalName(staticFieldOwner);
        final MethodVisitor mv =
                writer.visitMethod(Opcodes.ACC_PUBLIC, TEST_METHOD, "(Ljava/lang/Object;[I)Z", null, null);
        mv.visitCode();
        final Label loopStart = new Label(), returnTrue = new Label(), returnFalse = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, VAR_CAMERA);
        mv.visitTypeInsn(Opcodes.CHECKCAST, cameraOwner);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                cameraOwner,
                CameraMatrixCacheTarget.GET_TRANSFORM_METHOD,
                CameraMatrixCacheTarget.GET_TRANSFORM_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, VAR_TRANSFORM);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_TRANSFORM);
        mv.visitJumpInsn(Opcodes.IFNULL, returnFalse);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_TRANSFORM);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                transformOwner,
                CameraMatrixCacheTarget.GET_ENTITY_METHOD,
                CameraMatrixCacheTarget.GET_ENTITY_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, VAR_ENTITY);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_ENTITY);
        mv.visitJumpInsn(Opcodes.IFNULL, returnFalse);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_OUT_BITS);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, ARRAYS_OWNER, "fill", "([II)V", false);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, VAR_DEPTH);
        mv.visitLabel(loopStart);
        mv.visitVarInsn(Opcodes.ILOAD, VAR_DEPTH);
        mv.visitIntInsn(Opcodes.BIPUSH, MAX_ANCESTOR_DEPTH);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, returnFalse);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_SELF);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, STATIC_MATRIX_FIELD_NAME, VAR_HANDLE_DESCRIPTOR);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_TRANSFORM);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, VAR_HANDLE_OWNER, "get", "(L" + fieldOwner + ";)Ljava/lang/Object;", false);
        mv.visitJumpInsn(Opcodes.IFNONNULL, returnFalse);
        emitVectorRead(mv, transformOwner, CameraMatrixCacheTarget.GET_POSITION_METHOD, VAR_POS, returnFalse);
        emitVectorRead(mv, transformOwner, CameraMatrixCacheTarget.GET_EULER_ANGLES_METHOD, VAR_EULER, returnFalse);
        emitVectorRead(mv, transformOwner, CameraMatrixCacheTarget.GET_SCALE_METHOD, VAR_SCALE, returnFalse);
        mv.visitVarInsn(Opcodes.ILOAD, VAR_DEPTH);
        mv.visitIntInsn(Opcodes.BIPUSH, LEVEL_STRIDE);
        mv.visitInsn(Opcodes.IMUL);
        mv.visitVarInsn(Opcodes.ISTORE, VAR_BASE);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_OUT_BITS);
        mv.visitVarInsn(Opcodes.ILOAD, VAR_BASE);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_ENTITY);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, SYSTEM_OWNER, "identityHashCode", "(Ljava/lang/Object;)I", false);
        mv.visitInsn(Opcodes.IASTORE);
        emitVectorBits(mv, vectorOwner, VAR_POS, POS_X_OFFSET, POS_Y_OFFSET, POS_Z_OFFSET);
        emitVectorBits(mv, vectorOwner, VAR_EULER, EULER_X_OFFSET, EULER_Y_OFFSET, EULER_Z_OFFSET);
        emitVectorBits(mv, vectorOwner, VAR_SCALE, SCALE_X_OFFSET, SCALE_Y_OFFSET, SCALE_Z_OFFSET);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_ENTITY);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                entityOwner,
                CameraMatrixCacheTarget.GET_PARENT_ENTITY_METHOD,
                CameraMatrixCacheTarget.GET_PARENT_ENTITY_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, VAR_ENTITY);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_ENTITY);
        mv.visitJumpInsn(Opcodes.IFNULL, returnTrue);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_ENTITY);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                entityOwner,
                CameraMatrixCacheTarget.GET_TRANSFORM_METHOD,
                CameraMatrixCacheTarget.GET_TRANSFORM_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, VAR_TRANSFORM);
        mv.visitVarInsn(Opcodes.ALOAD, VAR_TRANSFORM);
        mv.visitJumpInsn(Opcodes.IFNULL, returnFalse);
        mv.visitIincInsn(VAR_DEPTH, 1);
        mv.visitJumpInsn(Opcodes.GOTO, loopStart);
        mv.visitLabel(returnTrue);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(returnFalse);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitVectorRead(
            final MethodVisitor mv,
            final String transformOwner,
            final String getter,
            final int localSlot,
            final Label onNull) {
        mv.visitVarInsn(Opcodes.ALOAD, VAR_TRANSFORM);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                transformOwner,
                getter,
                CameraMatrixCacheTarget.VECTOR3_GETTER_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, localSlot);
        mv.visitVarInsn(Opcodes.ALOAD, localSlot);
        mv.visitJumpInsn(Opcodes.IFNULL, onNull);
    }

    private static void emitVectorBits(
            final MethodVisitor mv,
            final String vectorOwner,
            final int vectorLocal,
            final int xOffset,
            final int yOffset,
            final int zOffset) {
        emitComponentBits(mv, vectorOwner, vectorLocal, CameraMatrixCacheTarget.GET_X_METHOD, xOffset);
        emitComponentBits(mv, vectorOwner, vectorLocal, CameraMatrixCacheTarget.GET_Y_METHOD, yOffset);
        emitComponentBits(mv, vectorOwner, vectorLocal, CameraMatrixCacheTarget.GET_Z_METHOD, zOffset);
    }

    private static void emitComponentBits(
            final MethodVisitor mv,
            final String vectorOwner,
            final int vectorLocal,
            final String componentGetter,
            final int offset) {
        mv.visitVarInsn(Opcodes.ALOAD, VAR_OUT_BITS);
        mv.visitVarInsn(Opcodes.ILOAD, VAR_BASE);
        mv.visitIntInsn(Opcodes.BIPUSH, offset);
        mv.visitInsn(Opcodes.IADD);
        mv.visitVarInsn(Opcodes.ALOAD, vectorLocal);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                vectorOwner,
                componentGetter,
                CameraMatrixCacheTarget.FLOAT_GETTER_DESCRIPTOR,
                false);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, FLOAT_OWNER, "floatToRawIntBits", "(F)I", false);
        mv.visitInsn(Opcodes.IASTORE);
    }

    private boolean writeTransformState(
            final Object entity, final Object transform, final int[] outBits, final int base) throws Throwable {
        final Object position = (Object) positionHandle.invokeExact(transform);
        final Object euler = (Object) eulerAnglesHandle.invokeExact(transform);
        final Object scale = (Object) scaleHandle.invokeExact(transform);
        if (position == null || euler == null || scale == null) {
            return false;
        }
        outBits[base] = System.identityHashCode(entity);
        outBits[base + 1] = Float.floatToRawIntBits((float) vecXHandle.invokeExact(position));
        outBits[base + 2] = Float.floatToRawIntBits((float) vecYHandle.invokeExact(position));
        outBits[base + 3] = Float.floatToRawIntBits((float) vecZHandle.invokeExact(position));
        outBits[base + 4] = Float.floatToRawIntBits((float) vecXHandle.invokeExact(euler));
        outBits[base + 5] = Float.floatToRawIntBits((float) vecYHandle.invokeExact(euler));
        outBits[base + 6] = Float.floatToRawIntBits((float) vecZHandle.invokeExact(euler));
        outBits[base + 7] = Float.floatToRawIntBits((float) vecXHandle.invokeExact(scale));
        outBits[base + 8] = Float.floatToRawIntBits((float) vecYHandle.invokeExact(scale));
        outBits[base + 9] = Float.floatToRawIntBits((float) vecZHandle.invokeExact(scale));
        return true;
    }
}
