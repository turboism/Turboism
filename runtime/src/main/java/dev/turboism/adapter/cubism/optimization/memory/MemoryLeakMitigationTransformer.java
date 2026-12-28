package dev.turboism.adapter.cubism.optimization.memory;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.VerbatimInstructionReplay;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Rewrites the 34 reviewed Cubism host classes to wire {@link MemoryLeakMitigationBridge} lifecycle,
 * OpenGL cleanup/reuse, undo eviction, image cache pruning, zero-alloc parts traversal, event-driven
 * palette epoch invalidation, ThreadLocal parameter-refresh context, and inspector/listener guards.
 */
public final class MemoryLeakMitigationTransformer implements ClassFileTransformer {

    private static final String CONTRACT_ID = "memory-leak-mitigation";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Total instrumentation sites required across all 34 rewritten classes. */
    public static final int EXPECTED_SITES = 71;

    private static final int PARTS_REUSE_ARRAY_SIZE = 3;
    private static final int DEFORMER_REUSE_ARRAY_SIZE = 2;
    private static final int SLOT_THIS = 0;
    private static final int SLOT_ARG1 = 1;
    private static final int SLOT_ARG2 = 2;

    private static final String OBJECT_OWNER = "java/lang/Object";
    private static final String BOOLEAN_OWNER = "java/lang/Boolean";
    private static final String BOOLEAN_VALUE_OF_METHOD = "valueOf";
    private static final String BOOLEAN_VALUE_OF_DESCRIPTOR = "(Z)Ljava/lang/Boolean;";
    private static final String INTEGER_OWNER = "java/lang/Integer";
    private static final String INTEGER_VALUE_OF_METHOD = "valueOf";
    private static final String INTEGER_VALUE_OF_DESCRIPTOR = "(I)Ljava/lang/Integer;";
    private static final String RUNNABLE_OWNER = "java/lang/Runnable";
    private static final String RUNNABLE_RUN_METHOD = "run";
    private static final String RUNNABLE_RUN_DESCRIPTOR = "()V";
    private static final String CONSUMER_OWNER = "java/util/function/Consumer";
    private static final String CONSUMER_ACCEPT_METHOD = "accept";
    private static final String CONSUMER_ACCEPT_DESCRIPTOR = "(Ljava/lang/Object;)V";
    private static final String BICONSUMER_OWNER = "java/util/function/BiConsumer";
    private static final String BICONSUMER_ACCEPT_METHOD = "accept";
    private static final String BICONSUMER_ACCEPT_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String BIPREDICATE_OWNER = "java/util/function/BiPredicate";
    private static final String BIPREDICATE_TEST_METHOD = "test";
    private static final String BIPREDICATE_TEST_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)Z";

    private static final String INT_BUFFER_GETTER_METHOD = OptimizationPersistenceHostNames.INT_BUFFER_GETTER_METHOD;
    private static final String INT_BUFFER_GETTER_DESCRIPTOR = "()Ljava/nio/IntBuffer;";
    private static final String ARRAY_LIST_OWNER = "java/util/ArrayList";
    private static final String ARRAY_LIST_ADD_METHOD = "add";
    private static final String ARRAY_LIST_ADD_DESCRIPTOR = "(Ljava/lang/Object;)Z";
    private static final String ARRAY_LIST_COLLECTION_CTOR_DESCRIPTOR = "(Ljava/util/Collection;)V";
    private static final String CTOR_METHOD = "<init>";
    private static final String C_IMAGE_COMPANION_OWNER = OptimizationPersistenceHostNames.C_IMAGE_COMPANION_OWNER;
    private static final String SENTINEL_IMAGE_METHOD = OptimizationPersistenceHostNames.SENTINEL_IMAGE_METHOD;
    private static final String SENTINEL_IMAGE_DESCRIPTOR = "()Ljava/awt/image/BufferedImage;";
    private static final String LIST_OWNER = "java/util/List";
    private static final String LIST_IS_EMPTY_METHOD = "isEmpty";
    private static final String LIST_SIZE_METHOD = "size";
    private static final String INT_GETTER_DESCRIPTOR = "()I";
    private static final String LIST_GET_METHOD = "get";
    private static final String LIST_GET_DESCRIPTOR = "(I)Ljava/lang/Object;";
    private static final String RANDOM_ACCESS_OWNER = "java/util/RandomAccess";
    private static final String ITERABLE_OWNER = "java/lang/Iterable";
    private static final String KOTLIN_COLLECTIONS_OWNER = "kotlin/collections/CollectionsKt";
    private static final String KOTLIN_FIRST_METHOD = "first";
    private static final String KOTLIN_FIRST_DESCRIPTOR = "(Ljava/util/List;)Ljava/lang/Object;";
    private static final String KOTLIN_DROP_METHOD = "drop";
    private static final String KOTLIN_DROP_DESCRIPTOR = "(Ljava/lang/Iterable;I)Ljava/util/List;";

    private final ClassLoader loader;
    private final Path artifact;
    private final Set<String> allowedOwners;
    private final String partsCloseMethod;
    private final String deformerPanelOwner;
    private final String deformerCloseMethod;
    private final String partsTraversalOwner;
    private final String partsTraversalDescriptor;
    private final String parameterRefreshOwner;
    private final String artMeshAlphaCompMethod;
    private final Set<String> transformedOwners = ConcurrentHashMap.newKeySet();

    private volatile String failure;
    private volatile int sites;

    /**
     * Creates a fail-closed transformer bound to an attested host loader, JAR path, and target contract.
     *
     * @param loader admitted host class loader
     * @param artifact official Cubism JAR path
     * @param target reviewed version target contract
     */
    public MemoryLeakMitigationTransformer(
            final ClassLoader loader, final Path artifact, final MemoryLeakMitigationTarget target) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        Objects.requireNonNull(target, "target");
        this.allowedOwners = Set.copyOf(target.rewrittenOwners());
        this.partsCloseMethod = Objects.requireNonNull(target.partsCloseMethod(), "partsCloseMethod");
        this.deformerPanelOwner = Objects.requireNonNull(target.deformerPanelOwner(), "deformerPanelOwner");
        this.deformerCloseMethod = Objects.requireNonNull(target.deformerCloseMethod(), "deformerCloseMethod");
        this.partsTraversalOwner = Objects.requireNonNull(target.partsTraversalOwner(), "partsTraversalOwner");
        this.partsTraversalDescriptor =
                Objects.requireNonNull(target.partsTraversalDescriptor(), "partsTraversalDescriptor");
        this.parameterRefreshOwner = Objects.requireNonNull(target.parameterRefreshOwner(), "parameterRefreshOwner");
        this.artMeshAlphaCompMethod = target.artMeshAlphaCompMethod();
    }

    /** Returns the latest fail-closed rejection reason, or {@code null}. */
    public String failure() {
        return failure;
    }

    /** Returns the number of distinct reviewed host classes rewritten so far. */
    public int matches() {
        return transformedOwners.size();
    }

    /** Returns the total number of instrumented sites across rewritten classes. */
    public int sites() {
        return sites;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String name,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        if (actualLoader != loader || name == null || bytes == null || !allowedOwners.contains(name)) {
            return null;
        }
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = "memory leak mitigation source mismatch: " + name;
                return null;
            }
            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
            final boolean requireOptionalSite =
                    MemoryLeakMitigationTarget.ART_MESH_SOURCE_OWNER.equals(name) && artMeshAlphaCompMethod != null;
            final ClassRewriteTracker tracker = new ClassRewriteTracker(
                    name,
                    expectedSitesForOwner(name, deformerPanelOwner, partsTraversalOwner, parameterRefreshOwner),
                    requireOptionalSite);
            reader.accept(
                    new OwnerDispatchClassVisitor(
                            writer,
                            tracker,
                            partsCloseMethod,
                            deformerPanelOwner,
                            deformerCloseMethod,
                            partsTraversalOwner,
                            partsTraversalDescriptor,
                            parameterRefreshOwner,
                            artMeshAlphaCompMethod),
                    ClassReader.EXPAND_FRAMES);
            if (!tracker.complete()) {
                failure = "memory leak mitigation anchor drift on " + name + ": " + tracker.describe();
                return null;
            }
            final byte[] result = writer.toByteArray();
            if (transformedOwners.add(name)) {
                sites += tracker.sitesAdded();
            }
            return result;
        } catch (final Exception | LinkageError rejected) {
            final StackTraceElement[] trace = rejected.getStackTrace();
            failure = rejected + " at " + (trace.length == 0 ? "<no frames>" : trace[0].toString());
            return null;
        }
    }

    private static int expectedSitesForOwner(
            final String owner,
            final String deformerPanelOwner,
            final String partsTraversalOwner,
            final String parameterRefreshOwner) {
        if (deformerPanelOwner.equals(owner)) {
            return 3;
        }
        if (partsTraversalOwner.equals(owner) || parameterRefreshOwner.equals(owner)) {
            return 1;
        }
        if (MemoryLeakMitigationTarget.PARTS_PANEL_OWNER.equals(owner)) {
            return 3;
        }
        if (MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER.equals(owner)) {
            return 4;
        }
        if (MemoryLeakMitigationTarget.CONTROLLABLE_SOURCE_OWNER.equals(owner)) {
            return 7;
        }
        if (MemoryLeakMitigationTarget.PART_SOURCE_OWNER.equals(owner)) {
            return 8;
        }
        if (MemoryLeakMitigationTarget.DRAWABLE_SOURCE_OWNER.equals(owner)) {
            return 5;
        }
        if (MemoryLeakMitigationTarget.ART_MESH_SOURCE_OWNER.equals(owner)) {
            return 2;
        }
        if (MemoryLeakMitigationTarget.DEFORMER_SOURCE_OWNER.equals(owner)) {
            return 3;
        }
        if (MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER.equals(owner)) {
            return 5;
        }
        if (MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER.equals(owner)
                || MemoryLeakMitigationTarget.PART_FORM_OWNER.equals(owner)) {
            return 2;
        }
        if (MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER.equals(owner)
                || MemoryLeakMitigationTarget.GL_BUFFER_INT_OWNER.equals(owner)
                || MemoryLeakMitigationTarget.G_TEXTURE_OWNER.equals(owner)
                || MemoryLeakMitigationTarget.G_TEXTURE_2D_OWNER.equals(owner)) {
            return 2;
        }
        return 1;
    }

    private static final class ClassRewriteTracker {
        private final String owner;
        private final int expectedSites;
        private final boolean requireOptionalSite;
        private int instrumentedSites;
        private boolean optionalSiteRecorded;

        private ClassRewriteTracker(final String owner, final int expectedSites, final boolean requireOptionalSite) {
            this.owner = owner;
            this.expectedSites = expectedSites;
            this.requireOptionalSite = requireOptionalSite;
        }

        private void recordSite() {
            instrumentedSites++;
        }

        private void recordOptionalSite() {
            optionalSiteRecorded = true;
        }

        private int sitesAdded() {
            return instrumentedSites;
        }

        private boolean complete() {
            return instrumentedSites == expectedSites && (!requireOptionalSite || optionalSiteRecorded);
        }

        private String describe() {
            return "expected=" + expectedSites + ", actual=" + instrumentedSites
                    + (requireOptionalSite ? ", optionalRecorded=" + optionalSiteRecorded : "");
        }
    }

    private static final class OwnerDispatchClassVisitor extends ClassVisitor {
        private final ClassRewriteTracker tracker;
        private final String partsCloseMethod;
        private final String deformerPanelOwner;
        private final String deformerCloseMethod;
        private final String partsTraversalOwner;
        private final String partsTraversalDescriptor;
        private final String parameterRefreshOwner;
        private final String artMeshAlphaCompMethod;
        private int classVersion;

        private OwnerDispatchClassVisitor(
                final ClassWriter writer,
                final ClassRewriteTracker tracker,
                final String partsCloseMethod,
                final String deformerPanelOwner,
                final String deformerCloseMethod,
                final String partsTraversalOwner,
                final String partsTraversalDescriptor,
                final String parameterRefreshOwner,
                final String artMeshAlphaCompMethod) {
            super(Opcodes.ASM9, writer);
            this.tracker = tracker;
            this.partsCloseMethod = partsCloseMethod;
            this.deformerPanelOwner = deformerPanelOwner;
            this.deformerCloseMethod = deformerCloseMethod;
            this.partsTraversalOwner = partsTraversalOwner;
            this.partsTraversalDescriptor = partsTraversalDescriptor;
            this.parameterRefreshOwner = parameterRefreshOwner;
            this.artMeshAlphaCompMethod = artMeshAlphaCompMethod;
        }

        @Override
        public void visit(
                final int version,
                final int access,
                final String name,
                final String signature,
                final String superName,
                final String[] interfaces) {
            this.classVersion = version;
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public MethodVisitor visitMethod(
                final int access,
                final String name,
                final String descriptor,
                final String signature,
                final String[] exceptions) {
            final MethodVisitor delegate = super.visitMethod(access, name, descriptor, signature, exceptions);
            if (delegate == null) {
                return null;
            }
            return selectMethodVisitor(
                    tracker,
                    delegate,
                    classVersion,
                    name,
                    descriptor,
                    partsCloseMethod,
                    deformerPanelOwner,
                    deformerCloseMethod,
                    partsTraversalOwner,
                    partsTraversalDescriptor,
                    parameterRefreshOwner,
                    artMeshAlphaCompMethod);
        }
    }

    private static MethodVisitor selectMethodVisitor(
            final ClassRewriteTracker tracker,
            final MethodVisitor delegate,
            final int classVersion,
            final String name,
            final String descriptor,
            final String partsCloseMethod,
            final String deformerPanelOwner,
            final String deformerCloseMethod,
            final String partsTraversalOwner,
            final String partsTraversalDescriptor,
            final String parameterRefreshOwner,
            final String artMeshAlphaCompMethod) {
        final String owner = tracker.owner;
        if (deformerPanelOwner.equals(owner)) {
            if (MemoryLeakMitigationTarget.PARTS_SET_TREE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.PARTS_SET_TREE_DESCRIPTOR.equals(descriptor)) {
                return entryBiConsumer(
                        delegate,
                        classVersion,
                        tracker,
                        MemoryLeakMitigationBridge.ON_BEFORE_SET_DEFORMER_TREE_SLOT,
                        SLOT_ARG1);
            }
            if (MemoryLeakMitigationTarget.DEFORMER_UPDATE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.DEFORMER_UPDATE_DESCRIPTOR.equals(descriptor)) {
                return new DeformerUpdateMethodVisitor(delegate, classVersion, tracker);
            }
            if (deformerCloseMethod.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return new PanelCloseMethodVisitor(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.ON_DEFORMER_CLOSE_SLOT);
            }
            return delegate;
        }
        if (partsTraversalOwner.equals(owner)) {
            if (MemoryLeakMitigationTarget.PARTS_TRAVERSAL_METHOD.equals(name)
                    && partsTraversalDescriptor.equals(descriptor)) {
                return new PartsDropTraversalMethodVisitor(delegate, tracker);
            }
            return delegate;
        }
        if (parameterRefreshOwner.equals(owner)) {
            if (MemoryLeakMitigationTarget.PARAM_REFRESH_INVOKE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.PARAM_REFRESH_INVOKE_DESCRIPTOR.equals(descriptor)) {
                return new ParameterRefreshInvokeVisitor(delegate, classVersion, tracker);
            }
            return delegate;
        }
        if (owner.equals(MemoryLeakMitigationTarget.PARTS_PANEL_OWNER)) {
            if (MemoryLeakMitigationTarget.PARTS_SET_TREE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.PARTS_SET_TREE_DESCRIPTOR.equals(descriptor)) {
                return entryBiConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.ON_BEFORE_SET_TREE_SLOT, SLOT_ARG1);
            }
            if (MemoryLeakMitigationTarget.PARTS_UPDATE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.PARTS_BOOLEAN_PAIR_DESCRIPTOR.equals(descriptor)) {
                return new PartsUpdateMethodVisitor(delegate, classVersion, tracker);
            }
            if (partsCloseMethod.equals(name) && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return new PanelCloseMethodVisitor(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.ON_PARTS_CLOSE_SLOT);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER)
                || owner.equals(MemoryLeakMitigationTarget.GL_BUFFER_INT_OWNER)) {
            if (MemoryLeakMitigationTarget.GL_BUFFER_UPLOAD_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.GL_BUFFER_UPLOAD_DESCRIPTOR.equals(descriptor)) {
                final String bufferOwner = owner.equals(MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER)
                        ? MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER
                        : MemoryLeakMitigationTarget.GL_BUFFER_INT_OWNER;
                return new VboPrepareMethodVisitor(delegate, classVersion, tracker, bufferOwner);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.G_ENTITY_OWNER)) {
            if (MemoryLeakMitigationTarget.ENTITY_DISPOSE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                // Wait until dispose() detaches from parent and sets enabled=false before queueing VBO release.
                return returnConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.DISPOSE_ENTITY_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.EDITABLE_MESH_SEL_OWNER)) {
            if (MemoryLeakMitigationTarget.SELECTION_RESET_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate,
                        classVersion,
                        tracker,
                        MemoryLeakMitigationBridge.RESET_SELECTION_ENTITY_SLOT,
                        SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.MESH_EDITOR_VC_OWNER)) {
            if (MemoryLeakMitigationTarget.MESH_EDITOR_DEACTIVATE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate,
                        classVersion,
                        tracker,
                        MemoryLeakMitigationBridge.MESH_EDITOR_DEACTIVATE_SLOT,
                        SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.MESH_EDITOR_EM_OWNER)) {
            if (MemoryLeakMitigationTarget.MESH_EDITOR_END_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MESH_EDITOR_END_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.G_TEXTURE_OWNER)) {
            if (MemoryLeakMitigationTarget.TEXTURE_RELEASE_GL_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.TEXTURE_RELEASE_GL_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate,
                        classVersion,
                        tracker,
                        MemoryLeakMitigationBridge.CLEAR_TEXTURE_TRACKING_SLOT,
                        SLOT_THIS);
            }
            if (MemoryLeakMitigationTarget.ENTITY_DISPOSE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.DISPOSE_TEXTURE_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.G_TEXTURE_2D_OWNER)) {
            if (MemoryLeakMitigationTarget.TEXTURE_SETUP_EXE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.TEXTURE_SETUP_EXE_DESCRIPTOR.equals(descriptor)) {
                return returnBiConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.OBSERVE_TEXTURE_SLOT, SLOT_ARG1);
            }
            if (MemoryLeakMitigationTarget.ENTITY_DISPOSE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return returnConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.DISPOSE_TEXTURE_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.GL_WRAPPER_OWNER)) {
            if (MemoryLeakMitigationTarget.GL_WRAPPER_DESTROY_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return returnConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.GL_WRAPPER_DESTROY_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.GL_WRAPPER_LISTENER_OWNER)
                || owner.equals(MemoryLeakMitigationTarget.GL_JPANEL_WRAPPER_LISTENER_OWNER)) {
            if (MemoryLeakMitigationTarget.GL_EVENT_DISPOSE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.GL_EVENT_DISPOSE_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.DISPOSE_GL_CONTEXT_SLOT, SLOT_ARG1);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER)) {
            if (MemoryLeakMitigationTarget.UNDO_CLEANUP_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return returnConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.UNDO_CLEANUP_SLOT, SLOT_THIS);
            }
            if ((MemoryLeakMitigationTarget.UNDO_METHOD.equals(name)
                            || MemoryLeakMitigationTarget.REDO_METHOD.equals(name)
                            || MemoryLeakMitigationTarget.REVERT_METHOD.equals(name))
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.CONTROLLABLE_SOURCE_OWNER)) {
            if ((MemoryLeakMitigationTarget.SET_LOCAL_NAME_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_LOCAL_NAME_DESCRIPTOR.equals(descriptor))
                    || ((MemoryLeakMitigationTarget.SET_VISIBLE_METHOD.equals(name)
                                    || MemoryLeakMitigationTarget.SET_LOCKED_METHOD.equals(name))
                            && MemoryLeakMitigationTarget.BOOLEAN_SETTER_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.SET_PARENT_GUID_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_PARENT_GUID_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.INTERNAL_SET_PARENT_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.INTERNAL_SET_PARENT_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.INTERNAL_SET_VIS_LOCK_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.PARTS_BOOLEAN_PAIR_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REINIT_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.REINIT_DESCRIPTOR.equals(descriptor))) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.PART_SOURCE_OWNER)) {
            if ((MemoryLeakMitigationTarget.SET_ID_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_PART_ID_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.ADD_CHILD_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.ADD_CHILD_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REMOVE_CHILD_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.REMOVE_CHILD_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REMOVE_CHILD_AT_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.INT_SETTER_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REMOVE_ALL_CHILDREN_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REINIT_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.REINIT_DESCRIPTOR.equals(descriptor))) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.DRAWABLE_SOURCE_OWNER)) {
            if ((MemoryLeakMitigationTarget.SET_ID_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_DRAWABLE_ID_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.SET_CLIP_GUID_LIST_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_CLIP_GUID_LIST_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.SET_INVERT_CLIPPING_MASK_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.BOOLEAN_SETTER_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REINIT_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.REINIT_DESCRIPTOR.equals(descriptor))) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.ART_MESH_SOURCE_OWNER)) {
            if ((MemoryLeakMitigationTarget.SET_COLOR_COMP_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_COLOR_COMP_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REINIT_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.REINIT_DESCRIPTOR.equals(descriptor))) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }
            if (artMeshAlphaCompMethod != null
                    && artMeshAlphaCompMethod.equals(name)
                    && MemoryLeakMitigationTarget.SET_ALPHA_COMP_DESCRIPTOR.equals(descriptor)) {
                return optionalEntryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.DEFORMER_SOURCE_OWNER)) {
            if ((MemoryLeakMitigationTarget.SET_ID_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_DEFORMER_ID_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REINIT_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.REINIT_DESCRIPTOR.equals(descriptor))) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER)) {
            if (((MemoryLeakMitigationTarget.UPDATE_MODEL_INSTANCES_METHOD.equals(name)
                                    || MemoryLeakMitigationTarget.UPDATE_VISIBLE_LOCK_HIERARCHY_METHOD.equals(name))
                            && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor))
                    || ((MemoryLeakMitigationTarget.ADD_CONTROLLABLE_SOURCE_METHOD.equals(name)
                                    || MemoryLeakMitigationTarget.REMOVE_CONTROLLABLE_SOURCE_METHOD.equals(name))
                            && MemoryLeakMitigationTarget.CONTROLLABLE_SOURCE_CONSUMER_DESCRIPTOR.equals(descriptor))
                    || (MemoryLeakMitigationTarget.REINIT_METHOD.equals(name)
                            && MemoryLeakMitigationTarget.REINIT_DESCRIPTOR.equals(descriptor))) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.EDIT_MODE_OWNER)) {
            if (MemoryLeakMitigationTarget.UPDATE_LAST_MODIFIED_TIME_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.DRAWABLE_OWNER)) {
            if (MemoryLeakMitigationTarget.SET_CLIPPER_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.BOOLEAN_SETTER_DESCRIPTOR.equals(descriptor)) {
                return guardedBooleanSetter(
                        delegate,
                        classVersion,
                        tracker,
                        MemoryLeakMitigationTarget.DRAWABLE_OWNER,
                        MemoryLeakMitigationTarget.IS_CLIPPER_METHOD);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER)) {
            if (MemoryLeakMitigationTarget.SET_ZERO_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.DRAW_ORDER_ZERO_SLOT, SLOT_THIS);
            }
            if (MemoryLeakMitigationTarget.SET_DRAW_ORDER_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.INT_SETTER_DESCRIPTOR.equals(descriptor)) {
                return guardedDrawOrderSetter(
                        delegate, classVersion, tracker, MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.PART_FORM_OWNER)) {
            if (MemoryLeakMitigationTarget.INTERPOLATE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.PART_FORM_INTERPOLATE_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.DRAW_ORDER_ZERO_SLOT, SLOT_THIS);
            }
            if (MemoryLeakMitigationTarget.SET_DRAW_ORDER_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.INT_SETTER_DESCRIPTOR.equals(descriptor)) {
                return guardedDrawOrderSetter(
                        delegate, classVersion, tracker, MemoryLeakMitigationTarget.PART_FORM_OWNER);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.MODELING_DOC_OWNER)) {
            if (MemoryLeakMitigationTarget.CLOSE_FILE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.CLOSE_FILE_DESCRIPTOR.equals(descriptor)) {
                return new ModelingDocCloseMethodVisitor(delegate, classVersion, tracker);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.SCENE_DOC_OWNER)) {
            if (MemoryLeakMitigationTarget.CLOSE_DOCUMENT_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return returnConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.SCENE_DOC_CLOSE_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER)) {
            if (MemoryLeakMitigationTarget.RELEASE_RESOURCE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.RELEASE_RESOURCE_DESCRIPTOR.equals(descriptor)) {
                return new ImageReleaseMethodVisitor(delegate, classVersion, tracker);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.IMAGE_RESOURCE_COMPANION_OWNER)) {
            if (MemoryLeakMitigationTarget.IMAGE_CLEANUP_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return new ImageArchiveCleanupVisitor(delegate, tracker);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER)) {
            if (MemoryLeakMitigationTarget.FLUSH_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return new WritableImageFlushVisitor(delegate, tracker);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.INSPECTOR_CTRL_OWNER)) {
            if (MemoryLeakMitigationTarget.INSPECTOR_UPDATE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.INSPECTOR_UPDATE_DESCRIPTOR.equals(descriptor)) {
                return new InspectorUpdateVisitor(delegate, classVersion, tracker);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER)) {
            if (MemoryLeakMitigationTarget.CLOSE_VIEW_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return entryConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.VIEW_CLOSE_SLOT, SLOT_THIS);
            }

        } else if (owner.equals(MemoryLeakMitigationTarget.PARAM_GROUP_ROW_WIDGET_OWNER)) {
            if (MemoryLeakMitigationTarget.RENAME_FOLDER_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                return returnConsumer(
                        delegate, classVersion, tracker, MemoryLeakMitigationBridge.PARAM_RENAME_SLOT, SLOT_THIS);
            }
        }
        // Handled exclusively for declared owners.

        return delegate;
    }

    private static MethodVisitor entryConsumer(
            final MethodVisitor delegate,
            final int classVersion,
            final ClassRewriteTracker tracker,
            final String slotKey,
            final int argLocalSlot) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                emitConsumerNotify(mv, classVersion, slotKey, argLocalSlot);
                tracker.recordSite();
            }
        };
    }

    private static MethodVisitor optionalEntryConsumer(
            final MethodVisitor delegate,
            final int classVersion,
            final ClassRewriteTracker tracker,
            final String slotKey,
            final int argLocalSlot) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                emitConsumerNotify(mv, classVersion, slotKey, argLocalSlot);
                tracker.recordOptionalSite();
            }
        };
    }

    private static MethodVisitor guardedBooleanSetter(
            final MethodVisitor delegate,
            final int classVersion,
            final ClassRewriteTracker tracker,
            final String owner,
            final String getterName) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label unchanged = new Label();
                mv.visitVarInsn(Opcodes.ILOAD, SLOT_ARG1);
                mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        owner,
                        getterName,
                        MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR,
                        false);
                mv.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                emitConsumerNotify(mv, classVersion, MemoryLeakMitigationBridge.MODEL_EPOCH_BUMP_SLOT, SLOT_THIS);
                mv.visitLabel(unchanged);
                tracker.recordSite();
            }
        };
    }

    private static MethodVisitor guardedDrawOrderSetter(
            final MethodVisitor delegate,
            final int classVersion,
            final ClassRewriteTracker tracker,
            final String owner) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label notify = new Label();
                final Label unchanged = new Label();
                mv.visitVarInsn(Opcodes.ILOAD, SLOT_ARG1);
                mv.visitJumpInsn(Opcodes.IFEQ, notify);
                mv.visitVarInsn(Opcodes.ILOAD, SLOT_ARG1);
                mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        owner,
                        MemoryLeakMitigationTarget.GET_DRAW_ORDER_METHOD,
                        MemoryLeakMitigationTarget.INT_GETTER_DESCRIPTOR,
                        false);
                mv.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
                mv.visitLabel(notify);
                emitBiConsumerIntNotify(
                        mv, classVersion, MemoryLeakMitigationBridge.DRAW_ORDER_SET_SLOT, SLOT_THIS, SLOT_ARG1);
                mv.visitLabel(unchanged);
                tracker.recordSite();
            }
        };
    }

    private static MethodVisitor entryBiConsumer(
            final MethodVisitor delegate,
            final int classVersion,
            final ClassRewriteTracker tracker,
            final String slotKey,
            final int secondArgSlot) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                emitBiConsumerNotify(mv, classVersion, slotKey, SLOT_THIS, secondArgSlot);
                tracker.recordSite();
            }
        };
    }

    private static MethodVisitor returnConsumer(
            final MethodVisitor delegate,
            final int classVersion,
            final ClassRewriteTracker tracker,
            final String slotKey,
            final int argLocalSlot) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            private boolean instrumented;

            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    emitConsumerNotify(mv, classVersion, slotKey, argLocalSlot);
                    if (!instrumented) {
                        instrumented = true;
                        tracker.recordSite();
                    }
                }
                super.visitInsn(opcode);
            }
        };
    }

    private static MethodVisitor returnBiConsumer(
            final MethodVisitor delegate,
            final int classVersion,
            final ClassRewriteTracker tracker,
            final String slotKey,
            final int secondArgSlot) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            private boolean instrumented;

            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    emitBiConsumerNotify(mv, classVersion, slotKey, SLOT_THIS, secondArgSlot);
                    if (!instrumented) {
                        instrumented = true;
                        tracker.recordSite();
                    }
                }
                super.visitInsn(opcode);
            }
        };
    }

    private static void emitConsumerNotify(
            final MethodVisitor mv, final int classVersion, final String slotKey, final int argLocalSlot) {
        final Label fallback = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotKey);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, CONSUMER_OWNER);
        mv.visitJumpInsn(Opcodes.IFEQ, fallback);
        mv.visitTypeInsn(Opcodes.CHECKCAST, CONSUMER_OWNER);
        mv.visitVarInsn(Opcodes.ALOAD, argLocalSlot);
        mv.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, CONSUMER_OWNER, CONSUMER_ACCEPT_METHOD, CONSUMER_ACCEPT_DESCRIPTOR, true);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(fallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(done);
    }

    private static void emitBiConsumerNotify(
            final MethodVisitor mv,
            final int classVersion,
            final String slotKey,
            final int firstArgSlot,
            final int secondArgSlot) {
        final Label fallback = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotKey);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER_OWNER);
        mv.visitJumpInsn(Opcodes.IFEQ, fallback);
        mv.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER_OWNER);
        mv.visitVarInsn(Opcodes.ALOAD, firstArgSlot);
        mv.visitVarInsn(Opcodes.ALOAD, secondArgSlot);
        mv.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                BICONSUMER_OWNER,
                BICONSUMER_ACCEPT_METHOD,
                BICONSUMER_ACCEPT_DESCRIPTOR,
                true);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(fallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(done);
    }

    private static void emitRunnableNotify(final MethodVisitor mv, final int classVersion, final String slotKey) {
        final Label fallback = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotKey);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, RUNNABLE_OWNER);
        mv.visitJumpInsn(Opcodes.IFEQ, fallback);
        mv.visitTypeInsn(Opcodes.CHECKCAST, RUNNABLE_OWNER);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, RUNNABLE_OWNER, RUNNABLE_RUN_METHOD, RUNNABLE_RUN_DESCRIPTOR, true);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(fallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(done);
    }

    private static void emitBiConsumerIntNotify(
            final MethodVisitor mv,
            final int classVersion,
            final String slotKey,
            final int firstArgSlot,
            final int intArgSlot) {
        final Label fallback = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotKey);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, BICONSUMER_OWNER);
        mv.visitJumpInsn(Opcodes.IFEQ, fallback);
        mv.visitTypeInsn(Opcodes.CHECKCAST, BICONSUMER_OWNER);
        mv.visitVarInsn(Opcodes.ALOAD, firstArgSlot);
        mv.visitVarInsn(Opcodes.ILOAD, intArgSlot);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC, INTEGER_OWNER, INTEGER_VALUE_OF_METHOD, INTEGER_VALUE_OF_DESCRIPTOR, false);
        mv.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                BICONSUMER_OWNER,
                BICONSUMER_ACCEPT_METHOD,
                BICONSUMER_ACCEPT_DESCRIPTOR,
                true);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(fallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(done);
    }

    private static final class ParameterRefreshInvokeVisitor extends MethodVisitor {
        private final int classVersion;
        private final ClassRewriteTracker tracker;
        private final Label tryStart = new Label();
        private final Label tryEnd = new Label();
        private final Label catchHandler = new Label();
        private boolean entered;
        private boolean returned;

        private ParameterRefreshInvokeVisitor(
                final MethodVisitor delegate, final int classVersion, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            mv.visitTryCatchBlock(tryStart, tryEnd, catchHandler, null);
            emitRunnableNotify(mv, classVersion, MemoryLeakMitigationBridge.PARAM_REFRESH_ENTER_SLOT);
            mv.visitLabel(tryStart);
            entered = true;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                emitRunnableNotify(mv, classVersion, MemoryLeakMitigationBridge.PARAM_REFRESH_EXIT_SLOT);
                returned = true;
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            mv.visitLabel(tryEnd);
            mv.visitLabel(catchHandler);
            emitRunnableNotify(mv, classVersion, MemoryLeakMitigationBridge.PARAM_REFRESH_EXIT_SLOT);
            mv.visitInsn(Opcodes.ATHROW);
            if (entered && returned) {
                tracker.recordSite();
            }
            super.visitMaxs(maxStack, maxLocals);
        }
    }

    private static final class PartsUpdateMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final ClassRewriteTracker tracker;

        private PartsUpdateMethodVisitor(
                final MethodVisitor delegate, final int classVersion, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label continueHost = new Label();
            SlotBridgeEmitter.emitPredicateConsult(
                    mv, classVersion, MemoryLeakMitigationBridge.TRY_REUSE_PARTS_SLOT, fallback);
            mv.visitIntInsn(Opcodes.BIPUSH, PARTS_REUSE_ARRAY_SIZE);
            mv.visitTypeInsn(Opcodes.ANEWARRAY, OBJECT_OWNER);
            mv.visitInsn(Opcodes.DUP);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            mv.visitInsn(Opcodes.AASTORE);
            mv.visitInsn(Opcodes.DUP);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitVarInsn(Opcodes.ILOAD, SLOT_ARG1);
            mv.visitMethodInsn(
                    Opcodes.INVOKESTATIC, BOOLEAN_OWNER, BOOLEAN_VALUE_OF_METHOD, BOOLEAN_VALUE_OF_DESCRIPTOR, false);
            mv.visitInsn(Opcodes.AASTORE);
            mv.visitInsn(Opcodes.DUP);
            mv.visitInsn(Opcodes.ICONST_2);
            mv.visitVarInsn(Opcodes.ILOAD, SLOT_ARG2);
            mv.visitMethodInsn(
                    Opcodes.INVOKESTATIC, BOOLEAN_OWNER, BOOLEAN_VALUE_OF_METHOD, BOOLEAN_VALUE_OF_DESCRIPTOR, false);
            mv.visitInsn(Opcodes.AASTORE);
            SlotBridgeEmitter.emitTest(mv);
            mv.visitJumpInsn(Opcodes.IFEQ, continueHost);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(continueHost);
            tracker.recordSite();
        }
    }

    private static final class DeformerUpdateMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final ClassRewriteTracker tracker;

        private DeformerUpdateMethodVisitor(
                final MethodVisitor delegate, final int classVersion, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label continueHost = new Label();
            SlotBridgeEmitter.emitPredicateConsult(
                    mv, classVersion, MemoryLeakMitigationBridge.TRY_REUSE_DEFORMER_SLOT, fallback);
            mv.visitIntInsn(Opcodes.BIPUSH, DEFORMER_REUSE_ARRAY_SIZE);
            mv.visitTypeInsn(Opcodes.ANEWARRAY, OBJECT_OWNER);
            mv.visitInsn(Opcodes.DUP);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            mv.visitInsn(Opcodes.AASTORE);
            mv.visitInsn(Opcodes.DUP);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitVarInsn(Opcodes.ILOAD, SLOT_ARG1);
            mv.visitMethodInsn(
                    Opcodes.INVOKESTATIC, BOOLEAN_OWNER, BOOLEAN_VALUE_OF_METHOD, BOOLEAN_VALUE_OF_DESCRIPTOR, false);
            mv.visitInsn(Opcodes.AASTORE);
            SlotBridgeEmitter.emitTest(mv);
            mv.visitJumpInsn(Opcodes.IFEQ, continueHost);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(continueHost);
            tracker.recordSite();
        }
    }

    private static final class PanelCloseMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final ClassRewriteTracker tracker;
        private final String slotKey;
        private boolean instrumented;

        private PanelCloseMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final ClassRewriteTracker tracker,
                final String slotKey) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
            this.slotKey = slotKey;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
            if (!instrumented
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && MemoryLeakMitigationTarget.CVBOX_OWNER.equals(methodOwner)
                    && MemoryLeakMitigationTarget.REMOVE_ALL_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR.equals(descriptor)) {
                instrumented = true;
                emitConsumerNotify(mv, classVersion, slotKey, SLOT_THIS);
                tracker.recordSite();
            }
        }
    }

    /**
     * Rewrites {@code mesh/a/{b,c}.b(GL2ES2,int)} to drain deferred GL deletions on entry and
     * replace the unconditional {@code glDeleteBuffers} + {@code glGenBuffers} pair with a
     * {@code BiPredicate} reuse/queue consult, preserving compatibility with upload elision.
     */
    private static final class VboPrepareMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final ClassRewriteTracker tracker;
        private final String bufferOwner;
        private int matchStep;
        private boolean replacedPair;

        private VboPrepareMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final ClassRewriteTracker tracker,
                final String bufferOwner) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
            this.bufferOwner = bufferOwner;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitConsumerNotify(mv, classVersion, MemoryLeakMitigationBridge.DRAIN_GL_SLOT, SLOT_ARG1);
            tracker.recordSite();
        }

        private void flushMatchedPrefix() {
            if (matchStep >= 1) mv.visitVarInsn(Opcodes.ALOAD, SLOT_ARG1);
            if (matchStep >= 2) mv.visitInsn(Opcodes.ICONST_1);
            if (matchStep >= 3) mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            if (matchStep >= 4) {
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        bufferOwner,
                        INT_BUFFER_GETTER_METHOD,
                        INT_BUFFER_GETTER_DESCRIPTOR,
                        false);
            }
            if (matchStep >= 5) {
                mv.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE,
                        MemoryLeakMitigationTarget.GL2ES2_OWNER,
                        MemoryLeakMitigationTarget.GL_DELETE_BUFFERS_METHOD,
                        MemoryLeakMitigationTarget.GL_BUFFERS_DESCRIPTOR,
                        true);
            }
            if (matchStep >= 6) mv.visitVarInsn(Opcodes.ALOAD, SLOT_ARG1);
            if (matchStep >= 7) mv.visitInsn(Opcodes.ICONST_1);
            if (matchStep >= 8) mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            if (matchStep >= 9) {
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        bufferOwner,
                        INT_BUFFER_GETTER_METHOD,
                        INT_BUFFER_GETTER_DESCRIPTOR,
                        false);
            }
            matchStep = 0;
        }

        @Override
        public void visitVarInsn(final int opcode, final int var) {
            if (!replacedPair && opcode == Opcodes.ALOAD && var == SLOT_ARG1 && matchStep == 0) {
                matchStep = 1;
                return;
            }
            if (!replacedPair && opcode == Opcodes.ALOAD && var == SLOT_THIS && matchStep == 2) {
                matchStep = 3;
                return;
            }
            if (!replacedPair && opcode == Opcodes.ALOAD && var == SLOT_ARG1 && matchStep == 5) {
                matchStep = 6;
                return;
            }
            if (!replacedPair && opcode == Opcodes.ALOAD && var == SLOT_THIS && matchStep == 7) {
                matchStep = 8;
                return;
            }
            flushMatchedPrefix();
            super.visitVarInsn(opcode, var);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (!replacedPair && opcode == Opcodes.ICONST_1 && matchStep == 1) {
                matchStep = 2;
                return;
            }
            if (!replacedPair && opcode == Opcodes.ICONST_1 && matchStep == 6) {
                matchStep = 7;
                return;
            }
            flushMatchedPrefix();
            super.visitInsn(opcode);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            if (!replacedPair
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && !itf
                    && bufferOwner.equals(methodOwner)
                    && INT_BUFFER_GETTER_METHOD.equals(name)
                    && INT_BUFFER_GETTER_DESCRIPTOR.equals(descriptor)) {
                if (matchStep == 3) {
                    matchStep = 4;
                    return;
                }
                if (matchStep == 8) {
                    matchStep = 9;
                    return;
                }
            }
            if (!replacedPair
                    && opcode == Opcodes.INVOKEINTERFACE
                    && itf
                    && MemoryLeakMitigationTarget.GL2ES2_OWNER.equals(methodOwner)
                    && MemoryLeakMitigationTarget.GL_DELETE_BUFFERS_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.GL_BUFFERS_DESCRIPTOR.equals(descriptor)
                    && matchStep == 4) {
                matchStep = 5;
                return;
            }
            if (!replacedPair
                    && opcode == Opcodes.INVOKEINTERFACE
                    && itf
                    && MemoryLeakMitigationTarget.GL2ES2_OWNER.equals(methodOwner)
                    && MemoryLeakMitigationTarget.GL_GEN_BUFFERS_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.GL_BUFFERS_DESCRIPTOR.equals(descriptor)
                    && matchStep == 9) {
                matchStep = 0;
                replacedPair = true;
                emitPreparedOrOriginalPair();
                tracker.recordSite();
                return;
            }
            flushMatchedPrefix();
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
        }

        private void emitPreparedOrOriginalPair() {
            final Label popFallback = new Label();
            final Label runOriginal = new Label();
            final Label done = new Label();

            SlotBridgeEmitter.emitGetSlot(mv, classVersion, MemoryLeakMitigationBridge.PREPARE_VBO_SLOT);
            mv.visitInsn(Opcodes.DUP);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, BIPREDICATE_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, popFallback);
            mv.visitTypeInsn(Opcodes.CHECKCAST, BIPREDICATE_OWNER);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_ARG1);
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    BIPREDICATE_OWNER,
                    BIPREDICATE_TEST_METHOD,
                    BIPREDICATE_TEST_DESCRIPTOR,
                    true);
            mv.visitJumpInsn(Opcodes.IFNE, done);
            mv.visitJumpInsn(Opcodes.GOTO, runOriginal);

            mv.visitLabel(popFallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(runOriginal);
            matchStep = 9;
            flushMatchedPrefix();
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    MemoryLeakMitigationTarget.GL2ES2_OWNER,
                    MemoryLeakMitigationTarget.GL_GEN_BUFFERS_METHOD,
                    MemoryLeakMitigationTarget.GL_BUFFERS_DESCRIPTOR,
                    true);
            mv.visitLabel(done);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            flushMatchedPrefix();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            flushMatchedPrefix();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitFieldInsn(
                final int opcode, final String fieldOwner, final String name, final String descriptor) {
            flushMatchedPrefix();
            super.visitFieldInsn(opcode, fieldOwner, name, descriptor);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            flushMatchedPrefix();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            flushMatchedPrefix();
            super.visitLabel(label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            flushMatchedPrefix();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int var, final int increment) {
            flushMatchedPrefix();
            super.visitIincInsn(var, increment);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String descriptor, final Handle bootstrap, final Object... args) {
            flushMatchedPrefix();
            super.visitInvokeDynamicInsn(name, descriptor, bootstrap, args);
        }
    }

    private static final class ModelingDocCloseMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final ClassRewriteTracker tracker;
        private boolean instrumented;

        private ModelingDocCloseMethodVisitor(
                final MethodVisitor delegate, final int classVersion, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.IRETURN) {
                final Label skipNotify = new Label();
                mv.visitInsn(Opcodes.DUP);
                mv.visitJumpInsn(Opcodes.IFEQ, skipNotify);
                emitConsumerNotify(mv, classVersion, MemoryLeakMitigationBridge.MODEL_DOC_CLOSE_SLOT, SLOT_THIS);
                mv.visitLabel(skipNotify);
                if (!instrumented) {
                    instrumented = true;
                    tracker.recordSite();
                }
            }
            super.visitInsn(opcode);
        }
    }

    /**
     * Guards the {@code releasedRetainUserData_forDebug.add(...)} call inside
     * {@code CImageResource.releaseResource} behind the debug retain {@code Predicate} slot.
     */
    private static final class ImageReleaseMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final ClassRewriteTracker tracker;
        private int matchStep;
        private int debugUserVar = -1;
        private boolean patched;

        private ImageReleaseMethodVisitor(
                final MethodVisitor delegate, final int classVersion, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        private void flushMatchedPrefix() {
            if (matchStep >= 1) mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            if (matchStep >= 2) {
                mv.visitFieldInsn(
                        Opcodes.GETFIELD,
                        MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                        MemoryLeakMitigationTarget.RELEASED_DEBUG_FIELD,
                        "L" + ARRAY_LIST_OWNER + ";");
            }
            if (matchStep >= 3) mv.visitVarInsn(Opcodes.ALOAD, debugUserVar);
            if (matchStep >= 4) {
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        ARRAY_LIST_OWNER,
                        ARRAY_LIST_ADD_METHOD,
                        ARRAY_LIST_ADD_DESCRIPTOR,
                        false);
            }
            matchStep = 0;
        }

        @Override
        public void visitVarInsn(final int opcode, final int var) {
            if (!patched && opcode == Opcodes.ALOAD) {
                if (var == SLOT_THIS && matchStep == 0) {
                    matchStep = 1;
                    return;
                }
                if (matchStep == 2) {
                    debugUserVar = var;
                    matchStep = 3;
                    return;
                }
            }
            flushMatchedPrefix();
            super.visitVarInsn(opcode, var);
        }

        @Override
        public void visitFieldInsn(
                final int opcode, final String fieldOwner, final String name, final String descriptor) {
            if (!patched
                    && opcode == Opcodes.GETFIELD
                    && matchStep == 1
                    && MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER.equals(fieldOwner)
                    && MemoryLeakMitigationTarget.RELEASED_DEBUG_FIELD.equals(name)) {
                matchStep = 2;
                return;
            }
            flushMatchedPrefix();
            super.visitFieldInsn(opcode, fieldOwner, name, descriptor);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            if (!patched
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && matchStep == 3
                    && ARRAY_LIST_OWNER.equals(methodOwner)
                    && ARRAY_LIST_ADD_METHOD.equals(name)
                    && ARRAY_LIST_ADD_DESCRIPTOR.equals(descriptor)) {
                matchStep = 4;
                return;
            }
            flushMatchedPrefix();
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (!patched && opcode == Opcodes.POP && matchStep == 4) {
                matchStep = 0;
                patched = true;
                emitGuardedDebugRetain();
                tracker.recordSite();
                return;
            }
            flushMatchedPrefix();
            super.visitInsn(opcode);
        }

        private void emitGuardedDebugRetain() {
            final Label popFallback = new Label();
            final Label doAdd = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitPredicateConsult(
                    mv, classVersion, MemoryLeakMitigationBridge.RETAIN_DEBUG_IMAGE_USER_SLOT, popFallback);
            mv.visitVarInsn(Opcodes.ALOAD, SLOT_THIS);
            SlotBridgeEmitter.emitTest(mv);
            mv.visitJumpInsn(Opcodes.IFEQ, done);
            mv.visitJumpInsn(Opcodes.GOTO, doAdd);
            mv.visitLabel(popFallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(doAdd);
            matchStep = 4;
            flushMatchedPrefix();
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(done);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            flushMatchedPrefix();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            flushMatchedPrefix();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            flushMatchedPrefix();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            flushMatchedPrefix();
            super.visitLabel(label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            flushMatchedPrefix();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int var, final int increment) {
            flushMatchedPrefix();
            super.visitIincInsn(var, increment);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String descriptor, final Handle bootstrap, final Object... args) {
            flushMatchedPrefix();
            super.visitInvokeDynamicInsn(name, descriptor, bootstrap, args);
        }
    }

    /**
     * Rewrites {@code CImageResource$a.f()} so achieving one idle archive continues looping over all
     * remaining idle image resources instead of breaking early on {@code if (archived) break;}.
     */
    private static final class ImageArchiveCleanupVisitor extends MethodVisitor {
        private final ClassRewriteTracker tracker;
        private int matchStep;
        private int archivedFlagVar = -1;
        private Label loopHeadLabel;
        private boolean patched;

        private ImageArchiveCleanupVisitor(final MethodVisitor delegate, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.tracker = tracker;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
            if (!patched
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER.equals(methodOwner)
                    && MemoryLeakMitigationTarget.ARCHIVE_IF_IDLE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR.equals(descriptor)) {
                matchStep = 1;
            } else {
                matchStep = 0;
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            super.visitInsn(opcode);
            matchStep = (!patched && matchStep == 1 && opcode == Opcodes.IOR) ? 2 : 0;
        }

        @Override
        public void visitVarInsn(final int opcode, final int var) {
            super.visitVarInsn(opcode, var);
            if (!patched && opcode == Opcodes.ISTORE && matchStep == 2) {
                archivedFlagVar = var;
                matchStep = 3;
            } else if (!patched && opcode == Opcodes.ILOAD && matchStep == 3 && var == archivedFlagVar) {
                matchStep = 4;
            } else {
                matchStep = 0;
            }
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (!patched && opcode == Opcodes.IFEQ && matchStep == 4) {
                loopHeadLabel = label;
                matchStep = 5;
                super.visitJumpInsn(opcode, label);
                return;
            }
            if (!patched && opcode == Opcodes.GOTO && matchStep == 5 && loopHeadLabel != null) {
                // Continue iterating so every idle image resource is archived in a single sweep.
                patched = true;
                matchStep = 0;
                super.visitJumpInsn(Opcodes.GOTO, loopHeadLabel);
                tracker.recordSite();
                return;
            }
            matchStep = 0;
            super.visitJumpInsn(opcode, label);
        }
    }

    /** Fixes the inverted {@code IF_ACMPNE} sentinel comparison in {@code CWritableImage.flush()}. */
    private static final class WritableImageFlushVisitor extends MethodVisitor {
        private final ClassRewriteTracker tracker;
        private boolean sawSentinelGetter;
        private boolean patched;

        private WritableImageFlushVisitor(final MethodVisitor delegate, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.tracker = tracker;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
            sawSentinelGetter = !patched
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && C_IMAGE_COMPANION_OWNER.equals(methodOwner)
                    && SENTINEL_IMAGE_METHOD.equals(name)
                    && SENTINEL_IMAGE_DESCRIPTOR.equals(descriptor);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (!patched && sawSentinelGetter && opcode == Opcodes.IF_ACMPNE) {
                sawSentinelGetter = false;
                patched = true;
                super.visitJumpInsn(Opcodes.IF_ACMPEQ, label);
                tracker.recordSite();
                return;
            }
            sawSentinelGetter = false;
            super.visitJumpInsn(opcode, label);
        }
    }

    /** Clears retained inspector targets when {@code palette/inspector/d.a(List)} exits on an empty list. */
    private static final class InspectorUpdateVisitor extends MethodVisitor {
        private final int classVersion;
        private final ClassRewriteTracker tracker;
        private boolean sawEmptyCheck;
        private boolean instrumented;

        private InspectorUpdateVisitor(
                final MethodVisitor delegate, final int classVersion, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
            if (!instrumented
                    && opcode == Opcodes.INVOKEINTERFACE
                    && LIST_OWNER.equals(methodOwner)
                    && LIST_IS_EMPTY_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR.equals(descriptor)) {
                sawEmptyCheck = true;
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            if (!instrumented && sawEmptyCheck && opcode == Opcodes.RETURN) {
                instrumented = true;
                emitConsumerNotify(mv, classVersion, MemoryLeakMitigationBridge.INSPECTOR_CLEAR_SLOT, SLOT_THIS);
                tracker.recordSite();
            }
            super.visitInsn(opcode);
        }
    }

    /** Replaces tail-recursive {@code CollectionsKt.drop(1)} copying with zero-allocation indexed traversal. */
    private static final class PartsDropTraversalMethodVisitor extends MethodVisitor {
        private static final int PARTS_LIST_VAR = 5;
        private static final int PARTS_NODE_VAR = 6;
        private static final int DROP_TAIL_VAR = 7;
        private static final int SCRATCH_NODE_VAR = 8;
        private static final int PARTS_INDEX_SLOT = 24;
        private static final int PARTS_SIZE_SLOT = 25;
        private static final int MIN_METHOD_ARG_MAX_VAR = 6;

        private static final int ENTRY_SEEK = 0;
        private static final int ENTRY_ALOAD_LIST = 1;
        private static final int ENTRY_IS_EMPTY = 2;
        private static final int ENTRY_IFEQ = 3;
        private static final int ENTRY_RETURN = 4;
        private static final int ENTRY_NON_EMPTY_LABEL = 5;
        private static final int ENTRY_SECOND_ALOAD = 6;
        private static final int ENTRY_DONE = 7;

        private static final int DROP_SEEK = 0;
        private static final int DROP_ALOAD_LIST = 1;
        private static final int DROP_CAST_ITERABLE = 2;
        private static final int DROP_ICONST_1 = 3;
        private static final int DROP_CALL = 4;
        private static final int DROP_ASTORE_TAIL = 5;
        private static final int DROP_ALOAD_NODE = 6;
        private static final int DROP_ASTORE_SCRATCH = 7;
        private static final int DROP_ALOAD_TAIL = 8;
        private static final int DROP_ASTORE_LIST = 9;
        private static final int DROP_ALOAD_SCRATCH = 10;
        private static final int DROP_ASTORE_NODE = 11;
        private static final int DROP_DONE = 12;

        private final ClassRewriteTracker tracker;
        private final java.util.List<Runnable> pendingBuffer = new java.util.ArrayList<>();

        private Label entryLoopLabel;
        private Label nonEmptyLabel;
        private boolean codeStarted;
        private int entryStage = ENTRY_SEEK;
        private int dropStage = DROP_SEEK;
        private boolean entryRewritten;
        private boolean dropRewritten;
        private int maxVarUsed = MIN_METHOD_ARG_MAX_VAR;

        private PartsDropTraversalMethodVisitor(final MethodVisitor delegate, final ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.tracker = tracker;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            codeStarted = true;
            // Normalize non-RandomAccess lists once per invocation so indexed reads stay O(1).
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            final Label randomAccessReady = new Label();
            mv.visitJumpInsn(Opcodes.IFNULL, randomAccessReady);
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, RANDOM_ACCESS_OWNER);
            mv.visitJumpInsn(Opcodes.IFNE, randomAccessReady);
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    LIST_OWNER,
                    LIST_IS_EMPTY_METHOD,
                    MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR,
                    true);
            mv.visitJumpInsn(Opcodes.IFNE, randomAccessReady);
            mv.visitTypeInsn(Opcodes.NEW, ARRAY_LIST_OWNER);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            mv.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, ARRAY_LIST_OWNER, CTOR_METHOD, ARRAY_LIST_COLLECTION_CTOR_DESCRIPTOR, false);
            mv.visitVarInsn(Opcodes.ASTORE, PARTS_LIST_VAR);
            mv.visitLabel(randomAccessReady);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, PARTS_INDEX_SLOT);
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_SIZE_METHOD, INT_GETTER_DESCRIPTOR, true);
            mv.visitVarInsn(Opcodes.ISTORE, PARTS_SIZE_SLOT);
        }

        @Override
        public void visitLabel(final Label label) {
            if (entryStage == ENTRY_SEEK && codeStarted && entryLoopLabel == null) {
                entryLoopLabel = label;
                super.visitLabel(label);
                return;
            }
            if (entryStage == ENTRY_RETURN && label == nonEmptyLabel) {
                entryStage = ENTRY_NON_EMPTY_LABEL;
                pendingBuffer.add(() -> mv.visitLabel(label));
                return;
            }
            abortActiveBuffers();
            super.visitLabel(label);
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            if ((entryStage > ENTRY_SEEK && entryStage < ENTRY_DONE)
                    || (dropStage > DROP_SEEK && dropStage < DROP_DONE)) {
                return;
            }
            super.visitFrame(type, numLocal, local, numStack, stack);
        }

        @Override
        public void visitLineNumber(final int line, final Label start) {
            if ((entryStage > ENTRY_SEEK && entryStage < ENTRY_DONE)
                    || (dropStage > DROP_SEEK && dropStage < DROP_DONE)) {
                return;
            }
            super.visitLineNumber(line, start);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            final int width = (opcode == Opcodes.LLOAD
                            || opcode == Opcodes.LSTORE
                            || opcode == Opcodes.DLOAD
                            || opcode == Opcodes.DSTORE)
                    ? 2
                    : 1;
            maxVarUsed = Math.max(maxVarUsed, varIndex + width - 1);
            if (entryStage == ENTRY_SEEK && opcode == Opcodes.ALOAD && varIndex == PARTS_LIST_VAR) {
                entryStage = ENTRY_ALOAD_LIST;
                pendingBuffer.add(() -> mv.visitVarInsn(opcode, varIndex));
                return;
            }
            if (entryStage == ENTRY_NON_EMPTY_LABEL && opcode == Opcodes.ALOAD && varIndex == PARTS_LIST_VAR) {
                entryStage = ENTRY_SECOND_ALOAD;
                pendingBuffer.add(() -> mv.visitVarInsn(opcode, varIndex));
                return;
            }
            if (entryStage > ENTRY_SEEK && entryStage < ENTRY_DONE) {
                abortEntryBuffer();
            }
            if (entryRewritten && !dropRewritten) {
                if (handleDropVarInsn(opcode, varIndex)) {
                    return;
                }
            }
            super.visitVarInsn(opcode, varIndex);
        }

        private boolean handleDropVarInsn(final int opcode, final int varIndex) {
            final int nextStage =
                    switch (dropStage) {
                        case DROP_SEEK ->
                            (opcode == Opcodes.ALOAD && varIndex == PARTS_LIST_VAR) ? DROP_ALOAD_LIST : -1;
                        case DROP_CALL ->
                            (opcode == Opcodes.ASTORE && varIndex == DROP_TAIL_VAR) ? DROP_ASTORE_TAIL : -1;
                        case DROP_ASTORE_TAIL ->
                            (opcode == Opcodes.ALOAD && varIndex == PARTS_NODE_VAR) ? DROP_ALOAD_NODE : -1;
                        case DROP_ALOAD_NODE ->
                            (opcode == Opcodes.ASTORE && varIndex == SCRATCH_NODE_VAR) ? DROP_ASTORE_SCRATCH : -1;
                        case DROP_ASTORE_SCRATCH ->
                            (opcode == Opcodes.ALOAD && varIndex == DROP_TAIL_VAR) ? DROP_ALOAD_TAIL : -1;
                        case DROP_ALOAD_TAIL ->
                            (opcode == Opcodes.ASTORE && varIndex == PARTS_LIST_VAR) ? DROP_ASTORE_LIST : -1;
                        case DROP_ASTORE_LIST ->
                            (opcode == Opcodes.ALOAD && varIndex == SCRATCH_NODE_VAR) ? DROP_ALOAD_SCRATCH : -1;
                        case DROP_ALOAD_SCRATCH ->
                            (opcode == Opcodes.ASTORE && varIndex == PARTS_NODE_VAR) ? DROP_ASTORE_NODE : -1;
                        default -> -1;
                    };
            if (nextStage > 0) {
                dropStage = nextStage;
                pendingBuffer.add(() -> mv.visitVarInsn(opcode, varIndex));
                return true;
            }
            if (dropStage > DROP_SEEK) {
                abortDropBuffer();
                if (opcode == Opcodes.ALOAD && varIndex == PARTS_LIST_VAR) {
                    dropStage = DROP_ALOAD_LIST;
                    pendingBuffer.add(() -> mv.visitVarInsn(opcode, varIndex));
                    return true;
                }
            }
            return false;
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (entryRewritten
                    && !dropRewritten
                    && dropStage == DROP_ALOAD_LIST
                    && opcode == Opcodes.CHECKCAST
                    && ITERABLE_OWNER.equals(type)) {
                dropStage = DROP_CAST_ITERABLE;
                pendingBuffer.add(() -> mv.visitTypeInsn(opcode, type));
                return;
            }
            abortActiveBuffers();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (entryStage == ENTRY_IFEQ && opcode == Opcodes.RETURN) {
                entryStage = ENTRY_RETURN;
                pendingBuffer.add(() -> mv.visitInsn(opcode));
                return;
            }
            if (entryRewritten && !dropRewritten && dropStage == DROP_CAST_ITERABLE && opcode == Opcodes.ICONST_1) {
                dropStage = DROP_ICONST_1;
                pendingBuffer.add(() -> mv.visitInsn(opcode));
                return;
            }
            abortActiveBuffers();
            super.visitInsn(opcode);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (entryStage == ENTRY_ALOAD_LIST
                    && opcode == Opcodes.INVOKEINTERFACE
                    && LIST_OWNER.equals(owner)
                    && LIST_IS_EMPTY_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR.equals(descriptor)) {
                entryStage = ENTRY_IS_EMPTY;
                pendingBuffer.add(
                        VerbatimInstructionReplay.methodInsn(mv, opcode, owner, name, descriptor, isInterface));
                return;
            }
            if (entryStage == ENTRY_SECOND_ALOAD
                    && opcode == Opcodes.INVOKESTATIC
                    && KOTLIN_COLLECTIONS_OWNER.equals(owner)
                    && KOTLIN_FIRST_METHOD.equals(name)
                    && KOTLIN_FIRST_DESCRIPTOR.equals(descriptor)) {
                pendingBuffer.clear();
                mv.visitVarInsn(Opcodes.ILOAD, PARTS_INDEX_SLOT);
                mv.visitVarInsn(Opcodes.ILOAD, PARTS_SIZE_SLOT);
                mv.visitJumpInsn(Opcodes.IF_ICMPLT, nonEmptyLabel);
                mv.visitInsn(Opcodes.RETURN);
                mv.visitLabel(nonEmptyLabel);
                mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
                mv.visitVarInsn(Opcodes.ILOAD, PARTS_INDEX_SLOT);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_GET_METHOD, LIST_GET_DESCRIPTOR, true);
                entryRewritten = true;
                entryStage = ENTRY_DONE;
                return;
            }
            if (entryRewritten
                    && !dropRewritten
                    && dropStage == DROP_ICONST_1
                    && opcode == Opcodes.INVOKESTATIC
                    && KOTLIN_COLLECTIONS_OWNER.equals(owner)
                    && KOTLIN_DROP_METHOD.equals(name)
                    && KOTLIN_DROP_DESCRIPTOR.equals(descriptor)) {
                dropStage = DROP_CALL;
                pendingBuffer.add(
                        VerbatimInstructionReplay.methodInsn(mv, opcode, owner, name, descriptor, isInterface));
                return;
            }
            abortActiveBuffers();
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (entryStage == ENTRY_IS_EMPTY && opcode == Opcodes.IFEQ) {
                nonEmptyLabel = label;
                entryStage = ENTRY_IFEQ;
                pendingBuffer.add(() -> mv.visitJumpInsn(opcode, label));
                return;
            }
            if (entryRewritten
                    && !dropRewritten
                    && dropStage == DROP_ASTORE_NODE
                    && opcode == Opcodes.GOTO
                    && entryLoopLabel != null
                    && label == entryLoopLabel) {
                pendingBuffer.clear();
                mv.visitIincInsn(PARTS_INDEX_SLOT, 1);
                mv.visitJumpInsn(Opcodes.GOTO, label);
                dropRewritten = true;
                dropStage = DROP_DONE;
                return;
            }
            abortActiveBuffers();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            abortActiveBuffers();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            abortActiveBuffers();
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            abortActiveBuffers();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            maxVarUsed = Math.max(maxVarUsed, varIndex);
            abortActiveBuffers();
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final org.objectweb.asm.Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            abortActiveBuffers();
            super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments);
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            abortActiveBuffers();
            super.visitTableSwitchInsn(min, max, dflt, labels);
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            abortActiveBuffers();
            super.visitLookupSwitchInsn(dflt, keys, labels);
        }

        @Override
        public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
            abortActiveBuffers();
            super.visitMultiANewArrayInsn(descriptor, numDimensions);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            abortActiveBuffers();
            if (entryRewritten && dropRewritten && maxVarUsed < PARTS_INDEX_SLOT) {
                tracker.recordSite();
            }
            super.visitMaxs(maxStack, Math.max(maxLocals, PARTS_SIZE_SLOT + 1));
        }

        private void abortActiveBuffers() {
            if (entryStage > ENTRY_SEEK && entryStage < ENTRY_DONE) {
                abortEntryBuffer();
            }
            if (dropStage > DROP_SEEK && dropStage < DROP_DONE) {
                abortDropBuffer();
            }
        }

        private void abortEntryBuffer() {
            for (final Runnable action : pendingBuffer) {
                action.run();
            }
            pendingBuffer.clear();
            entryStage = ENTRY_DONE;
        }

        private void abortDropBuffer() {
            for (final Runnable action : pendingBuffer) {
                action.run();
            }
            pendingBuffer.clear();
            dropStage = DROP_SEEK;
        }
    }
}
