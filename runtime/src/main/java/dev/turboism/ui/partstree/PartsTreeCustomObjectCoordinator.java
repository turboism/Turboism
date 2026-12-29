package dev.turboism.ui.partstree;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.ui.customtree.CustomTreeObjectCoordinator;
import dev.turboism.ui.customtree.CustomTreeObjectDescriptor;
import dev.turboism.ui.customtree.CustomTreeSyntheticEntrySupport;
import java.util.List;
import java.util.Optional;

/**
 * Session-scoped authority owning registered Parts tree custom object types and synthetic entries.
 */
public final class PartsTreeCustomObjectCoordinator
        extends CustomTreeObjectCoordinator<PartsTreeCustomObjectType, PartsTreeCustomObject, PartsTreeSyntheticEntry> {

    private static final String LIFECYCLE_EVENT_OWNER_ID = "turboism.runtime.parts-tree-custom-objects";
    private static final String REFRESH_EVENT_OWNER_ID = "turboism.runtime.parts-tree-custom-object-coordinator";
    private static final String TYPE_LABEL_PREFIX = "Parts tree custom object type";

    static final CustomTreeObjectDescriptor<PartsTreeCustomObjectType, PartsTreeCustomObject, PartsTreeSyntheticEntry>
            DESCRIPTOR = new Descriptor();

    /** Creates a session-scoped Parts tree custom object coordinator. */
    public PartsTreeCustomObjectCoordinator() {
        super(DESCRIPTOR, LIFECYCLE_EVENT_OWNER_ID, REFRESH_EVENT_OWNER_ID, TYPE_LABEL_PREFIX);
    }

    private static final class Descriptor
            implements CustomTreeObjectDescriptor<
                    PartsTreeCustomObjectType, PartsTreeCustomObject, PartsTreeSyntheticEntry> {

        @Override
        public String typeIdOfType(final PartsTreeCustomObjectType type) {
            return type.typeId();
        }

        @Override
        public String typeIdOfObject(final PartsTreeCustomObject object) {
            return object.typeId();
        }

        @Override
        public String modelGuidOf(final PartsTreeCustomObject object) {
            return object.modelGuid();
        }

        @Override
        public String objectIdOf(final PartsTreeCustomObject object) {
            return object.objectId();
        }

        @Override
        public String tooltipOf(final PartsTreeCustomObject object) {
            return object.tooltip();
        }

        @Override
        public Optional<PartId> parentTargetOf(final PartsTreeCustomObject object) {
            return object.parentPartId();
        }

        @Override
        public CustomTreeSyntheticEntrySupport.StatusTone statusToneOf(final PartsTreeCustomObject object) {
            return mapTone(object.status());
        }

        @Override
        public PartsTreeSyntheticEntry createEntry(
                final String pluginId, final PartsTreeCustomObject object, final PartsTreeCustomObjectType type) {
            return new PartsTreeSyntheticEntry(pluginId, object, type);
        }

        @Override
        public List<MenuAction<PartsTreeCustomObject>> actionsOf(final PartsTreeCustomObjectType type) {
            return type.actions().stream()
                    .map(a ->
                            new MenuAction<>(a.id(), a.label(), a.separatorBefore(), a.visibleWhen(), a.enabledWhen()))
                    .toList();
        }

        @Override
        public Optional<PanelView> buildInspectorView(final PartsTreeSyntheticEntry entry) {
            return entry.type().handler().buildInspectorView(entry.object());
        }

        @Override
        public void onInspectorAction(
                final PartsTreeSyntheticEntry entry, final String actionId, final Optional<UiActionEvent> event) {
            entry.type().handler().onInspectorAction(entry.object(), actionId, event);
        }

        @Override
        public void onSelected(final PartsTreeSyntheticEntry entry) {
            entry.type().handler().onSelected(entry.object());
        }

        @Override
        public void onActivated(final PartsTreeSyntheticEntry entry) {
            entry.type().handler().onActivated(entry.object());
        }

        @Override
        public void onAction(final PartsTreeSyntheticEntry entry, final String actionId) {
            entry.type().handler().onAction(entry.object(), actionId);
        }

        @Override
        public void onDeleteRequested(final PartsTreeSyntheticEntry entry) {
            entry.type().handler().onDeleteRequested(entry.object());
        }

        @Override
        public void onVisibilityToggled(final PartsTreeSyntheticEntry entry, final boolean visible) {
            entry.type().handler().onVisibilityToggled(entry.object(), visible);
        }

        @Override
        public void onLockToggled(final PartsTreeSyntheticEntry entry, final boolean locked) {
            entry.type().handler().onLockToggled(entry.object(), locked);
        }

        private static CustomTreeSyntheticEntrySupport.StatusTone mapTone(final PartsTreeCustomObjectStatus status) {
            return switch (status) {
                case ACTIVE -> CustomTreeSyntheticEntrySupport.StatusTone.ACTIVE;
                case PAUSED -> CustomTreeSyntheticEntrySupport.StatusTone.PAUSED;
                case WARNING -> CustomTreeSyntheticEntrySupport.StatusTone.WARNING;
                case ERROR -> CustomTreeSyntheticEntrySupport.StatusTone.ERROR;
            };
        }
    }
}
