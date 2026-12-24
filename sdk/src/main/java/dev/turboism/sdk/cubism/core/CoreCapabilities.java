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
public record CoreCapabilities(boolean parameterRepeat, boolean drawableTypedFlags, boolean mocInspection) {}
