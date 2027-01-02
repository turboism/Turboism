package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.object.EditorObjectValidationTrace;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Package-private validation trace and snapshot support for {@link EditorParameterBindingBatchAccess}. */
final class EditorParameterBindingBatchTraceSupport {

    private final GeneratedEditorParameterCallSites callSites;
    private final EditorParameterBindingBatchAccess.TargetLookup targetLookup;
    private final String identity;
    private final Object modelSource;
    private final Object model;

    EditorParameterBindingBatchTraceSupport(
            final GeneratedEditorParameterCallSites callSites,
            final EditorParameterBindingBatchAccess.TargetLookup targetLookup,
            final String identity,
            final Object modelSource,
            final Object model) {
        this.callSites = callSites;
        this.targetLookup = targetLookup;
        this.identity = identity;
        this.modelSource = modelSource;
        this.model = model;
    }

    Object parameterSourceSet() {
        final Object set = callSites.modelSourceParameterSourceSet().invoke(modelSource);
        if (!callSites.parameterSourceSetClass().isInstance(set)) {
            throw new IllegalStateException("Editor parameter source collection is unavailable.");
        }
        return set;
    }

    ParameterId morphParameterId(final Object parameterSources, final Object morphTarget) {
        final Object parameterGuid = callSites.morphTargetParameterGuid().invoke(morphTarget);
        if (parameterGuid == null) {
            throw new IllegalStateException("Editor Morph Target parameter is unavailable.");
        }
        final Object parameterSource = callSites.parameterSourceSetGet().invoke(parameterSources, parameterGuid);
        if (parameterSource == null) {
            throw new IllegalStateException("Editor Morph Target parameter is outside the active model.");
        }
        final Object hostId = callSites.parameterSourceId().invoke(parameterSource);
        final Object value = callSites.idValue().invoke(hostId);
        if (!(value instanceof String id) || id.isBlank()) {
            throw new IllegalStateException("Editor Morph Target parameter identity is unavailable.");
        }
        return new ParameterId(id);
    }

    float morphKeyValue(final Object morphTarget) {
        final Object value = callSites.morphTargetKeyValue().invoke(morphTarget);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Editor Morph Target key value is not numeric.");
        }
        final float keyValue = number.floatValue();
        if (!Float.isFinite(keyValue)) {
            throw new IllegalStateException("Editor Morph Target key value must be finite.");
        }
        return keyValue;
    }

    List<Object> boundParameterGuids(final Object grid) {
        final Object value = callSites.keyformGridBindings().invoke(grid);
        if (!(value instanceof List<?> bindings)) {
            throw new IllegalStateException("Editor parameter bindings are not a list.");
        }
        return bindings.stream()
                .map(binding -> callSites.keyformBindingParameterGuid().invoke(binding))
                .toList();
    }

    Map<ParameterBindingTarget, List<String>> tracedTransferBindings(final List<ParameterBindingTarget> targets) {
        if (!Boolean.getBoolean("turboism.editorObjectValidation.trace")) {
            return Map.of();
        }
        return bindingParameterIdsUnchecked(targets);
    }

    Map<ParameterBindingTarget, List<String>> tracedClampedTransferKeyformOrders(
            final List<ParameterBindingTarget> targets) {
        if (!Boolean.getBoolean("turboism.validation.editorParameterBindingClampedTrace")) {
            return Map.of();
        }
        return keyformOrdersUnchecked(targets);
    }

    Map<ParameterBindingTarget, List<String>> tracedMorphTransferOrders(final List<ParameterBindingTarget> targets) {
        if (!Boolean.getBoolean("turboism.validation.editorParameterBindingMorphTrace")) {
            return Map.of();
        }
        return morphOrdersUnchecked(targets);
    }

    Map<ParameterBindingTarget, List<String>> morphOrdersUnchecked(final List<ParameterBindingTarget> targets) {
        final Object parameterSources = parameterSourceSet();
        final LinkedHashMap<ParameterBindingTarget, List<String>> orders = new LinkedHashMap<>();
        for (ParameterBindingTarget target : targets) {
            final Object objectSource = targetLookup.find(identity, modelSource, model, target);
            final Object morphSet =
                    callSites.parameterControllableMorphTargetSet().invoke(objectSource);
            if (!callSites.morphTargetSetClass().isInstance(morphSet)) {
                throw new IllegalStateException("Editor Morph Target set is unavailable.");
            }
            final Object rawTargets = callSites.morphTargetSetMorphTargets().invoke(morphSet);
            if (!(rawTargets instanceof List<?> morphTargets)) {
                throw new IllegalStateException("Editor Morph Target collection is unavailable.");
            }
            final ArrayList<String> order = new ArrayList<>(morphTargets.size());
            for (Object morphTarget : morphTargets) {
                if (!callSites.morphTargetClass().isInstance(morphTarget)) {
                    throw new IllegalStateException("Editor Morph Target collection contains an invalid value.");
                }
                final Object keyformGuid = callSites.morphTargetKeyformGuid().invoke(morphTarget);
                final Object keyformText = callSites.formGuidValue().invoke(keyformGuid);
                if (!(keyformText instanceof String keyform) || keyform.isBlank()) {
                    throw new IllegalStateException("Editor Morph Target keyform GUID is unavailable.");
                }
                final ParameterId parameterId = morphParameterId(parameterSources, morphTarget);
                order.add(keyform + "|" + parameterId.value() + "|"
                        + Integer.toUnsignedString(Float.floatToRawIntBits(morphKeyValue(morphTarget))));
            }
            orders.put(target, List.copyOf(order));
        }
        return Map.copyOf(orders);
    }

    Map<ParameterBindingTarget, List<String>> bindingParameterIdsUnchecked(final List<ParameterBindingTarget> targets) {
        final LinkedHashMap<ParameterBindingTarget, List<String>> bindings = new LinkedHashMap<>();
        for (ParameterBindingTarget target : targets) {
            final Object source = targetLookup.find(identity, modelSource, model, target);
            final Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
            final List<String> parameterIds =
                    boundParameterGuids(grid).stream().map(this::guidValue).toList();
            bindings.put(target, parameterIds);
        }
        return Map.copyOf(bindings);
    }

    Map<ParameterBindingTarget, List<String>> keyformOrdersUnchecked(final List<ParameterBindingTarget> targets) {
        final LinkedHashMap<ParameterBindingTarget, List<String>> orders = new LinkedHashMap<>();
        for (ParameterBindingTarget target : targets) {
            final Object source = targetLookup.find(identity, modelSource, model, target);
            final Object grid = callSites.parameterControllableKeyformGrid().invoke(source);
            orders.put(target, keyformOrder(grid));
        }
        return Map.copyOf(orders);
    }

    private String guidValue(final Object guid) {
        final Object text = callSites.guidValue().invoke(guid);
        if (!(text instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor parameter GUID is unavailable.");
        }
        return value;
    }

    private List<String> keyformOrder(final Object grid) {
        final Object value = callSites.keyformGridKeyformsOnGrid().invoke(grid);
        if (!(value instanceof List<?> keyforms)) {
            throw new IllegalStateException("Editor native keyform order is not a list.");
        }
        final ArrayList<String> order = new ArrayList<>(keyforms.size());
        for (Object keyform : keyforms) {
            final Object guid = callSites.keyformOnGridFormGuid().invoke(keyform);
            final Object text = callSites.formGuidValue().invoke(guid);
            if (!(text instanceof String valueAsString) || valueAsString.isBlank()) {
                throw new IllegalStateException("Editor native keyform GUID is unavailable.");
            }
            order.add(valueAsString);
        }
        return List.copyOf(order);
    }

    static void traceInvertOrders(
            final Map<ParameterBindingTarget, List<String>> before,
            final Map<ParameterBindingTarget, List<String>> after) {
        writeValidationTrace(
                "parameter-binding-invert-native-order.txt",
                "before=" + before + System.lineSeparator() + "after=" + after + System.lineSeparator(),
                false);
    }

    static void traceInvertSnapshot(final Map<ParameterBindingTarget, List<String>> snapshot) {
        writeValidationTrace(
                "parameter-binding-invert-native-order.txt", "snapshot=" + snapshot + System.lineSeparator(), true);
    }

    static void traceTransferBindings(
            final Map<ParameterBindingTarget, List<String>> before,
            final Map<ParameterBindingTarget, List<String>> after) {
        if (before.isEmpty() && after.isEmpty()) return;
        writeValidationTrace(
                "parameter-binding-transfer-native-bindings.txt",
                "before=" + before + System.lineSeparator() + "after=" + after + System.lineSeparator(),
                false);
    }

    static void traceTransferSnapshot(final Map<ParameterBindingTarget, List<String>> snapshot) {
        writeValidationTrace(
                "parameter-binding-transfer-native-bindings.txt",
                "snapshot=" + snapshot + System.lineSeparator(),
                true);
    }

    static void traceClampedTransferOrders(
            final Map<ParameterBindingTarget, List<String>> before,
            final Map<ParameterBindingTarget, List<String>> after) {
        if (before.isEmpty() && after.isEmpty()) return;
        writeValidationTrace(
                "parameter-binding-clamped-transfer-native-order.txt",
                "before=" + before + System.lineSeparator() + "after=" + after + System.lineSeparator(),
                false);
    }

    static void traceClampedTransferSnapshot(final Map<ParameterBindingTarget, List<String>> snapshot) {
        writeValidationTrace(
                "parameter-binding-clamped-transfer-native-order.txt",
                "snapshot=" + snapshot + System.lineSeparator(),
                true);
    }

    static void traceMorphTransferOrders(
            final Map<ParameterBindingTarget, List<String>> before,
            final Map<ParameterBindingTarget, List<String>> after,
            final int admittedUndoCount) {
        if (before.isEmpty() && after.isEmpty()) return;
        writeValidationTrace(
                "parameter-binding-morph-transfer-native-order.txt",
                "before=" + before + System.lineSeparator()
                        + "after=" + after + System.lineSeparator()
                        + "admittedUndoCount=" + admittedUndoCount + System.lineSeparator(),
                false);
    }

    static void traceMorphTransferSnapshot(final Map<ParameterBindingTarget, List<String>> snapshot) {
        writeValidationTrace(
                "parameter-binding-morph-transfer-native-order.txt",
                "snapshot=" + snapshot + System.lineSeparator(),
                true);
    }

    private static void writeValidationTrace(final String fileName, final String evidence, final boolean append) {
        EditorObjectValidationTrace.writeArtifact(fileName, evidence, append);
    }
}
