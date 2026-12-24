package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;

/** Permission-checked MOC byte inspection service. */
@CubismEditor
public interface MocInspector {

    /**
     * Returns the newest MOC format version the runtime understands.
     *
     * @return the latest version
     */
    MocVersion latestVersion();

    /**
     * Inspects one MOC payload.
     *
     * @param data the MOC bytes to inspect
     * @return the parsed MOC metadata
     */
    MocInfo inspect(MocData data);
}
