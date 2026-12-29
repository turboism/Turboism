package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.NativeLabelColorAuthoring;
import dev.turboism.adapter.cubism.NativeLabelColorTarget;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorNativeControlAppearanceReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorNativeControlAppearanceWriteSelectorContract;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.NativeLabelColorState;
import dev.turboism.sdk.ui.appearance.PresetColor;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Exact, generation-bound Editor-native label-color authoring.
 *
 * <p>Resolves the active model source and the target fresh per operation and rejects missing,
 * stale, or ambiguous identities before mutation. Default/preset writes go through the exact
 * native {@code setLabelType} so a latent custom color is preserved; custom writes use
 * {@code setColor(CUSTOM, CColor)}.</p>
 */
final class EditorNativeControlAppearanceAccess implements NativeLabelColorAuthoring, AutoCloseable {

    private static final String OPERATION_ID = "cubism.model.set-native-label-color";
    private static final String ACTION_NAME = "Turboism: Set Native Label Color";

    private final VerifiedMemberResolver resolver;
    private final EditorCoreCallSites callSites;
    private final boolean ownsCallSites;
    private final Supplier<BoundModel> currentBinding;
    private final EditorAuthoringWriter authoringWriter;

    /** Read-only composition: native label-color writes require the authoring writer. */
    EditorNativeControlAppearanceAccess(
            final VerifiedMemberResolver resolver, final Supplier<BoundModel> currentBinding) {
        this(resolver, currentBinding, null);
    }

    EditorNativeControlAppearanceAccess(
            final VerifiedMemberResolver resolver,
            final Supplier<BoundModel> currentBinding,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, currentBinding, authoringWriter, null);
    }

    EditorNativeControlAppearanceAccess(
            final VerifiedMemberResolver resolver,
            final Supplier<BoundModel> currentBinding,
            final EditorAuthoringWriter authoringWriter,
            final EditorCoreCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorCoreCallSites.open(this.resolver);
        this.currentBinding = Objects.requireNonNull(currentBinding, "currentBinding");
        this.authoringWriter = authoringWriter;
    }

    @Override
    public NativeLabelColorState readNativeLabelColor(final NativeLabelColorTarget target) {
        requireReadAuthorization();
        Objects.requireNonNull(target, "target");
        final BoundModel binding = currentBinding.get();
        final Object labelColor = labelColor(binding, target);
        final NativeLabelColor semantic = readLabelColor(labelColor);
        final NativeLabelColorState result = new NativeLabelColorState(semantic, effectiveColor(labelColor, semantic));
        requireCurrent(binding);
        requireSameLabelColor(binding, target, labelColor);
        return result;
    }

    @Override
    public void setNativeLabelColor(final NativeLabelColorTarget target, final NativeLabelColor color) {
        EditorHostThread.dispatch("Cubism native label-color write", () -> {
            setNativeLabelColorOnEdt(target, color);
            return null;
        });
    }

    private void setNativeLabelColorOnEdt(final NativeLabelColorTarget target, final NativeLabelColor color) {
        EditorHostThread.requireHostThread("Cubism native label-color write");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(color, "color");
        requireWriteAuthorization();
        final BoundModel binding = currentBinding.get();
        final Object labelColor = labelColor(binding, target);
        final NativeLabelColorValue requested = nativeValue(color);
        if (exactMatch(requested, readNativeValue(labelColor))) {
            requireCurrent(binding);
            requireSameLabelColor(binding, target, labelColor);
            return;
        }
        requireCurrent(binding);
        requireSameLabelColor(binding, target, labelColor);
        final String sourceId = sourceId(target);
        final long transaction = EditorObjectValidationTrace.begin(
                TRACE_KIND, TRACE_ACTION, sourceId, binding.document(), binding.source());
        final Object app = callSites.appControllerInstance().invokeStatic();
        final NativeLabelColorValue before = readNativeValue(labelColor);
        boolean completed = false;
        try {
            trace(transaction, "edit-begin", binding, sourceId, "action=" + ACTION_NAME);
            authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, ACTION_NAME)
                    .subject("label-color:" + sourceId)
                    .refusalLabel("Model.setNativeLabelColor")
                    .admit((edit, transactionLabel) -> {
                        addUndo(edit, labelColor);
                        trace(transaction, "undo-admitted", binding, sourceId, "undoAccepted=true");
                        final Object listener =
                                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                    callSites.modelSourceUpdateInstances().invoke(binding.source());
                                    refresh(app, target, transaction, binding, sourceId);
                                    trace(
                                            transaction,
                                            "undo-redo-listener",
                                            binding,
                                            sourceId,
                                            "refresh=" + refreshFamily(target));
                                    return null;
                                });
                        callSites.undoAddListener().invoke(edit, listener);
                    })
                    .mutate(() -> {
                        requireCurrent(binding);
                        requireSameLabelColor(binding, target, labelColor);
                        apply(labelColor, requested);
                        trace(transaction, "mutation", binding, sourceId, "requested=" + labelColorText(color));
                        requireCurrent(binding);
                        requireSameLabelColor(binding, target, labelColor);
                    })
                    .verifyApplied(() -> exactMatch(requested, readNativeValue(labelColor)))
                    .compensate(() -> apply(labelColor, before))
                    .restored(() -> exactMatch(before, readNativeValue(labelColor)))
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            refreshRequirement(target),
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .build());
            // The coalesced requirements rebuild the palette rows and repaint the canvas; the
            // palette's operation view is a member the shared refresh mapping does not reach yet
            // (design C2 §7 Q3), so the family refreshes it here.
            refreshPaletteOperation(app, target);
            trace(
                    transaction,
                    "refresh",
                    binding,
                    sourceId,
                    "family=" + refreshFamily(target) + " palette=" + refreshPalette(target) + " canvas=repaintCanvas");
            trace(transaction, "dirty", binding, sourceId, "documentMarkedDirty=true");
            completed = true;
        } finally {
            trace(transaction, "edit-end", binding, sourceId, "cancelled=" + !completed);
        }
        requireCurrent(binding);
        requireSameLabelColor(binding, target, labelColor);
    }

    private void apply(final Object labelColor, final NativeLabelColorValue requested) {
        if (requested.type() == customType()) {
            final Object hostColor = callSites
                    .newColorCreate()
                    .construct(
                            Float.valueOf(requested.customColor().red()),
                            Float.valueOf(requested.customColor().green()),
                            Float.valueOf(requested.customColor().blue()),
                            Float.valueOf(requested.customColor().alpha()));
            callSites.labelColorSetColor().invoke(labelColor, requested.type(), hostColor);
        } else {
            callSites.labelColorSetLabelType().invoke(labelColor, requested.type());
        }
    }

    private Object labelColor(final BoundModel binding, final NativeLabelColorTarget target) {
        final Object source = binding.source();
        final Object value;
        if (target.palette() == NativeLabelColorTarget.Palette.PARAMETER_GROUP) {
            value = groupLabelColor(source, target.objectId());
        } else if (target.palette() == NativeLabelColorTarget.Palette.PART) {
            value = sourceLabelColor(partSource(source, target.objectId()));
        } else if (target.palette() == NativeLabelColorTarget.Palette.DEFORMER) {
            value = sourceLabelColor(deformerSource(source, target.objectId()));
        } else if (target.palette() == NativeLabelColorTarget.Palette.ART_MESH) {
            value = sourceLabelColor(artMeshSource(source, target.objectId()));
        } else {
            throw new IllegalArgumentException("unsupported native label-color target: "
                    + target.getClass().getName());
        }
        if (!callSites.labelColorClass().isInstance(value)) {
            throw unavailable("Editor native label color is unavailable.");
        }
        return value;
    }

    private Object groupLabelColor(final Object source, final String id) {
        final Object root = callSites.modelSourceRootParameterGroup().invoke(source);
        if (!callSites.parameterGroupClass().isInstance(root)) {
            throw unavailable("Editor root parameter group is unavailable.");
        }
        final java.util.ArrayDeque<Object> pending = new java.util.ArrayDeque<>();
        final java.util.Set<Object> identities = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        final java.util.Set<String> ids = new java.util.HashSet<>();
        pending.add(root);
        while (!pending.isEmpty()) {
            final Object group = pending.removeFirst();
            if (!identities.add(group)) {
                throw unavailable("Editor parameter group hierarchy contains a cycle.");
            }
            final String groupId =
                    text(callSites.idValue().invoke(callSites.parameterGroupId().invoke(group)));
            if (!ids.add(groupId)) {
                throw unavailable("Editor parameter group identifiers are not unique.");
            }
            if (groupId.equals(id)) {
                return callSites.parameterGroupLabelColor().invoke(group);
            }
            final Object raw = callSites.parameterGroupChildren().invoke(group);
            if (!(raw instanceof List<?> children)) {
                throw unavailable("Editor parameter group children are unavailable.");
            }
            for (Object child : children) {
                if (callSites.parameterGroupClass().isInstance(child)) {
                    pending.addLast(child);
                }
            }
        }
        throw new NoSuchElementException("Cubism parameter group is absent: " + id);
    }

    private Object partSource(final Object source, final String id) {
        final Object raw = callSites.modelSourceParts().invoke(source);
        if (!(raw instanceof List<?> sources)) {
            throw unavailable("Editor Part source collection is unavailable.");
        }
        return findSource(
                "cubism.editor-model.part-source.class",
                "cubism.editor-model.part-source.id",
                "cubism.editor-model.part-id.value",
                "Cubism Part",
                id,
                sources);
    }

    private Object deformerSource(final Object source, final String id) {
        final Object raw = callSites.modelSourceAllDeformers().invoke(source);
        if (!(raw instanceof List<?> sources)) {
            throw unavailable("Editor Deformer source collection is unavailable.");
        }
        return findSource(
                "cubism.editor-model.deformer-source.class",
                "cubism.editor-model.parameter-controllable-source.id",
                "cubism.editor-model.id.value",
                "Cubism Deformer",
                id,
                sources);
    }

    private Object artMeshSource(final Object source, final String id) {
        final Object raw = callSites.modelSourceAllArtMeshes().invoke(source);
        if (!(raw instanceof List<?> sources)) {
            throw unavailable("Editor ArtMesh source collection is unavailable.");
        }
        return findSource(
                "cubism.editor-model.art-mesh-source.class",
                "cubism.editor-model.parameter-controllable-source.id",
                "cubism.editor-model.id.value",
                "Cubism ArtMesh",
                id,
                sources);
    }

    private Object findSource(
            final String sourceClassAlias,
            final String idMethodAlias,
            final String idValueAlias,
            final String label,
            final String id,
            final List<?> sources) {
        Object match = null;
        for (Object source : sources) {
            if (!callSites.classByAlias(sourceClassAlias).isInstance(source)) {
                throw unavailable("Editor " + label + " source collection contains an invalid value.");
            }
            final String candidate = text(callSites
                    .methodByAlias(idValueAlias)
                    .invoke(callSites.methodByAlias(idMethodAlias).invoke(source)));
            if (match != null && candidate.equals(id)) {
                throw unavailable("Editor " + label + " source identifiers are not unique.");
            }
            if (candidate.equals(id)) {
                match = source;
            }
        }
        if (match == null) {
            throw new NoSuchElementException(label + " is absent: " + id);
        }
        return match;
    }

    /**
     * Fail closed unless the active document/source/model references and identity still match
     * the consistent binding this operation started from.
     */
    private void requireCurrent(final BoundModel expected) {
        final BoundModel current = currentBinding.get();
        if (!current.identity().equals(expected.identity())
                || current.document() != expected.document()
                || current.source() != expected.source()
                || current.model() != expected.model()) {
            throw new IllegalStateException("Cubism model reference is stale for the active Editor model generation.");
        }
    }

    /** Fail closed unless the target still resolves by ID to the exact same label-color object. */
    private Object requireSameLabelColor(
            final BoundModel binding, final NativeLabelColorTarget target, final Object expected) {
        final Object resolved = labelColor(binding, target);
        if (resolved != expected) {
            throw new IllegalStateException(
                    "Cubism control label color reference is stale for the active Editor model generation.");
        }
        return resolved;
    }

    private Object sourceLabelColor(final Object source) {
        final Object value = callSites.parameterControllableSourceLabelColor().invoke(source);
        if (!callSites.labelColorClass().isInstance(value)) {
            throw unavailable("Editor native label color is unavailable.");
        }
        return value;
    }

    /**
     * Exact semantic value comparison: same native type is an exact no-op; for CUSTOM the
     * canonical RGBA must also match. Default/preset writes never compare against a
     * placeholder color.
     */
    private boolean exactMatch(final NativeLabelColorValue requested, final NativeLabelColorValue current) {
        if (requested.type() != current.type()) {
            return false;
        }
        return requested.type() != customType() || Objects.equals(requested.customColor(), current.customColor());
    }

    private NativeLabelColorValue readNativeValue(final Object labelColor) {
        final Object type = callSites.labelColorLabelType().invoke(labelColor);
        if (type == callSites.labelColorTypeUndefinedField().readStatic()) {
            return new NativeLabelColorValue(type, null);
        }
        if (type == customType()) {
            return new NativeLabelColorValue(type, customizedColor(labelColor));
        }
        for (PresetColor preset : PresetColor.values()) {
            if (type == callSites.fieldByAlias(presetAlias(preset)).readStatic()) {
                return new NativeLabelColorValue(type, null);
            }
        }
        throw unavailable("Editor native label-color type is unsupported.");
    }

    private NativeLabelColor readLabelColor(final Object labelColor) {
        final NativeLabelColorValue value = readNativeValue(labelColor);
        if (value.type() == callSites.labelColorTypeUndefinedField().readStatic()) {
            return new NativeLabelColor.Default();
        }
        if (value.type() == customType()) {
            return new NativeLabelColor.Custom(value.customColor());
        }
        for (PresetColor preset : PresetColor.values()) {
            if (value.type() == callSites.fieldByAlias(presetAlias(preset)).readStatic()) {
                return new NativeLabelColor.Preset(preset);
            }
        }
        throw unavailable("Editor native label-color type is unsupported.");
    }

    private NativeLabelColorValue nativeValue(final NativeLabelColor color) {
        if (color instanceof NativeLabelColor.Default) {
            return new NativeLabelColorValue(
                    callSites.labelColorTypeUndefinedField().readStatic(), null);
        }
        if (color instanceof NativeLabelColor.Preset preset) {
            return new NativeLabelColorValue(
                    callSites.fieldByAlias(presetAlias(preset.color())).readStatic(), null);
        }
        if (color instanceof NativeLabelColor.Custom custom) {
            return new NativeLabelColorValue(customType(), custom.color());
        }
        throw new IllegalArgumentException(
                "unsupported native label-color: " + color.getClass().getName());
    }

    private Object customType() {
        return callSites.labelColorTypeCustomField().readStatic();
    }

    private static String presetAlias(final PresetColor preset) {
        return switch (preset) {
            case RED -> "cubism.editor-model.label-color-type.red";
            case ORANGE -> "cubism.editor-model.label-color-type.orange";
            case YELLOW -> "cubism.editor-model.label-color-type.yellow";
            case GREEN -> "cubism.editor-model.label-color-type.green";
            case BLUE -> "cubism.editor-model.label-color-type.blue";
            case PURPLE -> "cubism.editor-model.label-color-type.purple";
            case GRAY -> "cubism.editor-model.label-color-type.gray";
        };
    }

    private Optional<UiColor> effectiveColor(final Object labelColor, final NativeLabelColor semantic) {
        final Object color = callSites.labelColorColor().invoke(labelColor);
        if (color == null) {
            if (semantic instanceof NativeLabelColor.Default) {
                return Optional.empty();
            }
            throw unavailable("Editor native label-color effective color is unavailable for semantic "
                    + semantic.getClass().getSimpleName());
        }
        return Optional.of(readUiColor(color));
    }

    private UiColor customizedColor(final Object labelColor) {
        return readUiColor(callSites.labelColorCustomizedColor().invoke(labelColor));
    }

    private UiColor readUiColor(final Object color) {
        if (!callSites.colorClass().isInstance(color)) {
            throw unavailable("Editor native label-color effective color is unavailable.");
        }
        return new UiColor(
                unit(callSites.colorRed().invoke(color), "red"),
                unit(callSites.colorGreen().invoke(color), "green"),
                unit(callSites.colorBlue().invoke(color), "blue"),
                unit(callSites.colorAlpha().invoke(color), "alpha"));
    }

    private static float unit(final Object value, final String name) {
        if (!(value instanceof Number number)
                || !Float.isFinite(number.floatValue())
                || number.floatValue() < 0.0F
                || number.floatValue() > 1.0F) {
            throw unavailable("Editor native label-color component is invalid: " + name);
        }
        return number.floatValue();
    }

    private void addUndo(final Object edit, final Object labelColor) {
        final Object colorUndo = callSites.newSimpleUndoCreate().construct(ACTION_NAME, labelColor, null);
        final Object accepted = callSites.undoAdd().invoke(edit, colorUndo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the native label-color Undo entry.");
        }
    }

    private void refresh(
            final Object app,
            final NativeLabelColorTarget target,
            final long transaction,
            final BoundModel binding,
            final String sourceId) {
        final Object completePack = callSites.appControllerCompletePack().invoke(app);
        if (target.palette() == NativeLabelColorTarget.Palette.PARAMETER_GROUP) {
            callSites.completePackUpdateParameter().invoke(completePack, Boolean.TRUE);
            refreshPaletteOperation(app, target);
        } else if (target.palette() == NativeLabelColorTarget.Palette.PART) {
            callSites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
        } else if (target.palette() == NativeLabelColorTarget.Palette.DEFORMER) {
            callSites.completePackUpdateDeformerPalette().invoke(completePack, Boolean.TRUE);
        } else {
            throw new IllegalArgumentException("unsupported native label-color target: "
                    + target.getClass().getName());
        }
        callSites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
        trace(
                transaction,
                "refresh",
                binding,
                sourceId,
                "family=" + refreshFamily(target) + " palette=" + refreshPalette(target) + " canvas=repaintCanvas");
    }

    private void trace(
            final long transaction,
            final String phase,
            final BoundModel binding,
            final String sourceId,
            final String detail) {
        EditorObjectValidationTrace.event(
                transaction, phase, TRACE_KIND, TRACE_ACTION, sourceId, binding.document(), binding.source(), detail);
    }

    private static String sourceId(final NativeLabelColorTarget target) {
        if (target.palette() == NativeLabelColorTarget.Palette.PARAMETER_GROUP) {
            return "ParameterGroup:" + target.objectId();
        }
        if (target.palette() == NativeLabelColorTarget.Palette.PART) {
            return "Part:" + target.objectId();
        }
        if (target.palette() == NativeLabelColorTarget.Palette.DEFORMER) {
            return "Deformer:" + target.objectId();
        }
        return target.getClass().getSimpleName();
    }

    private static String refreshFamily(final NativeLabelColorTarget target) {
        if (target.palette() == NativeLabelColorTarget.Palette.PARAMETER_GROUP) {
            return "parameterFolder";
        }
        if (target.palette() == NativeLabelColorTarget.Palette.PART) {
            return "part";
        }
        if (target.palette() == NativeLabelColorTarget.Palette.DEFORMER) {
            return "deformer";
        }
        return "unknown";
    }

    private static EditorRefreshRequirement refreshRequirement(final NativeLabelColorTarget target) {
        if (target.palette() == NativeLabelColorTarget.Palette.PART) {
            return EditorRefreshRequirement.PART_PALETTE;
        }
        if (target.palette() == NativeLabelColorTarget.Palette.DEFORMER) {
            return EditorRefreshRequirement.DEFORMER_PALETTE;
        }
        return EditorRefreshRequirement.PARAMETER_PALETTE;
    }

    /**
     * Refreshes the parameter palette's operation view, which rebuilds the rows' label projection.
     * The shared refresh mapping reaches the palette but not this view (design C2 §7 Q3).
     */
    private void refreshPaletteOperation(final Object app, final NativeLabelColorTarget target) {
        if (target.palette() != NativeLabelColorTarget.Palette.PARAMETER_GROUP) return;
        final Object mainFrame = callSites.appControllerMainFrame().invoke(app);
        final Object palette = callSites.mainFrameParameterPalette().invoke(mainFrame);
        final Object paletteView = callSites.parameterPaletteView().invoke(palette);
        final Object operation = callSites.parameterPaletteViewOperation().invoke(paletteView);
        callSites.parameterOperationRefresh().invoke(operation, Boolean.TRUE);
    }

    private static String refreshPalette(final NativeLabelColorTarget target) {
        if (target.palette() == NativeLabelColorTarget.Palette.PARAMETER_GROUP) {
            return "parameterOperation";
        }
        if (target.palette() == NativeLabelColorTarget.Palette.PART) {
            return "partPalette";
        }
        if (target.palette() == NativeLabelColorTarget.Palette.DEFORMER) {
            return "deformerPalette";
        }
        return "unknown";
    }

    private static String labelColorText(final NativeLabelColor color) {
        if (color instanceof NativeLabelColor.Default) {
            return "default";
        }
        if (color instanceof NativeLabelColor.Preset preset) {
            return "preset(" + preset.color().name() + ")";
        }
        if (color instanceof NativeLabelColor.Custom custom) {
            return "custom(rgba(" + custom.color().red() + "," + custom.color().green() + ","
                    + custom.color().blue() + "," + custom.color().alpha() + "))";
        }
        return color.getClass().getSimpleName();
    }

    private static final String TRACE_KIND = "native-label-color";
    private static final String TRACE_ACTION = "set-native-label-color";

    private void requireReadAuthorization() {
        if (!resolver.authorizesFeature(
                EditorNativeControlAppearanceReadSelectorContract.ADAPTER_SLICE_ID,
                EditorNativeControlAppearanceReadSelectorContract.CAPABILITY_ID,
                EditorNativeControlAppearanceReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Native label-color reading is unavailable without exact verified host evidence.");
        }
    }

    private void requireWriteAuthorization() {
        if (!resolver.authorizesFeature(
                EditorNativeControlAppearanceWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorNativeControlAppearanceWriteSelectorContract.CAPABILITY_ID,
                EditorNativeControlAppearanceWriteSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Native label-color writing is unavailable without exact verified host evidence.");
        }
    }

    private static String text(final Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw unavailable("Verified Editor identity is unavailable.");
        }
        return text;
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    /** Native type identity plus the canonical RGBA that is only meaningful for CUSTOM. */
    private record NativeLabelColorValue(Object type, UiColor customColor) {}

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
