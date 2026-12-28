package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.descriptor;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.permission.PermissionCheckedTestWrappers;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroupChild;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.Stubs;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

final class PermissionCheckedParameterMetadataTest {

    @Test
    void permissionCheckedParameterEnforcesReadWritePermissionsAndEmitsSemanticOperations() {
        final StubParameter delegate = new StubParameter();
        final List<CubismOperation> observed = new CopyOnWriteArrayList<>();
        try (EditorObjectLifecycleCoordinator lifecycle = recordingLifecycle(observed)) {
            final Parameter noPerms = PermissionCheckedTestWrappers.wrapParameter(
                    newFacade("plugin.none", false, false, lifecycle), delegate);
            assertThrows(CubismPermissionException.class, noPerms::decimalPlaces);
            assertThrows(CubismPermissionException.class, noPerms::snapEpsilon);
            assertThrows(CubismPermissionException.class, noPerms::interpolationEpsilon);
            assertThrows(CubismPermissionException.class, noPerms::description);
            assertThrows(CubismPermissionException.class, () -> noPerms.setDecimalPlaces(3));
            assertThrows(CubismPermissionException.class, () -> noPerms.setDescription("desc"));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noPerms.updateDefinition(
                            new ParameterDefinition(
                                    new ParameterId("ParamA"), "A", 0f, 0f, 1f, ParameterType.NORMAL, false),
                            ParameterMetadata.of(3, "desc")));

            final Parameter readOnly = PermissionCheckedTestWrappers.wrapParameter(
                    newFacade("plugin.read", true, false, lifecycle), delegate);
            assertEquals(OptionalInt.of(2), readOnly.decimalPlaces());
            assertEquals(Optional.of(0.01f), readOnly.snapEpsilon());
            assertEquals(Optional.of(1.5f * 0.01f), readOnly.interpolationEpsilon());
            assertEquals(Optional.of("initial"), readOnly.description());
            assertThrows(CubismPermissionException.class, () -> readOnly.setDecimalPlaces(3));
            assertThrows(CubismPermissionException.class, () -> readOnly.setDescription("desc"));

            final Parameter readWrite = PermissionCheckedTestWrappers.wrapParameter(
                    newFacade("plugin.rw", true, true, lifecycle), delegate);
            readWrite.setDecimalPlaces(4);
            assertEquals(OptionalInt.of(4), readWrite.decimalPlaces());
            readWrite.setDescription("updated");
            assertEquals(Optional.of("updated"), readWrite.description());
            readWrite.updateDefinition(
                    new ParameterDefinition(new ParameterId("ParamA"), "A2", -1f, 0f, 1f, ParameterType.NORMAL, false),
                    ParameterMetadata.of(5, "with-def"));
            assertEquals(OptionalInt.of(5), readWrite.decimalPlaces());
            assertEquals(Optional.of("with-def"), readWrite.description());

            lifecycle.semantic().awaitIdle();
            assertTrue(observed.contains(CubismOperation.SET_PARAMETER_DECIMAL_PLACES));
            assertTrue(observed.contains(CubismOperation.SET_PARAMETER_DESCRIPTION));
            assertTrue(observed.contains(CubismOperation.UPDATE_PARAMETER_DEFINITION));
        }
    }

    @Test
    void permissionCheckedParameterGroupEnforcesPermissionsAndEmitsSemanticOperation() {
        final StubParameterGroup delegate = new StubParameterGroup();
        final List<CubismOperation> observed = new CopyOnWriteArrayList<>();
        try (EditorObjectLifecycleCoordinator lifecycle = recordingLifecycle(observed)) {
            final ParameterGroup noPerms = PermissionCheckedTestWrappers.wrapParameterGroup(
                    newFacade("plugin.none", false, false, lifecycle), delegate);
            assertThrows(CubismPermissionException.class, noPerms::description);
            assertThrows(CubismPermissionException.class, () -> noPerms.setDescription("desc"));

            final ParameterGroup readOnly = PermissionCheckedTestWrappers.wrapParameterGroup(
                    newFacade("plugin.read", true, false, lifecycle), delegate);
            assertEquals(Optional.of("group-init"), readOnly.description());
            assertThrows(CubismPermissionException.class, () -> readOnly.setDescription("desc"));

            final ParameterGroup readWrite = PermissionCheckedTestWrappers.wrapParameterGroup(
                    newFacade("plugin.rw", true, true, lifecycle), delegate);
            readWrite.setDescription("group-updated");
            assertEquals(Optional.of("group-updated"), readWrite.description());
            lifecycle.semantic().awaitIdle();
            assertTrue(observed.contains(CubismOperation.SET_PARAMETER_GROUP_DESCRIPTION));
        }
    }

    private static EditorObjectLifecycleCoordinator recordingLifecycle(final List<CubismOperation> observed) {
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.observer"),
                        List.of(new SemanticOperationHooks() {
                            @Override
                            public void afterCubismOperation(final CubismOperationEvent event) {
                                observed.add(event.operation());
                            }
                        }),
                        Stubs.noopLogger()));
        return lifecycle;
    }

    private static dev.turboism.adapter.cubism.permission.PermissionCheckedFacadeSupport newFacade(
            final String pluginId,
            final boolean read,
            final boolean write,
            final EditorObjectLifecycleCoordinator lifecycle) {
        return CubismFacadeImpl.builder(
                        emptySource(),
                        new CubismPermissionGate(
                                pluginId,
                                List.of(readPermission(new boolean[] {read}), writePermission(new boolean[] {write})),
                                ignored -> {},
                                FIXED_CLOCK))
                .editorObjectLifecycle(lifecycle)
                .activeScope(() -> true)
                .build()
                .permissionSupport();
    }

    private static final class StubParameter implements Parameter {
        private int decimalPlaces = 2;
        private String description = "initial";

        @Override
        public ParameterId id() {
            return new ParameterId("ParamA");
        }

        @Override
        public int index() {
            return 0;
        }

        @Override
        public float getValue() {
            return 0f;
        }

        @Override
        public void setValue(final float value) {}

        @Override
        public float getMinimumValue() {
            return 0f;
        }

        @Override
        public float getMaximumValue() {
            return 1f;
        }

        @Override
        public float getDefaultValue() {
            return 0f;
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            return List.of();
        }

        @Override
        public OptionalInt decimalPlaces() {
            return OptionalInt.of(decimalPlaces);
        }

        @Override
        public Optional<Float> snapEpsilon() {
            return Optional.of((float) Math.pow(0.1, decimalPlaces));
        }

        @Override
        public Optional<Float> interpolationEpsilon() {
            return Optional.of(1.5f * (float) Math.pow(0.1, decimalPlaces));
        }

        @Override
        public Optional<String> description() {
            return Optional.of(description);
        }

        @Override
        public void setDecimalPlaces(final int decimalPlaces) {
            this.decimalPlaces = decimalPlaces;
        }

        @Override
        public void setDescription(final String description) {
            this.description = description;
        }

        @Override
        public void updateDefinition(final ParameterDefinition definition, final ParameterMetadata metadata) {
            metadata.decimalPlaces().ifPresent(value -> this.decimalPlaces = value);
            metadata.description().ifPresent(value -> this.description = value);
        }
    }

    private static final class StubParameterGroup implements ParameterGroup {
        private String description = "group-init";

        @Override
        public ParameterGroupId id() {
            return new ParameterGroupId("GroupA");
        }

        @Override
        public Optional<String> name() {
            return Optional.of("Group A");
        }

        @Override
        public Optional<ParameterGroupId> parentId() {
            return Optional.empty();
        }

        @Override
        public List<ParameterGroupId> childGroupIds() {
            return List.of();
        }

        @Override
        public List<ParameterId> parameterIds() {
            return List.of();
        }

        @Override
        public List<ParameterGroupChild> orderedChildren() {
            return List.of();
        }

        @Override
        public Optional<String> description() {
            return Optional.of(description);
        }

        @Override
        public void setDescription(final String description) {
            this.description = description;
        }
    }
}
