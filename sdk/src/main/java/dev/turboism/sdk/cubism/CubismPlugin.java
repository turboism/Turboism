package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.DeformerHooks;
import dev.turboism.sdk.cubism.hook.DrawableHooks;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.cubism.hook.ParameterHooks;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.plugin.TurboismPlugin;

/**
 * Convenience plugin contract for Cubism integrations.
 *
 * <p>Plugins override only the lifecycle methods they need. Runtime discovery
 * is based on the inherited hook interfaces; no callback registration is
 * required.</p>
 */
@CubismEditor
// ast-grep-ignore: core-no-class-suppress-warnings (extends-clause deprecation cannot be narrowed)
@SuppressWarnings("deprecation") // Retains legacy *Hooks superinterfaces for plugin compatibility
public interface CubismPlugin
        extends TurboismPlugin,
                ParameterHooks,
                PartHooks,
                DrawableHooks,
                DeformerHooks,
                ModelFileHooks,
                AnimationFileHooks,
                EditorLifecycleHooks,
                SemanticOperationHooks {}
