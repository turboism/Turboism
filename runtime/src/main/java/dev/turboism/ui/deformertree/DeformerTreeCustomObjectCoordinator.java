package dev.turboism.ui.deformertree;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectStatus;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.sdk.ui.deformertree.DeformerTreeParentTarget;
import dev.turboism.ui.customtree.CustomTreeObjectCoordinator;
import dev.turboism.ui.customtree.CustomTreeObjectDescriptor;
import dev.turboism.ui.customtree.CustomTreeSyntheticEntrySupport;
import java.util.List;
import java.util.Optional;

/**
 * Session-scoped authority owning registered Deformer tree custom object types and synthetic
 * entries.
 */
public final class DeformerTreeCustomObjectCoordinator
        extends CustomTreeObjectCoordinator<
                DeformerTreeCustomObjectType, DeformerTreeCustomObject, DeformerTreeSyntheticEntry> {

    private static final String LIFECYCLE_EVENT_OWNER_ID = "turboism.runtime.deformer-tree-custom-objects";
    private static final String REFRESH_EVENT_OWNER_ID = "turboism.runtime.deformer-tree-custom-object-coordinator";
    private static final String TYPE_LABEL_PREFIX = "Deformer tree custom object type";

    static final CustomTreeObjectDescriptor<
                    DeformerTreeCustomObjectType, DeformerTreeCustomObject, DeformerTreeSyntheticEntry>
            DESCRIPTOR = new Descriptor();

    /** Creates a session-scoped Deformer tree custom object coordinator. */
    public DeformerTreeCustomObjectCoordinator() {
        super(DESCRIPTOR, LIFECYCLE_EVENT_OWNER_ID, REFRESH_EVENT_OWNER_ID, TYPE_LABEL_PREFIX);
    }

    private static final class Descriptor
            implements CustomTreeObjectDescriptor<
                    DeformerTreeCustomObjectType, DeformerTreeCustomObject, DeformerTreeSyntheticEntry> {

        @Override
        public String typeIdOfType(final DeformerTreeCustomObjectType type) {
            return type.typeId();
        }

        @Override
        public String typeIdOfObject(final DeformerTreeCustomObject object) {
            return object.typeId();
        }

        @Override
        public String modelGuidOf(final DeformerTreeCustomObject object) {
            return object.modelGuid();
        }

        @Override
        public String objectIdOf(final DeformerTreeCustomObject object) {
            return object.objectId();
        }

        @Override
        public String tooltipOf(final DeformerTreeCustomObject object) {
            return object.tooltip();
        }

        @Override
        public Optional<DeformerTreeParentTarget> parentTargetOf(final DeformerTreeCustomObject object) {
            return object.parentObjectId()
                    .<DeformerTreeParentTarget>map(DeformerTreeParentTarget.CustomObject::new)
                    .or(() -> object.parentNativeDeformerGuid().map(DeformerTreeParentTarget.NativeObject::new));
        }

        @Override
        public CustomTreeSyntheticEntrySupport.StatusTone statusToneOf(final DeformerTreeCustomObject object) {
            return mapTone(object.status());
        }

        @Override
        public DeformerTreeSyntheticEntry createEntry(
                final String pluginId, final DeformerTreeCustomObject object, final DeformerTreeCustomObjectType type) {
            return new DeformerTreeSyntheticEntry(pluginId, object, type);
        }

        @Override
        public List<MenuAction<DeformerTreeCustomObject>> actionsOf(final DeformerTreeCustomObjectType type) {
            return type.actions().stream()
                    .map(a ->
                            new MenuAction<>(a.id(), a.label(), a.separatorBefore(), a.visibleWhen(), a.enabledWhen()))
                    .toList();
        }

        @Override
        public Optional<PanelView> buildInspectorView(final DeformerTreeSyntheticEntry entry) {
            return entry.type().handler().buildInspectorView(entry.object());
        }

        @Override
        public void onInspectorAction(
                final DeformerTreeSyntheticEntry entry, final String actionId, final Optional<UiActionEvent> event) {
            entry.type().handler().onInspectorAction(entry.object(), actionId, event);
        }

        @Override
        public void onSelected(final DeformerTreeSyntheticEntry entry) {
            entry.type().handler().onSelected(entry.object());
        }

        @Override
        public void onActivated(final DeformerTreeSyntheticEntry entry) {
            entry.type().handler().onActivated(entry.object());
        }

        @Override
        public void onAction(final DeformerTreeSyntheticEntry entry, final String actionId) {
            entry.type().handler().onAction(entry.object(), actionId);
        }

        @Override
        public void onDeleteRequested(final DeformerTreeSyntheticEntry entry) {
            entry.type().handler().onDeleteRequested(entry.object());
        }

        @Override
        public void onVisibilityToggled(final DeformerTreeSyntheticEntry entry, final boolean visible) {
            entry.type().handler().onVisibilityToggled(entry.object(), visible);
        }

        @Override
        public void onLockToggled(final DeformerTreeSyntheticEntry entry, final boolean locked) {
            entry.type().handler().onLockToggled(entry.object(), locked);
        }

        private static CustomTreeSyntheticEntrySupport.StatusTone mapTone(final DeformerTreeCustomObjectStatus status) {
            return switch (status) {
                case ACTIVE -> CustomTreeSyntheticEntrySupport.StatusTone.ACTIVE;
                case PAUSED -> CustomTreeSyntheticEntrySupport.StatusTone.PAUSED;
                case WARNING -> CustomTreeSyntheticEntrySupport.StatusTone.WARNING;
                case ERROR -> CustomTreeSyntheticEntrySupport.StatusTone.ERROR;
            };
        }
    }
}
