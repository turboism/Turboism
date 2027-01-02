package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import java.util.List;
import java.util.function.Function;

/** Typed call-site routing helpers for {@link EditorPartOpacityReadSupport}. */
final class EditorPartCallSiteRouting {

    static final List<Function<GeneratedEditorPartCallSites, VerifiedMethodCallSite>>
            MODEL_SOURCE_COLLECTION_ACCESSORS = List.of(
                    GeneratedEditorPartCallSites::modelSourceParts,
                    GeneratedEditorPartCallSites::modelSourceAllDeformers,
                    GeneratedEditorPartCallSites::modelSourceAllGlues,
                    GeneratedEditorPartCallSites::modelSourceAllArtMeshes);

    private EditorPartCallSiteRouting() {}

    static VerifiedMethodCallSite booleanSettingCallSite(final GeneratedEditorPartCallSites sites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.parameter-controllable-source.visible" ->
                sites.parameterControllableSourceVisible();
            case "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy" ->
                sites.parameterControllableSourceVisibleInHierarchy();
            case "cubism.editor-model.parameter-controllable-source.locked" ->
                sites.parameterControllableSourceLocked();
            case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                sites.parameterControllableSourceLockedInHierarchy();
            case "cubism.editor-model.part-source.sketch" -> sites.partSourceSketch();
            case "cubism.editor-model.part-source.enable-draw-order-group" -> sites.partSourceEnableDrawOrderGroup();
            default -> throw new IllegalArgumentException("Unknown Part boolean setting alias: " + alias);
        };
    }

    static VerifiedFieldHandle alphaCompositionField(
            final GeneratedEditorPartCallSites sites, final AlphaComposition composition) {
        return switch (composition) {
            case OVER -> sites.alphaCompositionOver();
            case ATOP -> sites.alphaCompositionAtop();
            case OUT -> sites.alphaCompositionOut();
            case CONJOINT -> sites.alphaCompositionConjoint();
            case DISJOINT -> sites.alphaCompositionDisjoint();
            case UNKNOWN -> throw new IllegalArgumentException("alpha composition must be a concrete mode");
        };
    }

    static VerifiedMethodCallSite extendedPartReadCallSite(
            final GeneratedEditorPartCallSites sites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-source.use-offscreen" -> sites.partSourceUseOffscreen();
            case "cubism.editor-model.part-source.invert-clipping-mask" -> sites.partSourceInvertClippingMask();
            default -> throw new IllegalArgumentException("Unknown extended Part read alias: " + alias);
        };
    }

    static VerifiedMethodCallSite extendedPartWriteCallSite(
            final GeneratedEditorPartCallSites sites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-source.set-use-offscreen" -> sites.partSourceSetUseOffscreen();
            case "cubism.editor-model.part-source.set-invert-clipping-mask" -> sites.partSourceSetInvertClippingMask();
            default -> throw new IllegalArgumentException("Unknown extended Part write alias: " + alias);
        };
    }

    static VerifiedMethodCallSite partFormColorCallSite(final GeneratedEditorPartCallSites sites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-form.multiply-color" -> sites.partFormMultiplyColor();
            case "cubism.editor-model.part-form.screen-color" -> sites.partFormScreenColor();
            default -> throw new IllegalArgumentException("Unknown Part form color alias: " + alias);
        };
    }
}
