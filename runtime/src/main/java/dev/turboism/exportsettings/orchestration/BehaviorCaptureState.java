package dev.turboism.exportsettings.orchestration;

import java.util.Map;

/**
 * Snapshot of live parameter objects, pre-capture values, and baseline evaluated ArtMesh positions
 * captured on the EDT before replaying sampled parameter frames.
 *
 * @param source bound copy model source object
 * @param instance bound copy live model instance object
 * @param params parameter ID to host parameter instance mapping
 * @param priorValues parameter ID to pre-capture value mapping for restoration
 * @param baseline baseline evaluated ArtMesh positions at parameter defaults
 */
public record BehaviorCaptureState(
        Object source,
        Object instance,
        Map<String, Object> params,
        Map<String, Float> priorValues,
        Map<String, float[]> baseline) {}
