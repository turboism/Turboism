package dev.turboism.plugin.frameanimation.service;

import dev.turboism.sdk.cubism.model.ArtMeshKeyformValues;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;

/** New meshes inherit their default opacity before parameter binding. */
final class StoredFrameOpacity {
    private static final int SINGLE_AXIS = 1;
    private static final int AXIS = 0;
    private static final int MAX_EDITS = 4096;

    private StoredFrameOpacity() {}

    static boolean available(Drawable mesh) {
        try {
            final var support = mesh.ordinaryKeyformWriteSupport();
            return support.selectorsFor(OrdinaryKeyformWriteSupport.Operation.ART_MESH_VALUES_WITH_OPACITY)
                    == OrdinaryKeyformWriteSupport.Check.PRESENT;
        } catch (NoSuchMethodError olderSdk) {
            // SDK 0.67 lacks the stored opacity writer.
            return false;
        }
    }

    static boolean write(Drawable mesh, Map<Float, Float> opacities, float defaultValue) {
        final var snapshot = mesh.authoringSnapshot();
        if (snapshot.axes().size() != SINGLE_AXIS || snapshot.cells().size() != opacities.size()) return false;
        final var edits = new ArrayList<ArtMeshKeyformValues>();
        for (var cell : snapshot.cells()) {
            final float key = cell.coordinates().get(AXIS).value();
            if (key == defaultValue) continue;
            final Float opacity = opacities.get(key);
            if (opacity == null) return false;
            edits.add(new ArtMeshKeyformValues(
                    cell.coordinates(), cell.formGuid(), Optional.empty(), Optional.empty(), Optional.of(opacity)));
        }
        if (edits.size() > MAX_EDITS) return false;
        if (!edits.isEmpty()) mesh.setOrdinaryKeyformValues(snapshot, edits);
        return true;
    }
}
