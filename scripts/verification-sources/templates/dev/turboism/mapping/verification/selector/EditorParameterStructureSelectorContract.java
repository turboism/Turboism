package dev.turboism.mapping.verification.selector;

import java.util.HashSet;
import java.util.Set;

/** Exact additive selector contract for Editor Parameter collection structure writes (create / copy / delete / folder moves). */
public final class EditorParameterStructureSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-structure.write";

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = aliases();

    /** Narrow exact-host candidate contract for creating one root Parameter. */
    public static final Set<String> PARAMETER_CREATE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.app-controller.complete-pack",
            "cubism.editor-model.modeling-document.model-source",
            "cubism.editor-model.modeling-document.edit-mode",
            "cubism.editor-model.modeling-document.mark-dirty",
            "cubism.editor-model.edit-mode.begin",
            "cubism.editor-model.edit-mode.end",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.complete-pack.update-parameter",
            "cubism.editor-model.complete-pack.repaint-canvas",
            "cubism.editor-model.model-source.handler",
            "cubism.editor-model.model-source.root-parameter-group",
            "cubism.editor-model.parameter-source.create",
            "cubism.editor-model.parameter-source.id",
            "cubism.editor-model.parameter-source.name",
            "cubism.editor-model.parameter-source.repeat",
            "cubism.editor-model.parameter-source.minimum",
            "cubism.editor-model.parameter-source.maximum",
            "cubism.editor-model.parameter-source.default",
            "cubism.editor-model.parameter-source.param-type",
            "cubism.editor-model.parameter-source.set-repeat",
            "cubism.editor-model.parameter-source.type-normal",
            "cubism.editor-model.parameter-source.type-morph-target",
            "cubism.editor-model.parameter-id.create",
            "cubism.editor-model.parameter-group.class",
            "cubism.editor-model.parameter-group.handler",
            "cubism.editor-model.parameter-group.children",
            "cubism.editor-model.parameter-group-handler.class",
            "cubism.editor-model.parameter-group-handler.add-parameter-child",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.class",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.source",
            "cubism.editor-model.id.value");

    /** Additional verified members required when creating a Parameter with explicit decimal places. */
    public static final Set<String> PARAMETER_DECIMAL_PLACES_CREATE_ALIASES = Set.of(
            "cubism.editor-model.parameter-source.decimal-places",
            "cubism.editor-model.parameter-source.set-decimal-places");

    /** Additional verified members required when updating a ParameterGroup description. */
    public static final Set<String> GROUP_DESCRIPTION_WRITE_ALIASES = Set.of(
            "cubism.editor-model.parameter-group.description",
            "cubism.editor-model.parameter-group.set-description",
            "cubism.editor-model.simple-undo.create");

    /** Additional verified members required before joining an authoring root. */
    public static final Set<String> TRANSACTION_CREATE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.parameter-source-set",
            "cubism.editor-model.parameter-source-set.get-by-id",
            "cubism.editor-model.undo.execute-undo");

    /** Narrow exact-host candidate contract for creating one empty root Parameter folder. */
    public static final Set<String> FOLDER_CREATE_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.app-controller.complete-pack",
            "cubism.editor-model.modeling-document.model-source",
            "cubism.editor-model.modeling-document.edit-mode",
            "cubism.editor-model.modeling-document.mark-dirty",
            "cubism.editor-model.edit-mode.begin",
            "cubism.editor-model.edit-mode.end",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.complete-pack.update-parameter",
            "cubism.editor-model.complete-pack.repaint-canvas",
            "cubism.editor-model.model-source.handler",
            "cubism.editor-model.model-source.root-parameter-group",
            "cubism.editor-model.model-handler.class",
            "cubism.editor-model.model-handler.create-free-id-default",
            "cubism.editor-model.parameter-group.class",
            "cubism.editor-model.parameter-group.create",
            "cubism.editor-model.parameter-group-guid.create",
            "cubism.editor-model.parameter-group-id.create",
            "cubism.editor-model.parameter-group.handler",
            "cubism.editor-model.parameter-group.set-folder-opened",
            "cubism.editor-model.parameter-group.children",
            "cubism.editor-model.parameter-group-handler.class",
            "cubism.editor-model.parameter-group-handler.add-group-child",
            "cubism.editor-model.id.value");

    private static Set<String> aliases() {
        final HashSet<String> aliases = new HashSet<>(Set.of(
                "cubism.editor-model.app-controller.instance",
                "cubism.editor-model.app-controller.current-document",
                "cubism.editor-model.app-controller.complete-pack",
                "cubism.editor-model.modeling-document.edit-mode",
                "cubism.editor-model.modeling-document.mark-dirty",
                "cubism.editor-model.edit-mode.begin",
                "cubism.editor-model.edit-mode.end",
                "cubism.editor-model.undo.add",
                "cubism.editor-model.undo.add-listener",
                "cubism.editor-model.undo-listener.class",
                "cubism.editor-model.model-source.update-instances",
                "cubism.editor-model.complete-pack.update-parameter",
                "cubism.editor-model.complete-pack.repaint-canvas",
                "cubism.editor-model.model-source.current-instance",
                "cubism.editor-model.model-source.handler",
                "cubism.editor-model.model-source.parameter-source-set",
                "cubism.editor-model.model-source.root-parameter-group",
                "cubism.editor-model.model-handler.class",
                "cubism.editor-model.model-handler.create-free-id-default",
                "cubism.editor-model.model-handler.remove-parameter",
                "cubism.editor-model.model-handler.move-parameter",
                "cubism.editor-model.parameter-source-set.class",
                "cubism.editor-model.parameter-source-set.get",
                "cubism.editor-model.parameter-source.class",
                "cubism.editor-model.parameter-source.create",
                "cubism.editor-model.parameter-source.id",
                "cubism.editor-model.parameter-source.guid",
                "cubism.editor-model.parameter-source.name",
                "cubism.editor-model.parameter-source.repeat",
                "cubism.editor-model.parameter-source.minimum",
                "cubism.editor-model.parameter-source.maximum",
                "cubism.editor-model.parameter-source.set-repeat",
                "cubism.editor-model.parameter-source.default",
                "cubism.editor-model.parameter-source.param-type",
                "cubism.editor-model.parameter-source.parent-group",
                "cubism.editor-model.parameter-source.type-normal",
                "cubism.editor-model.parameter-source.type-morph-target",
                "cubism.editor-model.parameter-id.class",
                "cubism.editor-model.parameter-id.create",
                "cubism.editor-model.id.class",
                "cubism.editor-model.id.value",
                "cubism.editor-model.parameter-group.class",
                "cubism.editor-model.parameter-group.create",
                "cubism.editor-model.parameter-group-guid.create",
                "cubism.editor-model.parameter-group-id.create",
                "cubism.editor-model.parameter-group.handler",
                "cubism.editor-model.parameter-group.set-name",
                "cubism.editor-model.parameter-group.set-folder-opened",
                "cubism.editor-model.parameter-group.children",
                "cubism.editor-model.parameter-group.parent",
                "cubism.editor-model.parameter-group.id",
                "cubism.editor-model.parameter-group-handler.class",
                "cubism.editor-model.parameter-group-handler.add-parameter-child",
                "cubism.editor-model.parameter-group-handler.add-group-child",
                "cubism.editor-model.parameter-group-handler.remove-descendant",
                "cubism.editor-model.model.parameter-set",
                "cubism.editor-model.parameter-set.class",
                "cubism.editor-model.parameter-set.parameters",
                "cubism.editor-model.simple-undo.create",
                "cubism.editor-model.parameter.class",
                "cubism.editor-model.parameter.source"));
        return Set.copyOf(aliases);
    }

    private EditorParameterStructureSelectorContract() {}
}
