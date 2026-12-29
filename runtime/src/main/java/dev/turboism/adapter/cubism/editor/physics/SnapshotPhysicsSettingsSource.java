package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import java.util.List;

/** Immutable projected {@link PhysicsSettingsSource} snapshot built by {@link NativePhysicsSimulatorBridge}. */
record SnapshotPhysicsSettingsSource(
        String id,
        String name,
        boolean enabled,
        float totalAngle,
        float normalizationPositionMin,
        float normalizationPositionDefault,
        float normalizationPositionMax,
        float normalizationAngleMin,
        float normalizationAngleDefault,
        float normalizationAngleMax,
        List<PhysicsSettings.InputBinding> inputs,
        List<PhysicsSettings.OutputBinding> outputs,
        List<PhysicsSettings.PendulumVertex> vertices)
        implements PhysicsSettingsSource {

    @Override
    public int inputCount() {
        return inputs.size();
    }

    @Override
    public int outputCount() {
        return outputs.size();
    }

    @Override
    public int vertexCount() {
        return vertices.size();
    }
}
