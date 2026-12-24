package dev.turboism.sdk.ui.partstree;

import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of one plugin-owned custom object displayed inside the Cubism Parts tree.
 *
 * <p>Synthetic nodes live strictly in the UI tree layer and never alter {@code .cmo3} model
 * graphs.</p>
 *
 * @param modelGuid owning Cubism model GUID string
 * @param objectId stable plugin-scoped object identifier within the model
 * @param typeId registered {@link PartsTreeCustomObjectType#typeId()}
 * @param displayName primary text rendered on the Parts tree row
 * @param parentPartId optional Part under which the node appears; empty places it under root
 * @param status visual status category for row tinting and badge emphasis
 * @param statusBadge optional short badge suffix appended to the display name
 * @param tooltip optional hover tooltip text
 * @param visible toggle state shown in the Parts tree eye column
 * @param locked toggle state shown in the Parts tree lock column
 * @param iconOverride optional row-specific icon overriding the type default icon
 * @param linkedTargetGuids optional native Cubism object GUIDs associated with this custom object
 */
public record PartsTreeCustomObject(
        String modelGuid,
        String objectId,
        String typeId,
        String displayName,
        Optional<PartId> parentPartId,
        PartsTreeCustomObjectStatus status,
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
     * @param parentPartId the parent part ID
     * @param status the status
     * @param statusBadge the status badge
     * @param tooltip the tooltip
     * @param visible the visible
     * @param locked the locked
     * @param iconOverride the icon override
     * @param linkedTargetGuids the linked target guids
     */
    public PartsTreeCustomObject {
        modelGuid = PartsTreeContracts.requireText(modelGuid, "modelGuid");
        objectId = PartsTreeContracts.requireText(objectId, "objectId");
        typeId = PartsTreeContracts.requireText(typeId, "typeId");
        displayName = PartsTreeContracts.requireText(displayName, "displayName");
        parentPartId = Objects.requireNonNull(parentPartId, "parentPartId");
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
     * Fluent builder for {@link PartsTreeCustomObject}.
     */
    public static final class Builder {
        private final String modelGuid;
        private final String objectId;
        private final String typeId;
        private final String displayName;
        private Optional<PartId> parentPartId = Optional.empty();
        private PartsTreeCustomObjectStatus status = PartsTreeCustomObjectStatus.ACTIVE;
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
         * Sets the parent Part under which the node renders.
         *
         * @param value the value
         * @return the parent part ID
         */
        public Builder parentPartId(final Optional<PartId> value) {
            this.parentPartId = Objects.requireNonNull(value, "parentPartId");
            return this;
        }

        /**
         * Sets the visual status state.
         *
         * @param value the value
         * @return the status
         */
        public Builder status(final PartsTreeCustomObjectStatus value) {
            this.status = Objects.requireNonNull(value, "status");
            return this;
        }

        /**
         * Sets the optional compact badge suffix.
         *
         * @param value the value
         * @return the status badge
         */
        public Builder statusBadge(final String value) {
            this.statusBadge = value == null ? "" : value;
            return this;
        }

        /**
         * Sets the optional hover tooltip text.
         *
         * @param value the value
         * @return the tooltip
         */
        public Builder tooltip(final String value) {
            this.tooltip = value == null ? "" : value;
            return this;
        }

        /**
         * Sets the eye-column toggle state.
         *
         * @param value the value
         * @return the visible
         */
        public Builder visible(final boolean value) {
            this.visible = value;
            return this;
        }

        /**
         * Sets the lock-column toggle state.
         *
         * @param value the value
         * @return the locked
         */
        public Builder locked(final boolean value) {
            this.locked = value;
            return this;
        }

        /**
         * Sets a row-specific raster icon override.
         *
         * @param value the value
         * @return the icon override
         */
        public Builder iconOverride(final Optional<UiRasterImage> value) {
            this.iconOverride = Objects.requireNonNull(value, "iconOverride");
            return this;
        }

        /**
         * Sets native model object GUIDs associated with this custom object.
         *
         * @param value the value
         * @return the linked target guids
         */
        public Builder linkedTargetGuids(final List<String> value) {
            this.linkedTargetGuids = List.copyOf(Objects.requireNonNull(value, "linkedTargetGuids"));
            return this;
        }

        /**
         * Builds an immutable {@link PartsTreeCustomObject}.
         *
         * @return the resulting {@code PartsTreeCustomObject}
         */
        public PartsTreeCustomObject build() {
            return new PartsTreeCustomObject(
                    modelGuid,
                    objectId,
                    typeId,
                    displayName,
                    parentPartId,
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
