package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additional selector contract for Editor parameter-definition writes. */
public final class EditorParameterDefinitionWriteSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-definition.write";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.main-frame",
            "cubism.editor-model.main-frame.parameter-palette",
            "cubism.editor-model.parameter-palette.view",
            "cubism.editor-model.parameter-palette-view.operation",
            "cubism.editor-model.parameter-operation.class",
            "cubism.editor-model.parameter-operation.property-editor",
            "cubism.editor-model.parameter-operation.validator",
            "cubism.editor-model.parameter-operation.refresh",
            "cubism.editor-model.parameter-property-editor.class",
            "cubism.editor-model.parameter-property-editor.update-definition",
            "cubism.editor-model.parameter-property-editor.rebuild-keep-value",
            "cubism.editor-model.parameter-validator.class",
            "cubism.editor-model.parameter-validator.valid-id",
            "cubism.editor-model.parameter-validator.supports-type",
            "cubism.editor-model.parameter-validator.reject-type-change",
            "cubism.editor-model.parameter-validator.allow-repeat",
            "cubism.editor-model.parameter-validator.keys-outside-range",
            "cubism.editor-model.parameter-validator.default-change-affects-morph-target",
            "cubism.editor-model.parameter-helper-owner.class",
            "cubism.editor-model.parameter-helper.class",
            "cubism.editor-model.parameter-helper.instance",
            "cubism.editor-model.parameter-helper.morph-target-eligible",
            "cubism.editor-model.parameter-source.name",
            "cubism.editor-model.parameter-source.minimum",
            "cubism.editor-model.parameter-source.default",
            "cubism.editor-model.parameter-source.maximum",
            "cubism.editor-model.parameter-source.morph-target",
            "cubism.editor-model.parameter-source.repeat",
            "cubism.editor-model.parameter-source.model-source",
            "cubism.editor-model.model-source.all-objects",
            "cubism.editor-model.parameter-controllable.class",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.class",
            "cubism.editor-model.keyform-grid.contains-parameter",
            "cubism.editor-model.parameter-controllable.morph-target-set",
            "cubism.editor-model.morph-target-set.class",
            "cubism.editor-model.morph-target-set.contains-parameter",
            "cubism.editor-model.parameter-source.guid",
            "cubism.editor-model.parameter-refresh-callback.create");

    /** Additional verified host selectors required for parameter metadata writes. */
    public static final Set<String> METADATA_ALIASES = Set.of(
            "cubism.editor-model.parameter-source.decimal-places",
            "cubism.editor-model.parameter-source.snap-epsilon",
            "cubism.editor-model.parameter-source.interpolation-epsilon",
            "cubism.editor-model.parameter-source.description",
            "cubism.editor-model.parameter-source.set-decimal-places",
            "cubism.editor-model.parameter-source.set-description");

    private EditorParameterDefinitionWriteSelectorContract() {}
}
