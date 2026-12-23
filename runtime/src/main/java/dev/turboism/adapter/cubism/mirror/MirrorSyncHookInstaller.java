package dev.turboism.adapter.cubism.mirror;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Installs and cleanly restores the bytecode hook backing real-time bidirectional Mirror Relations.
 */
public final class MirrorSyncHookInstaller implements AutoCloseable {

    private static final String RETRANSFORM_UNAVAILABLE_MESSAGE = "Class retransformation is unavailable.";
    private static final int EXPECTED_WOVEN_SITES = 5;

    private final Instrumentation instrumentation;
    private final ClassLoader hostLoader;
    private final MirrorRelationCoordinator coordinator;
    private final NativeMirrorOperations operations;
    private final NativeMirrorSyncEngine syncEngine;
    private final MirrorSyncBridge bridge;
    private final MirrorSyncTransformer transformer;
    private final List<Class<?>> targetClasses = new ArrayList<>();
    private boolean installed;

    /**
     * Prepares the mirror operations engine, bridge, and bytecode transformer for {@code hostLoader}.
     *
     * @param instrumentation JVM instrumentation handle
     * @param hostLoader admitted Cubism host class loader
     * @param coordinator session-owned mirror relation coordinator
     * @throws ReflectiveOperationException when mandatory Cubism host members are absent
     */
    public MirrorSyncHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final MirrorRelationCoordinator coordinator)
            throws ReflectiveOperationException {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        final CubismMirrorHostHandles handles = new CubismMirrorHostHandles(hostLoader);
        this.operations = new NativeMirrorOperations(handles, coordinator::authoringWriter);
        this.syncEngine = new NativeMirrorSyncEngine(coordinator, operations);
        this.bridge = new MirrorSyncBridge(syncEngine);
        this.transformer = new MirrorSyncTransformer(hostLoader);
    }

    /** Installs bridge slots, binds the native engine, and retransforms Cubism edit/update classes. */
    public synchronized void install() throws Exception {
        if (installed) {
            return;
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException(RETRANSFORM_UNAVAILABLE_MESSAGE);
        }
        bridge.install();
        try {
            instrumentation.addTransformer(transformer, true);
            installed = true;
            final String[] owners = {
                MirrorSyncTransformer.MODEL_SOURCE_OWNER,
                MirrorSyncTransformer.EDIT_MODE_OWNER,
                MirrorSyncTransformer.UNDO_MANAGER_OWNER
            };
            for (final String owner : owners) {
                final Class<?> target = Class.forName(owner.replace('/', '.'), false, hostLoader);
                targetClasses.add(target);
                if (instrumentation.isModifiableClass(target)) {
                    instrumentation.retransformClasses(target);
                }
            }
            if (transformer.wovenSites() < EXPECTED_WOVEN_SITES) {
                throw new IllegalStateException("Mirror sync hook expected " + EXPECTED_WOVEN_SITES + " sites but wove "
                        + transformer.wovenSites());
            }
            coordinator.bindNative(operations, syncEngine);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            try {
                close();
            } catch (final Throwable cleanupFailure) {
                FatalErrors.rethrowIfFatal(cleanupFailure);
                failure.addSuppressed(cleanupFailure);
            }
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException("Mirror sync hook installation failed.", failure);
        }
    }

    @Override
    public synchronized void close() {
        coordinator.disconnectNative();
        bridge.close();
        if (!installed) {
            return;
        }
        installed = false;
        instrumentation.removeTransformer(transformer);
        for (final Class<?> target : targetClasses) {
            try {
                if (instrumentation.isModifiableClass(target)) {
                    instrumentation.retransformClasses(target);
                }
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        targetClasses.clear();
    }
}
