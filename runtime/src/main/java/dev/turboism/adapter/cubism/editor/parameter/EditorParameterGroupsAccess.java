package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterGroupsReadSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

/** Verified projection of the Editor parameter-group hierarchy. */
public final class EditorParameterGroupsAccess implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final EditorParameterCallSites callSites;
    private final boolean ownsCallSites;
    private final BiConsumer<String, Object> modelGuard;
    private final EditorParameterStructureAccess structureAccess;

    /**
     * Creates a new editor parameter groups access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param structureAccess structure access
     */
    public EditorParameterGroupsAccess(
            final VerifiedMemberResolver resolver,
            final BiConsumer<String, Object> modelGuard,
            final EditorParameterStructureAccess structureAccess) {
        this(resolver, modelGuard, structureAccess, null);
    }

    /**
     * Creates a new editor parameter groups access instance sharing a session call-site table.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param structureAccess structure access
     * @param sharedCallSites optional shared call-site table owned by the caller
     */
    public EditorParameterGroupsAccess(
            final VerifiedMemberResolver resolver,
            final BiConsumer<String, Object> modelGuard,
            final EditorParameterStructureAccess structureAccess,
            final EditorParameterCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorParameterCallSites.open(this.resolver);
        this.ownsCallSites = sharedCallSites == null;
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.structureAccess = Objects.requireNonNull(structureAccess, "structureAccess");
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    /**
     * Performs groups on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return groups result
     */
    public ParameterGroups groups(final String identity, final Object source, final Object model) {
        return new EditorParameterGroups(identity, source, model);
    }

    private Object rootGroup(final Object source) {
        if (!resolver.authorizesFeature(
                EditorParameterGroupsReadSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterGroupsReadSelectorContract.CAPABILITY_ID,
                EditorParameterGroupsReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter-group access is unavailable without exact verified host evidence.");
        }
        final Object root = callSites.invoke("cubism.editor-model.model-source.root-parameter-group", source);
        if (!callSites.isInstance("cubism.editor-model.parameter-group.class", root)) {
            throw unavailable("Editor root parameter group is unavailable.");
        }
        return root;
    }

    private record GroupTreeIndex(List<Object> orderedGroups, Map<ParameterGroupId, Object> groupsById) {}

    private GroupTreeIndex scanTree(final Object source) {
        final List<Object> orderedGroups = new ArrayList<>();
        final Map<ParameterGroupId, Object> groupsById = new HashMap<>();
        final Set<Object> identities = Collections.newSetFromMap(new IdentityHashMap<>());
        final ArrayDeque<Object> stack = new ArrayDeque<>();
        stack.push(rootGroup(source));
        while (!stack.isEmpty()) {
            final Object candidate = stack.pop();
            if (!identities.add(candidate)) {
                throw unavailable("Editor parameter group hierarchy contains a cycle.");
            }
            final ParameterGroupId candidateId = groupId(candidate);
            if (groupsById.putIfAbsent(candidateId, candidate) != null) {
                throw unavailable("Editor parameter group identifiers are not unique.");
            }
            orderedGroups.add(candidate);
            final List<Object> kids = children(candidate);
            for (int i = kids.size() - 1; i >= 0; i--) {
                final Object child = kids.get(i);
                if (callSites.isInstance("cubism.editor-model.parameter-group.class", child)) {
                    stack.push(child);
                }
            }
        }
        return new GroupTreeIndex(List.copyOf(orderedGroups), Collections.unmodifiableMap(groupsById));
    }

    private boolean treeContains(final Object source, final Object expected) {
        final Set<Object> identities = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<ParameterGroupId> ids = new HashSet<>();
        final ArrayDeque<Object> pending = new ArrayDeque<>();
        boolean found = false;
        pending.add(rootGroup(source));
        while (!pending.isEmpty()) {
            final Object candidate = pending.removeFirst();
            if (!identities.add(candidate)) {
                throw unavailable("Editor parameter group hierarchy contains a cycle.");
            }
            if (!ids.add(groupId(candidate))) {
                throw unavailable("Editor parameter group identifiers are not unique.");
            }
            found |= candidate == expected;
            for (Object child : children(candidate)) {
                if (callSites.isInstance("cubism.editor-model.parameter-group.class", child)) {
                    pending.addLast(child);
                }
            }
        }
        return found;
    }

    private List<Object> children(final Object group) {
        final Object raw = callSites.invoke("cubism.editor-model.parameter-group.children", group);
        if (!(raw instanceof List<?> children)) {
            throw unavailable("Editor parameter group children are unavailable.");
        }
        return List.copyOf(children);
    }

    private ParameterGroupId groupId(final Object group) {
        final Object rawId = callSites.invoke("cubism.editor-model.parameter-group.id", group);
        return new ParameterGroupId(text(callSites.invoke("cubism.editor-model.id.value", rawId)));
    }

    private final class EditorParameterGroups implements ParameterGroups {
        private final String identity;
        private final Object source;
        private final Object model;

        private EditorParameterGroups(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        private void current() {
            modelGuard.accept(identity, model);
        }

        @Override
        public List<ParameterGroup> all() {
            current();
            final List<Object> ordered = scanTree(source).orderedGroups();
            final List<ParameterGroup> groups = new ArrayList<>(ordered.size());
            for (final Object rawGroup : ordered) {
                groups.add(new EditorParameterGroup(identity, source, model, rawGroup));
            }
            return List.copyOf(groups);
        }

        @Override
        public ParameterGroup root() {
            current();
            return new EditorParameterGroup(identity, source, model, rootGroup(source));
        }

        @Override
        public ParameterGroup find(final ParameterGroupId id) {
            Objects.requireNonNull(id, "id");
            current();
            final Object match = scanTree(source).groupsById().get(id);
            if (match == null) {
                throw new NoSuchElementException("Cubism parameter group is absent: " + id.value());
            }
            return new EditorParameterGroup(identity, source, model, match);
        }
        /**
         * Creates a new parameter folder as the last child of the root group, through the host's own
         * undoable command ("Turboism: Create Parameter Folder").
         *
         * <p>The model is checked for currency before and after the write, so the call fails rather
         * than mutating a model the Editor has since replaced. Runs on the Cubism host thread.
         *
         * @param name the folder name, non-null and non-blank
         * @return a live handle to the newly created group
         * @throws NullPointerException          if {@code name} is null
         * @throws IllegalArgumentException      if {@code name} is blank
         * @throws UnsupportedOperationException if the host lacks the exact verified evidence this
         *                                       slice requires
         * @throws NoSuchElementException        if the created group cannot be found afterwards
         */
        @Override
        public ParameterGroup addGroup(final String name) {
            return EditorHostThread.dispatch("Cubism parameter groups", () -> {
                current();
                final ParameterGroupId created = structureAccess.addGroup(identity, source, model, name);
                return new EditorParameterGroup(identity, source, model, requireGroupById(created));
            });
        }

        @Override
        public void removeGroup(final ParameterGroupId id) {
            current();
            structureAccess.removeGroup(identity, source, model, id);
        }

        @Override
        public void moveParameter(final ParameterId parameterId, final ParameterGroupId targetGroupId) {
            current();
            structureAccess.moveParameter(identity, source, model, parameterId, targetGroupId);
        }

        @Override
        public void moveParameter(
                final ParameterId parameterId, final ParameterGroupId targetGroupId, final int insertIndex) {
            current();
            structureAccess.moveParameter(identity, source, model, parameterId, targetGroupId, insertIndex);
        }

        private Object requireGroupById(final ParameterGroupId id) {
            final java.util.ArrayDeque<Object> pending = new java.util.ArrayDeque<>();
            pending.add(rootGroup(source));
            while (!pending.isEmpty()) {
                final Object candidate = pending.removeFirst();
                if (groupId(candidate).equals(id)) return candidate;
                for (Object child : children(candidate)) {
                    if (callSites.isInstance("cubism.editor-model.parameter-group.class", child)) {
                        pending.addLast(child);
                    }
                }
            }
            throw new NoSuchElementException("Cubism parameter group is absent: " + id.value());
        }
    }

    private final class EditorParameterGroup
            implements ParameterGroup, dev.turboism.core.event.DeferredSemanticLifecycleScope.VetoGuarded {
        private final String identity;
        private final Object source;
        private final Object model;
        private final Object group;

        private EditorParameterGroup(
                final String identity, final Object source, final Object model, final Object group) {
            this.identity = identity;
            this.source = source;
            this.model = model;
            this.group = group;
        }

        private void current() {
            modelGuard.accept(identity, model);
            if (!callSites.isInstance("cubism.editor-model.parameter-group.class", group)
                    || !treeContains(source, group)) {
                throw unavailable("Editor parameter group is unavailable.");
            }
        }

        @Override
        public ParameterGroupId id() {
            current();
            return groupId(group);
        }

        @Override
        public Optional<String> name() {
            current();
            final Object value = callSites.invoke("cubism.editor-model.parameter-group.name", group);
            if (value == null) {
                return Optional.empty();
            }
            if (!(value instanceof String text)) {
                throw unavailable("Editor parameter group name is invalid.");
            }
            return text.isBlank() ? Optional.empty() : Optional.of(text);
        }

        @Override
        public Optional<String> description() {
            current();
            if (!EditorParameterGroupsReadSelectorContract.OPTIONAL_ALIASES.stream()
                    .allMatch(resolver::hasAlias)) {
                return Optional.empty();
            }
            final Object value = resolver.invoke("cubism.editor-model.parameter-group.description", group);
            if (value == null) {
                return Optional.empty();
            }
            if (!(value instanceof String text)) {
                throw unavailable("Editor parameter group description is invalid.");
            }
            return Optional.of(text);
        }

        @Override
        public void setDescription(final String description) {
            Objects.requireNonNull(description, "description");
            current();
            structureAccess.setGroupDescription(identity, source, model, id(), description);
        }

        @Override
        public Optional<ParameterGroupId> parentId() {
            current();
            final Object parent = callSites.invoke("cubism.editor-model.parameter-group.parent", group);
            if (parent == null) {
                return Optional.empty();
            }
            if (!callSites.isInstance("cubism.editor-model.parameter-group.class", parent)) {
                throw unavailable("Editor parent parameter group is invalid.");
            }
            return Optional.of(groupId(parent));
        }

        @Override
        public List<ParameterGroupId> childGroupIds() {
            current();
            return children(group).stream()
                    .filter(child -> callSites.isInstance("cubism.editor-model.parameter-group.class", child))
                    .map(EditorParameterGroupsAccess.this::groupId)
                    .toList();
        }

        @Override
        public List<ParameterId> parameterIds() {
            current();
            return children(group).stream()
                    .filter(child -> callSites.isInstance("cubism.editor-model.parameter-source.class", child))
                    .map(child -> new ParameterId(text(callSites.invoke(
                            "cubism.editor-model.id.value",
                            callSites.invoke("cubism.editor-model.parameter-source.id", child)))))
                    .toList();
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.ParameterGroupChild> orderedChildren() {
            current();
            return children(group).stream()
                    .map(child -> {
                        if (callSites.isInstance("cubism.editor-model.parameter-group.class", child)) {
                            return dev.turboism.sdk.cubism.model.ParameterGroupChild.group(groupId(child));
                        }
                        if (callSites.isInstance("cubism.editor-model.parameter-source.class", child)) {
                            return dev.turboism.sdk.cubism.model.ParameterGroupChild.parameter(
                                    new ParameterId(text(callSites.invoke(
                                            "cubism.editor-model.id.value",
                                            callSites.invoke("cubism.editor-model.parameter-source.id", child)))));
                        }
                        throw unavailable("Editor parameter folder contains an unknown entry type.");
                    })
                    .toList();
        }

        @Override
        public void rename(final String name) {
            current();
            structureAccess.renameGroup(identity, source, model, id(), name);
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
}
