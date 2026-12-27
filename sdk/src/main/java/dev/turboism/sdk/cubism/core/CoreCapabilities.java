package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;

/**
 * Version-normalized Cubism Core public capabilities.
 *
 * @param parameterRepeat the parameter repeat
 * @param drawableTypedFlags the drawable typed flags
 * @param mocInspection the MOC inspection
 */
@CubismEditor
public record CoreCapabilities(boolean parameterRepeat, boolean drawableTypedFlags, boolean mocInspection) {

    /**
     * Returns whether the host Cubism Core supports parameter repeat.
     *
     * @return {@code true} when Cubism Core supports parameter repeat (Cubism 5.3.00+)
     */
    @CubismEditor(from = "5.3.00")
    @Override
    public boolean parameterRepeat() {
        return parameterRepeat;
    }
}
