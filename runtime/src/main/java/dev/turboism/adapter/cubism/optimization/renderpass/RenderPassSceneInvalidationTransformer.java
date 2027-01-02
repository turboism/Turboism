package dev.turboism.adapter.cubism.optimization.renderpass;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Fail-closed event-driven invalidation transformer for the render-pass flat active renderer cache
 * and sort-key version reuse.
 *
 * <p>Instruments exact scene-graph topology, visibility, disposal, renderer-binding, and draw-order
 * mutation methods across {@code GEntity}, {@code Entities}, {@code GComponent}, {@code AGRenderer},
 * {@code ACDrawable}, {@code OnionSkinForFormAnimation}, {@code OnionSkinForModel}, and (on Cubism
 * 5.3.x) {@code CPart} and {@code CAlias}. Every mutation increments either
 * {@link RenderPassTraversalBridge#TOPOLOGY_EPOCH_PROPERTY} or
 * {@link RenderPassTraversalBridge#DRAW_ORDER_EPOCH_PROPERTY} via zero-allocation
 * {@code AtomicLong.incrementAndGet()}. {@code GEntity.dispose()} also evicts the disposed root
 * from the flat cache via {@link RenderPassTraversalBridge#TRAVERSAL_EVICT_PROPERTY}. Simple
 * property setters include a no-op diff guard so redundant per-frame setter calls with identical
 * values do not spuriously invalidate the cache.</p>
 */
public final class RenderPassSceneInvalidationTransformer implements ClassFileTransformer {

    static {
        BytecodeContractTable.load(RenderPassTraversalTarget.TARGET_TABLE);
    }

    private static final String ENTITY_PARAM_DESC = "Lcom/live2d/graphics3d/entity/GEntity;";
    static final String ENTITY_GETTER_DESC = "()" + ENTITY_PARAM_DESC;
    private static final String RENDERER_PARAM_DESC = "Lcom/live2d/graphics3d/component/AGRenderer;";
    static final String RENDERER_GETTER_DESC = "()" + RENDERER_PARAM_DESC;
    static final String LIST_GETTER_DESC = "()Ljava/util/List;";
    private static final String BOOL_SETTER_DESC = "(Z)V";
    static final String BOOL_GETTER_DESC = "()Z";
    private static final String INT_SETTER_DESC = "(I)V";
    static final String INT_GETTER_DESC = "()I";
    private static final String VOID_DESC = "()V";

    private static final String SET_ENABLED_METHOD = "setEnabled";
    static final String GET_ENABLED_METHOD = "getEnabled";
    private static final String SET_IGNORE_GROUP_METHOD = "setIgnoreGroupRenderer";
    static final String GET_IGNORE_GROUP_METHOD = "getIgnoreGroupRenderer";
    private static final String SET_RENDERER_METHOD = "setRenderer";
    static final String GET_RENDERER_METHOD = "getRenderer";
    static final String GET_PARENT_ENTITY_METHOD = "getParentEntity";
    static final String GET_OWNER_ENTITY_METHOD = "getOwnerEntity";
    static final String GET_ENTITY_METHOD = "getEntity";
    static final String GET_SIZE_METHOD = "getSize";
    static final String GET_LIST_METHOD = "getList";
    private static final String INTERNAL_SET_RENDERER_CHANGED_METHOD = "internal_setRendererChanged";
    private static final String DISPOSE_METHOD = "dispose";

    private static final String ENTITIES_ADD_METHOD = "add";
    private static final String ENTITIES_ADD_DESC = "(" + ENTITY_PARAM_DESC + "I)V";
    private static final String ENTITIES_REMOVE_METHOD = "remove";
    private static final String ENTITIES_REMOVE_DESC = "(" + ENTITY_PARAM_DESC + ")V";
    private static final String ENTITIES_REMOVE_ALL_METHOD = "removeAll";
    private static final String ENTITIES_REMOVE_AT_METHOD = "removeAt";
    private static final String ENTITIES_SET_PARENT_METHOD = "internal_setParent$core";
    private static final String ENTITIES_SET_PARENT_DESC = "(" + ENTITY_PARAM_DESC + ")V";

    private static final String SET_SORTING_LAYER_METHOD = "setSortingLayer";
    static final String GET_SORTING_LAYER_METHOD = "getSortingLayer";
    private static final String SET_ORDER_IN_LAYER_METHOD = "setOrderInLayer";
    static final String GET_ORDER_IN_LAYER_METHOD = "getOrderInLayer";
    private static final String SET_RELATIVE_DRAW_ORDER_METHOD = "setRelativeDrawOrder";
    static final String GET_RELATIVE_DRAW_ORDER_METHOD = "getRelativeDrawOrder";

    private final ClassLoader loader;
    private final Path artifact;
    private final Map<String, Map<MethodKey, HookSpec>> hooksByOwner;
    private final int expectedMatches;
    private final int expectedSites;

    private volatile String failure;
    private volatile int matches;
    private volatile int sites;

    /**
     * Validates that every required mutation hook and no-op guard getter is declared in the
     * reference bytes of its host owner class before arming the transformer.
     *
     * @param loader admitted host class loader
     * @param artifact official host JAR path
     * @param target reviewed render-pass target metadata for the artifact version
     * @param referenceBytesByOwner reference bytecode for each required invalidation owner class
     * @throws IllegalArgumentException if any required owner class or method is absent
     */
    public RenderPassSceneInvalidationTransformer(
            final ClassLoader loader,
            final Path artifact,
            final RenderPassTraversalTarget target,
            final Map<String, byte[]> referenceBytesByOwner) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(referenceBytesByOwner, "referenceBytesByOwner");

        this.hooksByOwner = buildHooks(target);
        int totalSites = 0;
        for (final Map.Entry<String, Map<MethodKey, HookSpec>> entry : hooksByOwner.entrySet()) {
            final String owner = entry.getKey();
            final byte[] reference = referenceBytesByOwner.get(owner);
            if (reference == null) {
                throw new IllegalArgumentException("missing reference bytes for invalidation owner: " + owner);
            }
            final Set<MethodKey> declared = scanDeclaredMethods(reference);
            verifyRequiredHelpers(owner, declared);
            for (final HookSpec spec : entry.getValue().values()) {
                final MethodKey setterKey = new MethodKey(spec.methodName(), spec.methodDescriptor());
                if (!declared.contains(setterKey)) {
                    throw new IllegalArgumentException(
                            "invalidation hook absent: " + owner + "." + spec.methodName() + spec.methodDescriptor());
                }
                if (spec.getterName() != null) {
                    final MethodKey getterKey = new MethodKey(spec.getterName(), spec.getterDescriptor());
                    if (!declared.contains(getterKey)) {
                        throw new IllegalArgumentException("invalidation guard getter absent: " + owner + "."
                                + spec.getterName() + spec.getterDescriptor());
                    }
                }
                totalSites++;
            }
        }
        this.expectedMatches = hooksByOwner.size();
        this.expectedSites = totalSites;
    }

    private static void verifyRequiredHelpers(final String owner, final Set<MethodKey> declared) {
        if (RenderPassTraversalTarget.ENTITY_OWNER.equals(owner)) {
            requireDeclared(owner, declared, GET_RENDERER_METHOD, RENDERER_GETTER_DESC);
            requireDeclared(owner, declared, GET_ENABLED_METHOD, BOOL_GETTER_DESC);
            requireDeclared(owner, declared, GET_PARENT_ENTITY_METHOD, ENTITY_GETTER_DESC);
        } else if (RenderPassTraversalTarget.ENTITIES_OWNER.equals(owner)) {
            requireDeclared(owner, declared, GET_OWNER_ENTITY_METHOD, ENTITY_GETTER_DESC);
            requireDeclared(owner, declared, GET_PARENT_ENTITY_METHOD, ENTITY_GETTER_DESC);
            requireDeclared(owner, declared, GET_SIZE_METHOD, INT_GETTER_DESC);
            requireDeclared(owner, declared, GET_LIST_METHOD, LIST_GETTER_DESC);
        } else if (RenderPassTraversalTarget.COMPONENT_OWNER.equals(owner)) {
            requireDeclared(owner, declared, GET_ENTITY_METHOD, ENTITY_GETTER_DESC);
        }
    }

    private static void requireDeclared(
            final String owner, final Set<MethodKey> declared, final String method, final String descriptor) {
        if (!declared.contains(new MethodKey(method, descriptor))) {
            throw new IllegalArgumentException("invalidation helper absent: " + owner + "." + method + descriptor);
        }
    }

    /**
     * Returns the ordered list of host class internal names targeted for invalidation on {@code target}.
     *
     * @param target reviewed render-pass target metadata
     * @return immutable list of targeted host class internal names
     */
    public static List<String> targetOwners(final RenderPassTraversalTarget target) {
        Objects.requireNonNull(target, "target");
        final List<String> owners = new ArrayList<>();
        owners.add(RenderPassTraversalTarget.ENTITY_OWNER);
        owners.add(RenderPassTraversalTarget.ENTITIES_OWNER);
        owners.add(RenderPassTraversalTarget.COMPONENT_OWNER);
        owners.add(RenderPassTraversalTarget.RENDERER_OWNER);
        owners.add(RenderPassTraversalTarget.DRAWABLE_OWNER);
        owners.add(RenderPassTraversalTarget.ONION_SKIN_FORM_OWNER);
        owners.add(RenderPassTraversalTarget.ONION_SKIN_MODEL_OWNER);
        if (target.hasPartRelativeDrawOrder()) {
            owners.add(RenderPassTraversalTarget.PART_OWNER);
        }
        if (target.hasAliasRelativeDrawOrder()) {
            owners.add(RenderPassTraversalTarget.ALIAS_OWNER);
        }
        return List.copyOf(owners);
    }

    /**
     * Returns the latest fail-closed rejection reason, or {@code null}.
     *
     * @return fail-closed rejection reason, or {@code null} when none occurred
     */
    public String failure() {
        return failure;
    }

    /**
     * Returns the number of rewritten invalidation owner classes.
     *
     * @return count of matched and rewritten owner classes
     */
    public int matches() {
        return matches;
    }

    /**
     * Returns the expected number of rewritten invalidation owner classes.
     *
     * @return expected count of owner classes
     */
    public int expectedMatches() {
        return expectedMatches;
    }

    /**
     * Returns the total number of rewritten invalidation method sites.
     *
     * @return count of rewritten invalidation method sites
     */
    public int sites() {
        return sites;
    }

    /**
     * Returns the expected number of rewritten invalidation method sites.
     *
     * @return expected count of invalidation method sites
     */
    public int expectedSites() {
        return expectedSites;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String name,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        if (bytes == null || name == null) {
            return null;
        }
        final Map<MethodKey, HookSpec> ownerHooks = hooksByOwner.get(name);
        if (ownerHooks == null) {
            return null;
        }
        if (actualLoader != loader || !HostCodeSource.matchesArtifact(domain, artifact)) {
            failure = "unexpected loader or code source for " + name;
            return null;
        }
        try {
            final Map<MethodKey, Integer> maxLocalsByMethod = new HashMap<>();
            for (final HookSpec spec : ownerHooks.values()) {
                if (spec.guardTarget() != GuardTarget.NONE) {
                    maxLocalsByMethod.put(
                            new MethodKey(spec.methodName(), spec.methodDescriptor()),
                            DynamicLocalAllocator.scanMaxLocals(bytes, spec.methodName(), spec.methodDescriptor()));
                }
            }

            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            final int[] applied = {0};
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9, writer) {
                        private int classVersion;

                        @Override
                        public void visit(
                                final int version,
                                final int access,
                                final String className,
                                final String signature,
                                final String superName,
                                final String[] interfaces) {
                            this.classVersion = version;
                            super.visit(version, access, className, signature, superName, interfaces);
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String methodName,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor downstream =
                                    super.visitMethod(access, methodName, descriptor, signature, exceptions);
                            final MethodKey key = new MethodKey(methodName, descriptor);
                            final HookSpec spec = ownerHooks.get(key);
                            if (spec == null) {
                                return downstream;
                            }
                            applied[0]++;
                            final int baseLocal = maxLocalsByMethod.getOrDefault(key, -1);
                            return new RenderPassSceneInvalidationMethodVisitor(
                                    downstream, classVersion, spec, baseLocal);
                        }
                    },
                    ClassReader.EXPAND_FRAMES);

            if (applied[0] != ownerHooks.size()) {
                failure =
                        "invalidation site count mismatch for " + name + ": " + applied[0] + " != " + ownerHooks.size();
                return null;
            }
            final byte[] output = writer.toByteArray();
            matches++;
            sites += applied[0];
            return output;
        } catch (final Exception | LinkageError rejected) {
            final StackTraceElement[] trace = rejected.getStackTrace();
            failure = rejected + (trace.length == 0 ? "" : " at " + trace[0]);
            return null;
        }
    }

    private static Map<String, Map<MethodKey, HookSpec>> buildHooks(final RenderPassTraversalTarget target) {
        final Map<String, Map<MethodKey, HookSpec>> map = new LinkedHashMap<>();

        final Map<MethodKey, HookSpec> entityHooks = new LinkedHashMap<>();
        addHook(
                entityHooks,
                new HookSpec(
                        SET_ENABLED_METHOD,
                        BOOL_SETTER_DESC,
                        null,
                        GET_ENABLED_METHOD,
                        BOOL_GETTER_DESC,
                        GuardTarget.ENTITY_ENABLED,
                        InvalidationMode.ENTITY_THIS));
        if (target.hasIgnoreGroupRenderer()) {
            addHook(
                    entityHooks,
                    new HookSpec(
                            SET_IGNORE_GROUP_METHOD,
                            BOOL_SETTER_DESC,
                            null,
                            GET_IGNORE_GROUP_METHOD,
                            BOOL_GETTER_DESC,
                            GuardTarget.ENTITY_IGNORE_GROUP,
                            InvalidationMode.ENTITY_THIS));
        }
        addHook(
                entityHooks,
                new HookSpec(
                        SET_RENDERER_METHOD,
                        "(" + RENDERER_PARAM_DESC + ")V",
                        null,
                        GET_RENDERER_METHOD,
                        RENDERER_GETTER_DESC,
                        GuardTarget.ENTITY_RENDERER,
                        InvalidationMode.ENTITY_THIS));
        addHook(
                entityHooks,
                new HookSpec(
                        INTERNAL_SET_RENDERER_CHANGED_METHOD,
                        VOID_DESC,
                        null,
                        null,
                        null,
                        GuardTarget.NONE,
                        InvalidationMode.ENTITY_RENDERER_CHANGED));
        addHook(
                entityHooks,
                new HookSpec(
                        DISPOSE_METHOD,
                        VOID_DESC,
                        null,
                        GET_ENABLED_METHOD,
                        BOOL_GETTER_DESC,
                        GuardTarget.ENTITY_DISPOSE,
                        InvalidationMode.ENTITY_DISPOSE));
        map.put(RenderPassTraversalTarget.ENTITY_OWNER, Map.copyOf(entityHooks));

        final Map<MethodKey, HookSpec> entitiesHooks = new LinkedHashMap<>();
        addHook(
                entitiesHooks,
                new HookSpec(
                        ENTITIES_ADD_METHOD,
                        ENTITIES_ADD_DESC,
                        null,
                        GET_LIST_METHOD,
                        LIST_GETTER_DESC,
                        GuardTarget.ENTITIES_ADD,
                        InvalidationMode.ENTITIES_OWNER));
        addHook(
                entitiesHooks,
                new HookSpec(
                        ENTITIES_REMOVE_METHOD,
                        ENTITIES_REMOVE_DESC,
                        null,
                        GET_SIZE_METHOD,
                        INT_GETTER_DESC,
                        GuardTarget.ENTITIES_REMOVE,
                        InvalidationMode.ENTITIES_OWNER));
        addHook(
                entitiesHooks,
                new HookSpec(
                        ENTITIES_REMOVE_ALL_METHOD,
                        VOID_DESC,
                        null,
                        GET_SIZE_METHOD,
                        INT_GETTER_DESC,
                        GuardTarget.ENTITIES_REMOVE_ALL,
                        InvalidationMode.ENTITIES_OWNER));
        addHook(
                entitiesHooks,
                new HookSpec(
                        ENTITIES_REMOVE_AT_METHOD,
                        INT_SETTER_DESC,
                        null,
                        GET_SIZE_METHOD,
                        INT_GETTER_DESC,
                        GuardTarget.ENTITIES_REMOVE_AT,
                        InvalidationMode.ENTITIES_OWNER));
        addHook(
                entitiesHooks,
                new HookSpec(
                        ENTITIES_SET_PARENT_METHOD,
                        ENTITIES_SET_PARENT_DESC,
                        null,
                        GET_PARENT_ENTITY_METHOD,
                        ENTITY_GETTER_DESC,
                        GuardTarget.ENTITIES_SET_PARENT,
                        InvalidationMode.ENTITIES_SET_PARENT));
        map.put(RenderPassTraversalTarget.ENTITIES_OWNER, Map.copyOf(entitiesHooks));

        final Map<MethodKey, HookSpec> componentHooks = new LinkedHashMap<>();
        addHook(
                componentHooks,
                new HookSpec(
                        SET_ENABLED_METHOD,
                        BOOL_SETTER_DESC,
                        null,
                        GET_ENABLED_METHOD,
                        BOOL_GETTER_DESC,
                        GuardTarget.COMPONENT_ENABLED,
                        InvalidationMode.COMPONENT_OWNER));
        map.put(RenderPassTraversalTarget.COMPONENT_OWNER, Map.copyOf(componentHooks));

        final Map<MethodKey, HookSpec> rendererHooks = new LinkedHashMap<>();
        addHook(
                rendererHooks,
                new HookSpec(
                        SET_SORTING_LAYER_METHOD,
                        "(" + target.sortingLayerType() + ")V",
                        RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                        GET_SORTING_LAYER_METHOD,
                        OptimizationRenderHostNames.GET_SORTING_LAYER_DESCRIPTOR,
                        GuardTarget.RENDERER_SORTING_LAYER,
                        InvalidationMode.EPOCH_BUMP));
        addHook(
                rendererHooks,
                new HookSpec(
                        SET_ORDER_IN_LAYER_METHOD,
                        INT_SETTER_DESC,
                        RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                        GET_ORDER_IN_LAYER_METHOD,
                        INT_GETTER_DESC,
                        GuardTarget.RENDERER_ORDER_IN_LAYER,
                        InvalidationMode.EPOCH_BUMP));
        map.put(RenderPassTraversalTarget.RENDERER_OWNER, Map.copyOf(rendererHooks));

        final Map<MethodKey, HookSpec> drawableHooks = new LinkedHashMap<>();
        addHook(
                drawableHooks,
                new HookSpec(
                        SET_RELATIVE_DRAW_ORDER_METHOD,
                        INT_SETTER_DESC,
                        RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                        GET_RELATIVE_DRAW_ORDER_METHOD,
                        INT_GETTER_DESC,
                        GuardTarget.DRAWABLE_RELATIVE_DRAW_ORDER,
                        InvalidationMode.EPOCH_BUMP));
        map.put(RenderPassTraversalTarget.DRAWABLE_OWNER, Map.copyOf(drawableHooks));

        final Map<MethodKey, HookSpec> onionFormHooks = new LinkedHashMap<>();
        addHook(
                onionFormHooks,
                new HookSpec(
                        SET_RELATIVE_DRAW_ORDER_METHOD,
                        INT_SETTER_DESC,
                        RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                        GET_RELATIVE_DRAW_ORDER_METHOD,
                        INT_GETTER_DESC,
                        GuardTarget.ONION_SKIN_FORM_RELATIVE_DRAW_ORDER,
                        InvalidationMode.EPOCH_BUMP));
        map.put(RenderPassTraversalTarget.ONION_SKIN_FORM_OWNER, Map.copyOf(onionFormHooks));

        final Map<MethodKey, HookSpec> onionModelHooks = new LinkedHashMap<>();
        addHook(
                onionModelHooks,
                new HookSpec(
                        SET_RELATIVE_DRAW_ORDER_METHOD,
                        INT_SETTER_DESC,
                        RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                        GET_RELATIVE_DRAW_ORDER_METHOD,
                        INT_GETTER_DESC,
                        GuardTarget.ONION_SKIN_MODEL_RELATIVE_DRAW_ORDER,
                        InvalidationMode.EPOCH_BUMP));
        map.put(RenderPassTraversalTarget.ONION_SKIN_MODEL_OWNER, Map.copyOf(onionModelHooks));

        if (target.hasPartRelativeDrawOrder()) {
            final Map<MethodKey, HookSpec> partHooks = new LinkedHashMap<>();
            addHook(
                    partHooks,
                    new HookSpec(
                            SET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_SETTER_DESC,
                            RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                            GET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_GETTER_DESC,
                            GuardTarget.PART_RELATIVE_DRAW_ORDER,
                            InvalidationMode.EPOCH_BUMP));
            map.put(RenderPassTraversalTarget.PART_OWNER, Map.copyOf(partHooks));
        }

        if (target.hasAliasRelativeDrawOrder()) {
            final Map<MethodKey, HookSpec> aliasHooks = new LinkedHashMap<>();
            addHook(
                    aliasHooks,
                    new HookSpec(
                            SET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_SETTER_DESC,
                            RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                            GET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_GETTER_DESC,
                            GuardTarget.ALIAS_RELATIVE_DRAW_ORDER,
                            InvalidationMode.EPOCH_BUMP));
            map.put(RenderPassTraversalTarget.ALIAS_OWNER, Map.copyOf(aliasHooks));
        }

        return Map.copyOf(map);
    }

    private static void addHook(final Map<MethodKey, HookSpec> hooks, final HookSpec spec) {
        hooks.put(new MethodKey(spec.methodName(), spec.methodDescriptor()), spec);
    }

    private static Set<MethodKey> scanDeclaredMethods(final byte[] bytes) {
        final Set<MethodKey> declared = new HashSet<>();
        AdapterBytecode.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if ((access & Opcodes.ACC_ABSTRACT) == 0 && (access & Opcodes.ACC_NATIVE) == 0) {
                                    declared.add(new MethodKey(name, descriptor));
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return declared;
    }

    enum GuardTarget {
        NONE,
        ENTITY_ENABLED,
        ENTITY_IGNORE_GROUP,
        ENTITY_RENDERER,
        ENTITY_DISPOSE,
        ENTITIES_ADD,
        ENTITIES_REMOVE,
        ENTITIES_REMOVE_ALL,
        ENTITIES_REMOVE_AT,
        ENTITIES_SET_PARENT,
        COMPONENT_ENABLED,
        RENDERER_SORTING_LAYER,
        RENDERER_ORDER_IN_LAYER,
        DRAWABLE_RELATIVE_DRAW_ORDER,
        ONION_SKIN_FORM_RELATIVE_DRAW_ORDER,
        ONION_SKIN_MODEL_RELATIVE_DRAW_ORDER,
        PART_RELATIVE_DRAW_ORDER,
        ALIAS_RELATIVE_DRAW_ORDER
    }

    enum InvalidationMode {
        EPOCH_BUMP,
        ENTITY_THIS,
        ENTITY_RENDERER_CHANGED,
        ENTITY_DISPOSE,
        ENTITIES_OWNER,
        ENTITIES_SET_PARENT,
        COMPONENT_OWNER
    }

    private record MethodKey(String name, String descriptor) {}

    record HookSpec(
            String methodName,
            String methodDescriptor,
            String epochProperty,
            String getterName,
            String getterDescriptor,
            GuardTarget guardTarget,
            InvalidationMode invalidationMode) {}
}
