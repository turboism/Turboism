package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

/**
 * Unified monomorphic host-accessor contract invoked by subtree coordination and topology caches.
 *
 * <p>Composes {@link HostModelAndParamOps}, {@link HostDeformerOps}, and {@link HostMeshAndGlueOps}
 * behind a single interface so compiled bytecode accessors retain monomorphic JIT dispatch.</p>
 */
public interface HostOps extends HostModelAndParamOps, HostDeformerOps, HostMeshAndGlueOps {}
