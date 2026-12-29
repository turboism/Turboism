package dev.turboism.adapter.cubism.optimization.renderpass;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.mapping.verification.BytecodeContractTable;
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
import org.objectweb.asm.Label;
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

    private static final String ATOMIC_LONG_OWNER = "java/util/concurrent/atomic/AtomicLong";
    private static final String INCREMENT_AND_GET_METHOD = "incrementAndGet";
    private static final String INCREMENT_AND_GET_DESCRIPTOR = "()J";
    private static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    private static final String INVOKE_EXACT_METHOD = "invokeExact";
    private static final String VOID_OBJECT_INVOKE_DESCRIPTOR = "(Ljava/lang/Object;)V";
    private static final String OBJECT_OBJECT_INVOKE_DESCRIPTOR = "(Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String PARENT_CHANGE_INVOKE_DESCRIPTOR =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String DISPOSE_INVOKE_DESCRIPTOR = "(Ljava/lang/Object;ZLjava/lang/Object;)V";
    private static final String OBJECTS_OWNER = "java/util/Objects";
    private static final String OBJECTS_EQUALS_METHOD = "equals";
    private static final String OBJECTS_EQUALS_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String LIST_OWNER = "java/util/List";
    private static final String LIST_SIZE_METHOD = "size";
    private static final String LIST_SIZE_DESCRIPTOR = "()I";
    private static final String LIST_GET_METHOD = "get";
    private static final String LIST_GET_DESCRIPTOR = "(I)Ljava/lang/Object;";

    private static final String ENTITY_PARAM_DESC = "Lcom/live2d/graphics3d/entity/GEntity;";
    private static final String ENTITY_GETTER_DESC = "()" + ENTITY_PARAM_DESC;
    private static final String RENDERER_PARAM_DESC = "Lcom/live2d/graphics3d/component/AGRenderer;";
    private static final String RENDERER_GETTER_DESC = "()" + RENDERER_PARAM_DESC;
    private static final String LIST_GETTER_DESC = "()Ljava/util/List;";
    private static final String BOOL_SETTER_DESC = "(Z)V";
    private static final String BOOL_GETTER_DESC = "()Z";
    private static final String INT_SETTER_DESC = "(I)V";
    private static final String INT_GETTER_DESC = "()I";
    private static final String VOID_DESC = "()V";

    private static final String SET_ENABLED_METHOD = "setEnabled";
    private static final String GET_ENABLED_METHOD = "getEnabled";
    private static final String SET_IGNORE_GROUP_METHOD = "setIgnoreGroupRenderer";
    private static final String GET_IGNORE_GROUP_METHOD = "getIgnoreGroupRenderer";
    private static final String SET_RENDERER_METHOD = "setRenderer";
    private static final String GET_RENDERER_METHOD = "getRenderer";
    private static final String GET_PARENT_ENTITY_METHOD = "getParentEntity";
    private static final String GET_OWNER_ENTITY_METHOD = "getOwnerEntity";
    private static final String GET_ENTITY_METHOD = "getEntity";
    private static final String GET_SIZE_METHOD = "getSize";
    private static final String GET_LIST_METHOD = "getList";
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
    private static final String GET_SORTING_LAYER_METHOD = "getSortingLayer";
    private static final String SET_ORDER_IN_LAYER_METHOD = "setOrderInLayer";
    private static final String GET_ORDER_IN_LAYER_METHOD = "getOrderInLayer";
    private static final String SET_RELATIVE_DRAW_ORDER_METHOD = "setRelativeDrawOrder";
    private static final String GET_RELATIVE_DRAW_ORDER_METHOD = "getRelativeDrawOrder";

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
                            return new InvalidationMethodVisitor(downstream, classVersion, spec, baseLocal);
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

    private enum GuardTarget {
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

    private enum InvalidationMode {
        EPOCH_BUMP,
        ENTITY_THIS,
        ENTITY_RENDERER_CHANGED,
        ENTITY_DISPOSE,
        ENTITIES_OWNER,
        ENTITIES_SET_PARENT,
        COMPONENT_OWNER
    }

    private record MethodKey(String name, String descriptor) {}

    private record HookSpec(
            String methodName,
            String methodDescriptor,
            String epochProperty,
            String getterName,
            String getterDescriptor,
            GuardTarget guardTarget,
            InvalidationMode invalidationMode) {}

    private static final class InvalidationMethodVisitor extends MethodVisitor {

        private final int classVersion;
        private final HookSpec spec;
        private final int baseLocal;
        private Label rendererTryStart;

        InvalidationMethodVisitor(
                final MethodVisitor downstream, final int classVersion, final HookSpec spec, final int baseLocal) {
            super(Opcodes.ASM9, downstream);
            this.classVersion = classVersion;
            this.spec = spec;
            this.baseLocal = baseLocal;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            switch (spec.guardTarget()) {
                case NONE -> {
                    return;
                }
                case ENTITY_RENDERER -> {
                    emitEntityRendererPrologue();
                    return;
                }
                case ENTITY_DISPOSE -> {
                    // baseLocal = wasEnabled (int), baseLocal + 1 = oldParent (GEntity)
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ENTITY_OWNER,
                            GET_ENABLED_METHOD,
                            BOOL_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ISTORE, baseLocal);
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ENTITY_OWNER,
                            GET_PARENT_ENTITY_METHOD,
                            ENTITY_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ASTORE, baseLocal + 1);
                    return;
                }
                case ENTITIES_REMOVE, ENTITIES_REMOVE_AT -> {
                    // baseLocal = beforeSize (int)
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ENTITIES_OWNER,
                            GET_SIZE_METHOD,
                            INT_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ISTORE, baseLocal);
                    return;
                }
                case ENTITIES_REMOVE_ALL -> {
                    // baseLocal = changed (1 if size > 0, else 0)
                    final Label empty = new Label();
                    final Label store = new Label();
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ENTITIES_OWNER,
                            GET_SIZE_METHOD,
                            INT_GETTER_DESC,
                            false);
                    super.visitJumpInsn(Opcodes.IFLE, empty);
                    super.visitInsn(Opcodes.ICONST_1);
                    super.visitJumpInsn(Opcodes.GOTO, store);
                    super.visitLabel(empty);
                    super.visitInsn(Opcodes.ICONST_0);
                    super.visitLabel(store);
                    super.visitVarInsn(Opcodes.ISTORE, baseLocal);
                    return;
                }
                case ENTITIES_ADD -> {
                    emitEntitiesAddPrologue();
                    return;
                }
                case ENTITIES_SET_PARENT -> {
                    // baseLocal = changed (int), baseLocal + 1 = oldParent (GEntity)
                    final Label unchanged = new Label();
                    final Label store = new Label();
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ENTITIES_OWNER,
                            GET_PARENT_ENTITY_METHOD,
                            ENTITY_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ASTORE, baseLocal + 1);
                    super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
                    super.visitVarInsn(Opcodes.ALOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ACMPEQ, unchanged);
                    super.visitInsn(Opcodes.ICONST_1);
                    super.visitJumpInsn(Opcodes.GOTO, store);
                    super.visitLabel(unchanged);
                    super.visitInsn(Opcodes.ICONST_0);
                    super.visitLabel(store);
                    super.visitVarInsn(Opcodes.ISTORE, baseLocal);
                    return;
                }
                default -> {}
            }

            final Label unchanged = new Label();
            final Label store = new Label();
            super.visitVarInsn(Opcodes.ALOAD, 0);
            switch (spec.guardTarget()) {
                case ENTITY_ENABLED -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ENTITY_OWNER,
                            GET_ENABLED_METHOD,
                            BOOL_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                case ENTITY_IGNORE_GROUP -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ENTITY_OWNER,
                            GET_IGNORE_GROUP_METHOD,
                            BOOL_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                case COMPONENT_ENABLED -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.COMPONENT_OWNER,
                            GET_ENABLED_METHOD,
                            BOOL_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                case RENDERER_SORTING_LAYER -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.RENDERER_OWNER,
                            GET_SORTING_LAYER_METHOD,
                            OptimizationRenderHostNames.GET_SORTING_LAYER_DESCRIPTOR,
                            false);
                    super.visitVarInsn(Opcodes.ALOAD, 1);
                    super.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            OBJECTS_OWNER,
                            OBJECTS_EQUALS_METHOD,
                            OBJECTS_EQUALS_DESCRIPTOR,
                            false);
                    super.visitJumpInsn(Opcodes.IFNE, unchanged);
                }
                case RENDERER_ORDER_IN_LAYER -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.RENDERER_OWNER,
                            GET_ORDER_IN_LAYER_METHOD,
                            INT_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                case DRAWABLE_RELATIVE_DRAW_ORDER -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.DRAWABLE_OWNER,
                            GET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                case PART_RELATIVE_DRAW_ORDER -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.PART_OWNER,
                            GET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                case ALIAS_RELATIVE_DRAW_ORDER -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ALIAS_OWNER,
                            GET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                case ONION_SKIN_FORM_RELATIVE_DRAW_ORDER -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ONION_SKIN_FORM_OWNER,
                            GET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                case ONION_SKIN_MODEL_RELATIVE_DRAW_ORDER -> {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ONION_SKIN_MODEL_OWNER,
                            GET_RELATIVE_DRAW_ORDER_METHOD,
                            INT_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, 1);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                }
                default -> {}
            }
            super.visitInsn(Opcodes.ICONST_1);
            super.visitJumpInsn(Opcodes.GOTO, store);
            super.visitLabel(unchanged);
            super.visitInsn(Opcodes.ICONST_0);
            super.visitLabel(store);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal);
        }

        private void emitEntityRendererPrologue() {
            // baseLocal = changed (int), baseLocal + 1 = guardActive (int), baseLocal + 2 = guardPrev (Object)
            final Label unchanged = new Label();
            final Label guardFallback = new Label();
            final Label noGuard = new Label();
            rendererTryStart = new Label();

            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    RenderPassTraversalTarget.ENTITY_OWNER,
                    GET_RENDERER_METHOD,
                    RENDERER_GETTER_DESC,
                    false);
            super.visitVarInsn(Opcodes.ALOAD, 1);
            super.visitJumpInsn(Opcodes.IF_ACMPEQ, unchanged);

            // Renderer changed: changed = 1, guardActive = 0, guardPrev = null
            super.visitInsn(Opcodes.ICONST_1);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal);
            super.visitInsn(Opcodes.ICONST_0);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
            super.visitInsn(Opcodes.ACONST_NULL);
            super.visitVarInsn(Opcodes.ASTORE, baseLocal + 2);
            super.visitJumpInsn(Opcodes.GOTO, rendererTryStart);

            super.visitLabel(unchanged);
            super.visitInsn(Opcodes.ICONST_0);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal);
            super.visitVarInsn(Opcodes.ALOAD, 1);
            super.visitJumpInsn(Opcodes.IFNULL, noGuard);

            // oldRenderer == newRenderer && newRenderer != null: suppress nested internal_setRendererChanged()
            SlotBridgeEmitter.emitTypedConsult(
                    mv,
                    classVersion,
                    RenderPassTraversalBridge.RENDERER_GUARD_BEGIN_PROPERTY,
                    METHOD_HANDLE_OWNER,
                    guardFallback);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    METHOD_HANDLE_OWNER,
                    INVOKE_EXACT_METHOD,
                    OBJECT_OBJECT_INVOKE_DESCRIPTOR,
                    false);
            super.visitVarInsn(Opcodes.ASTORE, baseLocal + 2);
            super.visitInsn(Opcodes.ICONST_1);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
            super.visitJumpInsn(Opcodes.GOTO, rendererTryStart);

            super.visitLabel(guardFallback);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(noGuard);
            super.visitInsn(Opcodes.ICONST_0);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
            super.visitInsn(Opcodes.ACONST_NULL);
            super.visitVarInsn(Opcodes.ASTORE, baseLocal + 2);

            super.visitLabel(rendererTryStart);
        }

        private void emitEntitiesAddPrologue() {
            // baseLocal = changed (int), baseLocal + 1 = list, baseLocal + 2 = size, baseLocal + 3 = targetIdx
            // No-op when child != null && child.getParentEntity() == this.getOwnerEntity()
            // && size > 0 && targetIdx >= 0 && list.get(targetIdx) == child.
            final Label changed = new Label();
            final Label useEnd = new Label();
            final Label checkSlot = new Label();
            final Label done = new Label();

            super.visitVarInsn(Opcodes.ALOAD, 1);
            super.visitJumpInsn(Opcodes.IFNULL, changed);
            super.visitVarInsn(Opcodes.ALOAD, 1);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    RenderPassTraversalTarget.ENTITY_OWNER,
                    GET_PARENT_ENTITY_METHOD,
                    ENTITY_GETTER_DESC,
                    false);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    RenderPassTraversalTarget.ENTITIES_OWNER,
                    GET_OWNER_ENTITY_METHOD,
                    ENTITY_GETTER_DESC,
                    false);
            super.visitJumpInsn(Opcodes.IF_ACMPNE, changed);

            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    RenderPassTraversalTarget.ENTITIES_OWNER,
                    GET_LIST_METHOD,
                    LIST_GETTER_DESC,
                    false);
            super.visitVarInsn(Opcodes.ASTORE, baseLocal + 1);
            super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
            super.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_SIZE_METHOD, LIST_SIZE_DESCRIPTOR, true);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal + 2);
            super.visitVarInsn(Opcodes.ILOAD, baseLocal + 2);
            super.visitJumpInsn(Opcodes.IFLE, changed);

            super.visitVarInsn(Opcodes.ILOAD, 2);
            super.visitInsn(Opcodes.ICONST_M1);
            super.visitJumpInsn(Opcodes.IF_ICMPEQ, useEnd);
            super.visitVarInsn(Opcodes.ILOAD, 2);
            super.visitVarInsn(Opcodes.ILOAD, baseLocal + 2);
            super.visitJumpInsn(Opcodes.IF_ICMPGE, useEnd);
            super.visitVarInsn(Opcodes.ILOAD, 2);
            super.visitJumpInsn(Opcodes.IFLT, changed);
            super.visitVarInsn(Opcodes.ILOAD, 2);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal + 3);
            super.visitJumpInsn(Opcodes.GOTO, checkSlot);

            super.visitLabel(useEnd);
            super.visitVarInsn(Opcodes.ILOAD, baseLocal + 2);
            super.visitInsn(Opcodes.ICONST_1);
            super.visitInsn(Opcodes.ISUB);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal + 3);

            super.visitLabel(checkSlot);
            super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
            super.visitVarInsn(Opcodes.ILOAD, baseLocal + 3);
            super.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_GET_METHOD, LIST_GET_DESCRIPTOR, true);
            super.visitVarInsn(Opcodes.ALOAD, 1);
            super.visitJumpInsn(Opcodes.IF_ACMPNE, changed);

            super.visitInsn(Opcodes.ICONST_0);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal);
            super.visitJumpInsn(Opcodes.GOTO, done);

            super.visitLabel(changed);
            super.visitInsn(Opcodes.ICONST_1);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal);

            super.visitLabel(done);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                if (spec.guardTarget() == GuardTarget.ENTITY_RENDERER) {
                    final Label afterGuardEnd = new Label();
                    super.visitVarInsn(Opcodes.ILOAD, baseLocal + 1);
                    super.visitJumpInsn(Opcodes.IFEQ, afterGuardEnd);
                    super.visitInsn(Opcodes.ICONST_0);
                    super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
                    emitEndRendererGuard();
                    super.visitLabel(afterGuardEnd);
                }

                switch (spec.guardTarget()) {
                    case NONE -> emitInvalidation();
                    case ENTITY_DISPOSE -> emitInvalidateDispose();
                    case ENTITIES_REMOVE, ENTITIES_REMOVE_AT -> {
                        final Label skip = new Label();
                        super.visitVarInsn(Opcodes.ALOAD, 0);
                        super.visitMethodInsn(
                                Opcodes.INVOKEVIRTUAL,
                                RenderPassTraversalTarget.ENTITIES_OWNER,
                                GET_SIZE_METHOD,
                                INT_GETTER_DESC,
                                false);
                        super.visitVarInsn(Opcodes.ILOAD, baseLocal);
                        super.visitJumpInsn(Opcodes.IF_ICMPEQ, skip);
                        emitInvalidation();
                        super.visitLabel(skip);
                    }
                    default -> {
                        final Label skip = new Label();
                        super.visitVarInsn(Opcodes.ILOAD, baseLocal);
                        super.visitJumpInsn(Opcodes.IFEQ, skip);
                        emitInvalidation();
                        super.visitLabel(skip);
                    }
                }
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            // Recomputed by ClassWriter.COMPUTE_FRAMES.
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (spec.guardTarget() == GuardTarget.ENTITY_RENDERER && rendererTryStart != null) {
                final Label tryEnd = new Label();
                final Label tryCatch = new Label();
                final Label rethrow = new Label();
                super.visitLabel(tryEnd);
                super.visitLabel(tryCatch);
                super.visitVarInsn(Opcodes.ASTORE, baseLocal + 3);
                super.visitVarInsn(Opcodes.ILOAD, baseLocal + 1);
                super.visitJumpInsn(Opcodes.IFEQ, rethrow);
                super.visitInsn(Opcodes.ICONST_0);
                super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
                emitEndRendererGuard();
                super.visitLabel(rethrow);
                super.visitVarInsn(Opcodes.ALOAD, baseLocal + 3);
                super.visitInsn(Opcodes.ATHROW);
                super.visitTryCatchBlock(rendererTryStart, tryEnd, tryCatch, null);
            }
            super.visitMaxs(0, 0);
        }

        private void emitEndRendererGuard() {
            final Label skip = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitTypedConsult(
                    mv, classVersion, RenderPassTraversalBridge.RENDERER_GUARD_END_PROPERTY, METHOD_HANDLE_OWNER, skip);
            super.visitVarInsn(Opcodes.ALOAD, baseLocal + 2);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    METHOD_HANDLE_OWNER,
                    INVOKE_EXACT_METHOD,
                    VOID_OBJECT_INVOKE_DESCRIPTOR,
                    false);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(skip);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }

        private void emitInvalidateDispose() {
            final Label skip = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitTypedConsult(
                    mv, classVersion, RenderPassTraversalBridge.INVALIDATE_DISPOSE_PROPERTY, METHOD_HANDLE_OWNER, skip);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitVarInsn(Opcodes.ILOAD, baseLocal);
            super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, DISPOSE_INVOKE_DESCRIPTOR, false);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(skip);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }

        private void emitInvalidation() {
            switch (spec.invalidationMode()) {
                case EPOCH_BUMP -> emitEpochBump();
                case ENTITY_THIS -> emitSingleObjectHandle(RenderPassTraversalBridge.INVALIDATE_ENTITY_PROPERTY, 0);
                case ENTITY_RENDERER_CHANGED ->
                    emitSingleObjectHandle(RenderPassTraversalBridge.INVALIDATE_RENDERER_CHANGED_PROPERTY, 0);
                case ENTITIES_OWNER ->
                    emitOwnerEntityInvalidation(RenderPassTraversalTarget.ENTITIES_OWNER, GET_OWNER_ENTITY_METHOD);
                case COMPONENT_OWNER ->
                    emitOwnerEntityInvalidation(RenderPassTraversalTarget.COMPONENT_OWNER, GET_ENTITY_METHOD);
                case ENTITIES_SET_PARENT -> emitParentChangeInvalidation();
                case ENTITY_DISPOSE -> emitInvalidateDispose();
            }
        }

        private void emitSingleObjectHandle(final String property, final int localIndex) {
            final Label skip = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, property, METHOD_HANDLE_OWNER, skip);
            super.visitVarInsn(Opcodes.ALOAD, localIndex);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    METHOD_HANDLE_OWNER,
                    INVOKE_EXACT_METHOD,
                    VOID_OBJECT_INVOKE_DESCRIPTOR,
                    false);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(skip);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }

        private void emitOwnerEntityInvalidation(final String owner, final String getterMethod) {
            final Label skip = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitTypedConsult(
                    mv, classVersion, RenderPassTraversalBridge.INVALIDATE_ENTITY_PROPERTY, METHOD_HANDLE_OWNER, skip);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, getterMethod, ENTITY_GETTER_DESC, false);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    METHOD_HANDLE_OWNER,
                    INVOKE_EXACT_METHOD,
                    VOID_OBJECT_INVOKE_DESCRIPTOR,
                    false);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(skip);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }

        private void emitParentChangeInvalidation() {
            final Label skip = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitTypedConsult(
                    mv,
                    classVersion,
                    RenderPassTraversalBridge.INVALIDATE_PARENT_CHANGE_PROPERTY,
                    METHOD_HANDLE_OWNER,
                    skip);
            super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
            super.visitVarInsn(Opcodes.ALOAD, 1);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    RenderPassTraversalTarget.ENTITIES_OWNER,
                    GET_OWNER_ENTITY_METHOD,
                    ENTITY_GETTER_DESC,
                    false);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    METHOD_HANDLE_OWNER,
                    INVOKE_EXACT_METHOD,
                    PARENT_CHANGE_INVOKE_DESCRIPTOR,
                    false);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(skip);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }

        private void emitEpochBump() {
            final Label skip = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, spec.epochProperty(), ATOMIC_LONG_OWNER, skip);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    ATOMIC_LONG_OWNER,
                    INCREMENT_AND_GET_METHOD,
                    INCREMENT_AND_GET_DESCRIPTOR,
                    false);
            super.visitInsn(Opcodes.POP2);
            super.visitJumpInsn(Opcodes.GOTO, done);
            super.visitLabel(skip);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(done);
        }
    }
}
