package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

/**
 * Factory facade for resolving {@link EditSubtreeHandles} and compiling monomorphic bytecode
 * {@link HostOps}, {@link OverlayOps}, and {@link KeyformOps} accessors.
 */
public final class EditSubtreeCompiledAccessors {

    private EditSubtreeCompiledAccessors() {}

    /**
     * Resolves all reviewed host handles against {@code loader} and attaches a compiled (or fallback) {@link HostOps}.
     *
     * @param loader admitted Cubism host class loader
     * @return resolved host handle registry
     * @throws ReflectiveOperationException when any required host contract is absent
     */
    public static EditSubtreeHandles resolveHandles(final ClassLoader loader) throws ReflectiveOperationException {
        return EditSubtreeHandles.resolve(loader, handles -> {
            final HostOps compiled = tryCompile(loader);
            return compiled != null ? compiled : fallback(handles);
        });
    }

    /**
     * Compiles a direct bytecode {@link HostOps} accessor against {@code hostLoader}.
     *
     * @param hostLoader admitted Cubism host class loader
     * @return compiled accessor instance, or {@code null} if the loader lacks required host types
     */
    public static HostOps tryCompile(final ClassLoader hostLoader) {
        return EditSubtreeHostOpsEmitter.tryCompile(hostLoader);
    }

    /**
     * Creates a fallback {@link HostOps} delegating every call to {@link EditSubtreeHandles}.
     *
     * @param handles resolved host handles
     * @return reflection-backed {@link HostOps}
     */
    public static HostOps fallback(final EditSubtreeHandles handles) {
        return new EditSubtreeFallbackHostOps(handles);
    }

    /**
     * Compiles a monomorphic {@link OverlayOps} accessor class against {@code hostLoader}.
     *
     * @param hostLoader admitted Cubism host class loader
     * @return compiled accessor instance, or {@code null} when overlay host types are absent
     */
    public static OverlayOps tryCompileOverlay(final ClassLoader hostLoader) {
        return EditSubtreeOverlayAndKeyformEmitter.tryCompileOverlay(hostLoader);
    }

    /**
     * Compiles a monomorphic {@link KeyformOps} accessor class against {@code hostLoader}.
     *
     * @param hostLoader admitted Cubism host class loader
     * @return compiled accessor instance, or {@code null} when keyform host types are absent
     */
    public static KeyformOps tryCompileKeyform(final ClassLoader hostLoader) {
        return EditSubtreeOverlayAndKeyformEmitter.tryCompileKeyform(hostLoader);
    }
}
