package dev.turboism.sdk.ui.deformertree;

import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of one plugin-owned custom object displayed inside the Cubism Deformer
 * palette object tree ({@code CDeformerTreeTable}).
 *
 * <p>Synthetic nodes live strictly in the UI tree layer and never alter {@code .cmo3} model
 * graphs. Like native deformers, each custom object may have a parent (either another custom
 * object via {@link #parentObjectId()} or a native deformer via
 * {@link #parentNativeDeformerGuid()}) and children (both child custom objects and native
 * Cubism deformers/ArtMeshes/ArtPaths listed in {@link #childNativeObjectGuids()}).</p>
 *
 * @param modelGuid owning Cubism model GUID string
 * @param objectId stable plugin-scoped object identifier within the model
 * @param typeId registered {@link DeformerTreeCustomObjectType#typeId()}
 * @param displayName primary text rendered on the Deformer tree row
 * @param parentObjectId optional parent custom object ID within the same plugin and model
 * @param parentNativeDeformerGuid optional native Cubism deformer GUID under which this node appears
 * @param childNativeObjectGuids optional native Cubism object GUIDs nested as UI children of this node
 * @param status visual status category for row tinting and badge emphasis
 * @param statusBadge optional short badge suffix appended to the display name
 * @param tooltip optional hover tooltip text
 * @param visible toggle state shown in the Deformer tree eye column
 * @param locked toggle state shown in the Deformer tree lock column
 * @param iconOverride optional row-specific icon overriding the type default icon
 * @param linkedTargetGuids optional native Cubism object GUIDs associated with this custom object
 */
public record DeformerTreeCustomObject(
        String modelGuid,
        String objectId,
        String typeId,
        String displayName,
        Optional<String> parentObjectId,
        Optional<String> parentNativeDeformerGuid,
        List<String> childNativeObjectGuids,
        DeformerTreeCustomObjectStatus status,
        String statusBadge,
        String tooltip,
        boolean visible,
        boolean locked,
        Optional<UiRasterImage> iconOverride,
        List<String> linkedTargetGuids) {

    /**
     * Validates required identifiers and normalizes optional fields.
     *
     * @param modelGuid the model guid
     * @param objectId the object ID
     * @param typeId the type ID
     * @param displayName the display name
     * @param parentObjectId the parent custom object ID
     * @param parentNativeDeformerGuid the parent native deformer GUID
     * @param childNativeObjectGuids the child native object GUIDs
     * @param status the status
     * @param statusBadge the status badge
     * @param tooltip the tooltip
     * @param visible the visible flag
     * @param locked the locked flag
     * @param iconOverride the icon override
     * @param linkedTargetGuids the linked target GUIDs
     */
    public DeformerTreeCustomObject {
        modelGuid = DeformerTreeContracts.requireText(modelGuid, "modelGuid");
        objectId = DeformerTreeContracts.requireText(objectId, "objectId");
        typeId = DeformerTreeContracts.requireText(typeId, "typeId");
        displayName = DeformerTreeContracts.requireText(displayName, "displayName");
        parentObjectId = Objects.requireNonNull(parentObjectId, "parentObjectId")
                .map(String::trim)
                .filter(s -> !s.isEmpty());
        parentNativeDeformerGuid = Objects.requireNonNull(parentNativeDeformerGuid, "parentNativeDeformerGuid")
                .map(String::trim)
                .filter(s -> !s.isEmpty());
        childNativeObjectGuids = List.copyOf(Objects.requireNonNull(childNativeObjectGuids, "childNativeObjectGuids"));
        status = Objects.requireNonNull(status, "status");
        statusBadge = statusBadge == null ? "" : statusBadge.trim();
        tooltip = tooltip == null ? "" : tooltip.trim();
        iconOverride = Objects.requireNonNull(iconOverride, "iconOverride");
        linkedTargetGuids = List.copyOf(Objects.requireNonNull(linkedTargetGuids, "linkedTargetGuids"));
    }

    /**
     * Creates a builder initialized with mandatory identifiers.
     *
     * @param modelGuid owning model GUID
     * @param objectId stable object identifier
     * @param typeId registered custom type identifier
     * @param displayName row display text
     * @return mutable builder instance
     */
    public static Builder builder(
            final String modelGuid, final String objectId, final String typeId, final String displayName) {
        return new Builder(modelGuid, objectId, typeId, displayName);
    }

    /**
     * Fluent builder for {@link DeformerTreeCustomObject}.
     */
    public static final class Builder {
        private final String modelGuid;
        private final String objectId;
        private final String typeId;
        private final String displayName;
        private Optional<String> parentObjectId = Optional.empty();
        private Optional<String> parentNativeDeformerGuid = Optional.empty();
        private List<String> childNativeObjectGuids = List.of();
        private DeformerTreeCustomObjectStatus status = DeformerTreeCustomObjectStatus.ACTIVE;
        private String statusBadge = "";
        private String tooltip = "";
        private boolean visible = true;
        private boolean locked;
        private Optional<UiRasterImage> iconOverride = Optional.empty();
        private List<String> linkedTargetGuids = List.of();

        private Builder(final String modelGuid, final String objectId, final String typeId, final String displayName) {
            this.modelGuid = modelGuid;
            this.objectId = objectId;
            this.typeId = typeId;
            this.displayName = displayName;
        }

        /**
         * Sets the optional parent custom object ID under which this node nests.
         *
         * @param value parent custom object ID
         * @return this builder
         */
        public Builder parentObjectId(final Optional<String> value) {
            this.parentObjectId = Objects.requireNonNull(value, "parentObjectId");
            return this;
        }

        /**
         * Sets the optional native deformer GUID under which this node nests.
         *
         * @param value parent native deformer GUID
         * @return this builder
         */
        public Builder parentNativeDeformerGuid(final Optional<String> value) {
            this.parentNativeDeformerGuid = Objects.requireNonNull(value, "parentNativeDeformerGuid");
            return this;
        }

        /**
         * Sets the native Cubism object GUIDs nested as UI children beneath this node.
         *
         * @param value native child object GUID list
         * @return this builder
         */
        public Builder childNativeObjectGuids(final List<String> value) {
            this.childNativeObjectGuids = List.copyOf(Objects.requireNonNull(value, "childNativeObjectGuids"));
            return this;
        }

        /**
         * Sets the visual status state.
         *
         * @param value status category
         * @return this builder
         */
        public Builder status(final DeformerTreeCustomObjectStatus value) {
            this.status = Objects.requireNonNull(value, "status");
            return this;
        }

        /**
         * Sets the optional compact badge suffix.
         *
         * @param value status badge text
         * @return this builder
         */
        public Builder statusBadge(final String value) {
            this.statusBadge = value == null ? "" : value;
            return this;
        }

        /**
         * Sets the optional hover tooltip text.
         *
         * @param value tooltip text
         * @return this builder
         */
        public Builder tooltip(final String value) {
            this.tooltip = value == null ? "" : value;
            return this;
        }

        /**
         * Sets the eye-column toggle state.
         *
         * @param value visibility flag
         * @return this builder
         */
        public Builder visible(final boolean value) {
            this.visible = value;
            return this;
        }

        /**
         * Sets the lock-column toggle state.
         *
         * @param value lock flag
         * @return this builder
         */
        public Builder locked(final boolean value) {
            this.locked = value;
            return this;
        }

        /**
         * Sets a row-specific raster icon override.
         *
         * @param value icon override
         * @return this builder
         */
        public Builder iconOverride(final Optional<UiRasterImage> value) {
            this.iconOverride = Objects.requireNonNull(value, "iconOverride");
            return this;
        }

        /**
         * Sets native model object GUIDs associated with this custom object.
         *
         * @param value linked target GUID list
         * @return this builder
         */
        public Builder linkedTargetGuids(final List<String> value) {
            this.linkedTargetGuids = List.copyOf(Objects.requireNonNull(value, "linkedTargetGuids"));
            return this;
        }

        /**
         * Builds an immutable {@link DeformerTreeCustomObject}.
         *
         * @return immutable custom object snapshot
         */
        public DeformerTreeCustomObject build() {
            return new DeformerTreeCustomObject(
                    modelGuid,
                    objectId,
                    typeId,
                    displayName,
                    parentObjectId,
                    parentNativeDeformerGuid,
                    childNativeObjectGuids,
                    status,
                    statusBadge,
                    tooltip,
                    visible,
                    locked,
                    iconOverride,
                    linkedTargetGuids);
        }
    }
}
